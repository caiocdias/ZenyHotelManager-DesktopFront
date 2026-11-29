package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.GenerateInput
import com.zeny.desktop.core.facade.RecordEntriesInput
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.DepartmentResponse
import com.zeny.desktop.sdk.model.EmployeeResponse
import com.zeny.desktop.sdk.model.ShiftResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private const val FIELD_FROM = "from"
private const val FIELD_TO = "to"
private const val FIELD_EMPLOYEE = "employeeId"
private const val FIELD_SHIFT = "shiftId"
private const val FIELD_NOTE = "note"
private const val MAX_PERIOD_DAYS = 92L // dias do período, contando as duas pontas
private const val DEFAULT_PERIOD_DAYS = 6L
private const val MAX_NOTE_LENGTH = 200
private const val PERIOD_IN_PAST = "SCHEDULE_PERIOD_IN_PAST"

/**
 * A aba "Montar escala" da seção "Pessoal": gera a escala de um período (de/até, de todos, de um setor ou de um
 * colaborador) a partir dos padrões ativos e lança a entrada avulsa (turno, troca, folga, falta ou férias) de um
 * colaborador numa data ou num intervalo. Os textos de data são dd/mm/aaaa; a data inválida, o fim antes do início, o
 * período de mais de 92 dias e a nota longa são recusados no campo, sem rede. A geração que começa antes da data
 * operacional também, quando o dia do hotel foi lido; sem ele, quem recusa é o servidor (`422 SCHEDULE_PERIOD_IN_PAST`,
 * que cai no campo "De"). Turno e troca exigem o turno; folga, falta e férias não o mandam. Uma escrita por vez: o
 * duplo clique manda uma requisição só. Escreve com `staff.schedule.manage`; a nota fica fora do [toString].
 */
