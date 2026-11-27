package com.zeny.desktop.app.schedule

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.Department
import com.zeny.desktop.core.facade.EntryShift
import com.zeny.desktop.core.facade.ScheduleEntry
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

private const val EMPLOYEES_READ = "staff.employees.read"
private val PT_BR = Locale.forLanguageTag("pt-BR")

/** Um colaborador num turno; [mark] é "Troca" no `SWAP`. O nome fica fora do [toString] (LGPD). */
data class SchedulePerson(
    val name: String,
    val mark: String?,
) {
    override fun toString(): String = "SchedulePerson(mark=$mark)"
}

/** Um colaborador ausente: o nome e o tipo ("Folga", "Falta" ou "Férias"). O nome fica fora do [toString]. */
data class ScheduleAbsence(
    val name: String,
    val kind: String,
) {
    override fun toString(): String = "ScheduleAbsence(kind=$kind)"
}

/** Um turno do setor: o título "<nome> · <início>–<fim>" e os colaboradores em ordem de nome. */
data class ScheduleShiftGroup(
    val title: String,
    val people: List<SchedulePerson>,
)

/** Um setor da escala: o nome (ou "Setor"), os turnos pela hora de início e as ausências em ordem de nome. */
data class ScheduleDepartment(
    val name: String,
    val shifts: List<ScheduleShiftGroup>,
    val absences: List<ScheduleAbsence>,
)

/**
 * A área "Escala": a escala de uma data por setor e turno, com as ausências à parte. Nasce na data operacional
 * ([today]); "Dia anterior" ([previous]), "Próximo dia" ([next]) e o campo ([setDate], dd/mm/aaaa) trocam a data e
 * releem. A data ilegível fica no campo ([dateError]), sem ir à rede. Uma leitura por vez: a resposta de uma data
 * superada é descartada. Os nomes dos setores vêm com `staff.employees.read`; sem ela, ou com a leitura falhando,
 * cada setor aparece como "Setor". Com escopo `OWN`, o servidor decide o que volta: a tela não filtra. A falha
 * mostra a mensagem do catálogo com "Tentar de novo" ([retry]); [close] cancela o que voa.
 */
class ScheduleState(
    private val source: ScheduleSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val readsDepartments = EMPLOYEES_READ in permissions
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var knownDepartments: List<Department>? = null
    private var generation = 0
    private var job: Job? = null
    private var closed = false

    /** A data mostrada; nula até a data operacional chegar. */
    var date by mutableStateOf<BusinessDate?>(null)
        private set

    /** O campo "Data" como a operadora o vê (dd/mm/aaaa). */
    var dateText by mutableStateOf("")
        private set

    var dateError by mutableStateOf<String?>(null)
        private set

    var departments by mutableStateOf<List<ScheduleDepartment>>(emptyList())
        private set

    var loading by mutableStateOf(false)
        private set

    var error by mutableStateOf<ApiError?>(null)
        private set

    private var loaded by mutableStateOf(false)

    /** A leitura da data chegou sem ninguém. */
    val empty: Boolean
        get() = loaded && !loading && error == null && departments.isEmpty()

    init {
        today()
    }

    fun previous() {
        date?.let { show(BusinessDate(it.value.minusDays(1))) }
    }

    fun next() {
        date?.let { show(BusinessDate(it.value.plusDays(1))) }
    }

    /** Volta à data operacional, relida do servidor. */
    fun today() {
        read(null)
    }

    /** O texto do campo; a data válida relê, a ilegível ou em branco fica no campo, sem ir à rede. */
    fun setDate(text: String) {
        if (closed) return
        dateText = text
        when (val parsed = DateInput.parse(text)) {
            InputResult.Empty -> dateError = ScheduleText.NEEDS_DATE
            is InputResult.Invalid -> dateError = parsed.message
            is InputResult.Valid -> show(parsed.value)
        }
    }

    /** Sem a data operacional ainda, recomeça por ela; com a data, relê a mesma. */
    fun retry() {
        val shown = date
        if (shown == null) today() else show(shown)
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String =
        "ScheduleState(date=${date?.toApi()}, departments=${departments.size}, loading=$loading, " +
            "error=${error != null})"

    /** A data muda na hora: um segundo "Próximo dia" parte da data do primeiro, e não da que ainda carrega. */
    private fun show(target: BusinessDate) {
        if (closed) return
        mark(target)
        read(target)
    }

    private fun mark(day: BusinessDate) {
        date = day
        dateText = DateInput.format(day)
        dateError = null
    }

    /** Lê a escala de [target], ou da data operacional quando nula. */
    private fun read(target: BusinessDate?) {
        if (closed) return
        job?.cancel()
        val mine = ++generation
        loading = true
        error = null
        loaded = false
        departments = emptyList()
        job =
            ownScope.launch {
                try {
                    val day =
                        target ?: source.businessDay().date.also {
                            currentCoroutineContext().ensureActive()
                            mark(it)
                        }
                    val names = departmentList()
                    val entries = source.scheduleOf(day)
                    currentCoroutineContext().ensureActive()
                    if (mine != generation) return@launch
                    departments = boardOf(entries, names)
                    loaded = true
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    if (mine == generation) error = e as? ApiError ?: ApiError.Network(e)
                } finally {
                    if (mine == generation) loading = false
                }
            }
    }

    /** Os setores na ordem do servidor, lidos uma vez; nulos sem `staff.employees.read` ou com a leitura falhando. */
    private suspend fun departmentList(): List<Department>? {
        if (!readsDepartments || knownDepartments != null) return knownDepartments
        return try {
            source.departments().also { knownDepartments = it }
        } catch (
            // Sem os nomes, os setores aparecem como "Setor"; a próxima leitura tenta de novo.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }
    }
}

/**
 * As entradas por setor (na ordem de [departments]; o setor fora dela vem depois, na ordem em que aparece) e, dentro
 * dele, por turno (pela hora de início) e as ausências à parte, os colaboradores em ordem de nome. A entrada de turno
 * sem o turno é resposta incompatível.
 */
internal fun boardOf(
    entries: List<ScheduleEntry>,
    departments: List<Department>?,
): List<ScheduleDepartment> {
    val order = departments.orEmpty().withIndex().associate { it.value.id to it.index }
    val names = departments.orEmpty().associate { it.id to it.name }
    val collator = Collator.getInstance(PT_BR)
    val byName = compareBy<ScheduleEntry, String>(collator) { it.employeeName }.thenBy { it.employeeId }
    val byDepartment = entries.groupBy { it.departmentId }
    return byDepartment.keys
        .sortedBy { order[it] ?: Int.MAX_VALUE }
        .map { id -> departmentOf(names[id] ?: ScheduleText.DEPARTMENT, byDepartment.getValue(id), byName) }
}

private fun departmentOf(
    name: String,
    entries: List<ScheduleEntry>,
    byName: Comparator<ScheduleEntry>,
): ScheduleDepartment {
    val working = mutableListOf<Pair<EntryShift, ScheduleEntry>>()
    val absent = mutableListOf<ScheduleEntry>()
    entries.forEach { entry ->
        when (entry.kind) {
            ScheduleKind.SHIFT, ScheduleKind.SWAP -> working += shiftOf(entry) to entry
            ScheduleKind.DAY_OFF, ScheduleKind.ABSENCE, ScheduleKind.VACATION -> absent += entry
        }
    }
    val shifts =
        working
            .groupBy { it.first.id }
            .values
            .sortedWith(compareBy({ it.first().first.start }, { it.first().first.name }))
            .map { group ->
                ScheduleShiftGroup(
                    ScheduleText.shiftTitle(group.first().first),
                    group.map { it.second }.sortedWith(byName).map(::personOf),
                )
            }
    val absences = absent.sortedWith(byName).map { ScheduleAbsence(it.employeeName, ScheduleText.kind(it.kind)) }
    return ScheduleDepartment(name, shifts, absences)
}

private fun personOf(entry: ScheduleEntry) =
    SchedulePerson(entry.employeeName, ScheduleText.kind(entry.kind).takeIf { entry.kind == ScheduleKind.SWAP })

private fun shiftOf(entry: ScheduleEntry): EntryShift =
    entry.shift ?: throw ApiError.IncompatibleResponse(IllegalStateException("entrada de turno sem o turno"))