@Suppress("TooManyFunctions") // duas ações do mesmo cadastro: os campos, as escolhas e a validação de cada uma
class ScheduleBuildState(
    private val source: StaffConfigSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    /** Pode ler colaboradores, turnos e setores (`staff.employees.read`); sem isso, as escolhas não são lidas. */
    val choicesAllowed = STAFF_EMPLOYEES_READ in permissions
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false

    /** Pode gerar e lançar: tem `staff.schedule.manage`. */
    val canManage = STAFF_SCHEDULE_MANAGE in permissions

    /** O dia operacional do hotel; `null` enquanto não lido (ou se a leitura falhou). */
    var businessDate by mutableStateOf<BusinessDate?>(null)
        private set

    /** Os setores, os colaboradores e os turnos para as escolhas; `choicesRead` é `false` se alguma leitura falhou. */
    var departments by mutableStateOf<List<DepartmentResponse>>(emptyList())
        private set
    private var employees by mutableStateOf<List<EmployeeResponse>>(emptyList())
    var shifts by mutableStateOf<List<ShiftResponse>>(emptyList())
        private set
    var choicesRead by mutableStateOf(true)
        private set
    var loading by mutableStateOf(true)
        private set

    /** Os colaboradores ativos, os únicos que o servidor aceita. */
    val activeEmployees: List<EmployeeResponse> get() = employees.filter { it.active }

    // gerar
    var generateFrom by mutableStateOf("")
    var generateTo by mutableStateOf("")
    var generateDepartmentId by mutableStateOf<String?>(null)
        private set
    var generateEmployeeId by mutableStateOf<String?>(null)
        private set
    var generating by mutableStateOf(false)
        private set
    var generateErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** O que a geração fez, da resposta do servidor, em pt-BR. */
    var generationResult by mutableStateOf<String?>(null)
        private set

    /** A recusa da geração que não é de um campo. */
    var generateMessage by mutableStateOf<String?>(null)
        private set

    // lançar
    var entryEmployeeId by mutableStateOf<String?>(null)
        private set
    var entryKind by mutableStateOf(ScheduleKind.SHIFT)
        private set
    var entryShiftId by mutableStateOf<String?>(null)
        private set
    var entryFrom by mutableStateOf("")
    var entryTo by mutableStateOf("")
    var entryNote by mutableStateOf("")
    var recording by mutableStateOf(false)
        private set
    var entryErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var recordResult by mutableStateOf<String?>(null)
        private set
    var recordMessage by mutableStateOf<String?>(null)
        private set

    /** O tipo da entrada pede o turno (turno e troca). */
    val entryNeedsShift: Boolean get() = entryKind == ScheduleKind.SHIFT || entryKind == ScheduleKind.SWAP

    init {
        load()
    }

    fun chooseGenerateDepartment(id: String?) {
        generateDepartmentId = id
        if (id != null) generateEmployeeId = null
    }

    fun chooseGenerateEmployee(id: String?) {
        if (id != null && activeEmployees.none { it.id.toString() == id }) return
        generateEmployeeId = id
        if (id != null) generateDepartmentId = null
    }

    fun chooseEntryEmployee(id: String) {
        if (activeEmployees.any { it.id.toString() == id }) entryEmployeeId = id
    }

    fun chooseEntryKind(kind: ScheduleKind) {
        entryKind = kind
        if (!entryNeedsShift) entryShiftId = null
    }

    fun chooseEntryShift(id: String) {
        if (entryNeedsShift && shifts.any { it.id.toString() == id }) entryShiftId = id
    }

    /** O nome do setor do turno, para distinguir turnos de mesmo nome; vazio se desconhecido. */
    fun departmentNameOf(shift: ShiftResponse): String =
        departments.firstOrNull { it.id == shift.departmentId }?.name.orEmpty()

    /** Gera a escala do período; uma escrita por vez. */
    fun generate() {
        if (closed || !canManage || busy) return
        val errors = mutableMapOf<String, String>()
        val period = checkedPeriod(generateFrom, generateTo, requireEnd = true, errors, pastCheck = true)
        generateErrors = errors
        generationResult = null
        generateMessage = null
        if (period == null) return
        val input = GenerateInput(period.first, period.second, generateDepartmentId, generateEmployeeId)
        generating = true
        ownScope.launch {
            try {
                val result = source.generateSchedule(input)
                currentCoroutineContext().ensureActive()
                generationResult = StaffConfigText.generationSummary(result)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                failGenerate(e.asApiError())
            } finally {
                generating = false
            }
        }
    }

    /** Lança a entrada avulsa; uma escrita por vez. */
    fun record() {
        if (closed || !canManage || busy) return
        val errors = mutableMapOf<String, String>()
        val input = checkedEntry(errors)
        entryErrors = errors
        recordResult = null
        recordMessage = null
        if (input == null) return
        recording = true
        ownScope.launch {
            try {
                source.recordEntries(input)
                currentCoroutineContext().ensureActive()
                recordResult = StaffConfigText.ENTRY_RECORDED
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                recordMessage = e.asApiError().let { StaffConfigText.refusalOf(it) ?: it.userMessage }
            } finally {
                recording = false
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    // a nota e os nomes ficam de fora
    override fun toString(): String = "ScheduleBuildState(generating=$generating, recording=$recording)"

    private val busy: Boolean get() = generating || recording

    /** Relê o dia operacional e as escolhas (colaboradores, turnos e setores), sem tocar no que foi digitado. */
    fun refreshChoices() {
        if (!closed) load()
    }

    private fun load() {
        ownScope.launch {
            val day = readOr<BusinessDay?>(null) { source.businessDay() }
            businessDate = day?.date
            val people = if (choicesAllowed) readOr<List<EmployeeResponse>?>(null) { source.employees() } else null
            val read = if (choicesAllowed) readOr<List<ShiftResponse>?>(null) { source.shifts() } else null
            val named = if (choicesAllowed) readOr<List<DepartmentResponse>?>(null) { source.departments() } else null
            choicesRead = !choicesAllowed || (people != null && read != null && named != null)
            people?.let { employees = it }
            read?.let { shifts = it }
            named?.let { departments = it }
            day?.date?.let { today ->
                if (generateFrom.isBlank()) generateFrom = DateInput.format(today)
                if (generateTo.isBlank()) generateTo = dateText(today.value.plusDays(DEFAULT_PERIOD_DAYS))
                if (entryFrom.isBlank()) entryFrom = DateInput.format(today)
            }
            loading = false
        }
    }

    private fun failGenerate(error: ApiError) {
        if (error is ApiError.Problem && error.code == PERIOD_IN_PAST) {
            generateErrors = mapOf(FIELD_FROM to error.userMessage)
        } else {
            generateMessage = StaffConfigText.refusalOf(error) ?: error.userMessage
        }
    }

    private fun checkedEntry(errors: MutableMap<String, String>): RecordEntriesInput? {
        val employee = entryEmployeeId
        if (employee == null) errors[FIELD_EMPLOYEE] = StaffConfigText.EMPLOYEE_REQUIRED
        val shift = entryShiftId.takeIf { entryNeedsShift }
        if (entryNeedsShift && shift == null) errors[FIELD_SHIFT] = StaffConfigText.SHIFT_REQUIRED
        val period = checkedPeriod(entryFrom, entryTo, requireEnd = false, errors, pastCheck = false)
        val note = entryNote.trim().takeIf { it.isNotEmpty() }
        if (note != null && note.length > MAX_NOTE_LENGTH) errors[FIELD_NOTE] = StaffConfigText.NOTE_TOO_LONG
        if (errors.isNotEmpty() || employee == null || period == null) return null
        val end = period.second.takeIf { entryTo.isNotBlank() }
        return RecordEntriesInput(employee, entryKind, shift, period.first, end, note)
    }

    /** O período dos dois campos de data, ou `null` com o erro de cada campo em [errors], sem ir à rede. */
    private fun checkedPeriod(
        fromText: String,
        toText: String,
        requireEnd: Boolean,
        errors: MutableMap<String, String>,
        pastCheck: Boolean,
    ): Pair<LocalDate, LocalDate>? {
        val from = typedDate(FIELD_FROM, fromText, required = true, errors)
        val to = typedDate(FIELD_TO, toText, required = requireEnd, errors)
        if (from == null || errors.containsKey(FIELD_TO)) return null
        val end = to ?: from
        val today = businessDate?.value
        when {
            end.isBefore(from) -> {
                errors[FIELD_TO] = StaffConfigText.ENDS_BEFORE_START
            }

            ChronoUnit.DAYS.between(from, end) >= MAX_PERIOD_DAYS -> {
                errors[FIELD_TO] = StaffConfigText.PERIOD_TOO_LONG
            }

            pastCheck && today != null && from.isBefore(today) -> {
                errors[FIELD_FROM] = StaffConfigText.generatePast(dateText(today))
            }
        }
        return if (errors.isEmpty()) from to end else null
    }

    private fun typedDate(
        field: String,
        text: String,
        required: Boolean,
        errors: MutableMap<String, String>,
    ): LocalDate? =
        when (val parsed = DateInput.parse(text)) {
            is InputResult.Valid -> {
                parsed.value.value
            }

            is InputResult.Invalid -> {
                errors[field] = StaffConfigText.DATE_INVALID
                null
            }

            InputResult.Empty -> {
                if (required) errors[field] = RoomRegistryText.REQUIRED
                null
            }
        }

    private fun dateText(date: LocalDate): String = DateInput.format(BusinessDate(date))
}
