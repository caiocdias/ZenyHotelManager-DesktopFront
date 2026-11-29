package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PatternKind
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.SchedulePatternInput
import com.zeny.desktop.core.facade.SchedulePatternUpdateInput
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.EmployeeResponse
import com.zeny.desktop.sdk.model.SchedulePatternResponse
import com.zeny.desktop.sdk.model.ShiftResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import java.text.Collator
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

private const val PATTERN_EMPLOYEE = "employeeId"
private const val PATTERN_KIND = "kind"
private const val PATTERN_SHIFT = "shiftId"
private const val PATTERN_STARTS_ON = "startsOn"
private const val PATTERN_ENDS_ON = "endsOn"
private const val PATTERN_WEEKDAYS = "weekdays"
private const val SHORT_ID = 8
private val BY_NAME: Collator = Collator.getInstance(Locale.forLanguageTag("pt-BR"))

/**
 * A aba "Padrões" da seção "Pessoal": os padrões de escala (de um colaborador escolhido no filtro, ou de todos), com o
 * tipo, o turno, o período e os dias da semana. Criar (com um colaborador ativo e um turno do setor dele), alterar
 * (o colaborador não muda) e desativar; o contrato não tem reativar. O fixo exige ao menos um dia; 12x36 e 6x1 mandam
 * os dias vazios; o fim antes do início é recusado no campo, sem rede. A escala só muda ao gerar: cada salvamento diz
 * isso. Escreve com `staff.schedule.manage`.
 */
@Suppress("TooManyFunctions") // a base pede uma função por papel; o resto é o formulário
class SchedulePatternsState(
    private val source: StaffConfigSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<SchedulePatternResponse, SchedulePatternInput>(
        scope,
        permissions,
        STAFF_SCHEDULE_MANAGE,
        setOf(PATTERN_EMPLOYEE, PATTERN_KIND, PATTERN_SHIFT, PATTERN_STARTS_ON, PATTERN_ENDS_ON, PATTERN_WEEKDAYS),
        emptyMap(),
    ) {
    var kind by mutableStateOf(PatternKind.TWELVE_THIRTY_SIX)
        private set
    var startsOn by mutableStateOf("")
    var endsOn by mutableStateOf("")

    /** Os dias do padrão fixo. */
    var weekdays by mutableStateOf<Set<DayOfWeek>>(emptySet())
        private set

    /** O colaborador do padrão (escolhido na criação, lido na edição); `null` enquanto não escolhido. */
    var employeeId by mutableStateOf<String?>(null)
        private set

    /** O turno do padrão; `null` enquanto não escolhido. */
    var shiftId by mutableStateOf<String?>(null)
        private set

    /** O colaborador só se escolhe ao criar; na edição ele é só leitura. */
    var employeeEditable by mutableStateOf(true)
        private set

    /** O filtro da lista; `null` mostra os padrões de todos. */
    var employeeFilter by mutableStateOf<String?>(null)
        private set

    /** Todos os colaboradores (para o filtro e os nomes da lista). */
    var employees by mutableStateOf<List<EmployeeResponse>>(emptyList())
        private set

    /** Os colaboradores foram lidos; `false` é falha (ou falta de permissão) de leitura. */
    var employeesRead by mutableStateOf(true)
        private set

    /** Pode ler colaboradores e turnos (`staff.employees.read`); sem isso, as escolhas não são lidas. */
    val choicesAllowed = STAFF_EMPLOYEES_READ in permissions
    private var shifts by mutableStateOf<List<ShiftResponse>>(emptyList())

    /** Os turnos foram lidos; `false` é falha (ou falta de permissão) de leitura. */
    var shiftsRead by mutableStateOf(true)
        private set

    /** Os colaboradores ativos que o formulário oferece. */
    val activeEmployees: List<EmployeeResponse> get() = employees.filter { it.active }

    /** Os turnos do setor do colaborador escolhido; sem colaborador, nenhum. */
    val shiftsOffered: List<ShiftResponse>
        get() {
            val department = employees.firstOrNull { it.id.toString() == employeeId }?.departmentId
            return shifts.filter { it.departmentId == department }
        }

    /** Por colaborador (em ordem de nome) e, dentro dele, pelo início do período. */
    override val visible: List<SchedulePatternResponse>
        get() {
            val names = employees.associate { it.id to it.name }
            return super.visible.sortedWith(
                compareBy<SchedulePatternResponse, String>(BY_NAME) { names[it.employeeId].orEmpty() }
                    .thenBy { it.startsOn },
            )
        }

    override val createdText = StaffConfigText.PATTERN_CREATED
    override val savedText = StaffConfigText.PATTERN_SAVED
    override val deactivatedText = StaffConfigText.PATTERN_DEACTIVATED

    // o contrato não tem reativar
    override val reactivatedText = ""

    init {
        reload()
    }

    override fun refusalMessage(error: ApiError): String? = StaffConfigText.refusalOf(error)

    /** Padrão só se desativa. */
    override fun canToggle(item: SchedulePatternResponse): Boolean = item.active

    /** Muda o filtro e relê a lista; com o formulário aberto (ou um envio em voo), não muda, para não perdê-lo. */
    fun chooseEmployeeFilter(id: String?) {
        if (formOpen || saving) return
        employeeFilter = id
        reload()
    }

    /** Escolhe o colaborador (ativo) do padrão novo; o turno que não é do setor dele sai. */
    fun chooseEmployee(id: String) {
        if (!employeeEditable || activeEmployees.none { it.id.toString() == id }) return
        employeeId = id
        if (shiftsOffered.none { it.id.toString() == shiftId }) shiftId = null
    }

    fun chooseShift(id: String) {
        if (shiftsOffered.any { it.id.toString() == id }) shiftId = id
    }

    fun chooseKind(chosen: PatternKind) {
        kind = chosen
    }

    fun toggleWeekday(day: DayOfWeek) {
        weekdays = if (day in weekdays) weekdays - day else weekdays + day
    }

    fun employeeNameOf(item: SchedulePatternResponse): String =
        employees.firstOrNull { it.id == item.employeeId }?.name ?: item.employeeId.toString().take(SHORT_ID)

    fun shiftNameOf(item: SchedulePatternResponse): String =
        shifts.firstOrNull { it.id == item.shiftId }?.name ?: item.shiftId.toString().take(SHORT_ID)

    /** "Fixo · Manhã · 01/12/2026 a 31/12/2026 · Seg, Sex"; sem fim, "sem fim". */
    fun summaryOf(item: SchedulePatternResponse): String {
        val end = (item.endsOn as? Option.Some)?.value?.let(::dateText) ?: StaffConfigText.OPEN_ENDED
        val parts = mutableListOf(StaffConfigText.patternKind(item.kind.value), shiftNameOf(item))
        parts += "${dateText(item.startsOn)} a $end"
        val days = item.weekdays.map { StaffConfigText.weekday(DayOfWeek.valueOf(it.value)) }
        if (days.isNotEmpty()) parts += days.joinToString(", ")
        return parts.joinToString(" · ")
    }

    override suspend fun loadChoices() {
        if (!choicesAllowed) return
        val people = readOr<List<EmployeeResponse>?>(null) { source.employees() }
        employeesRead = people != null
        if (people != null) employees = people
        val read = readOr<List<ShiftResponse>?>(null) { source.shifts() }
        shiftsRead = read != null
        if (read != null) shifts = read
    }

    override suspend fun fetchAll(): List<SchedulePatternResponse> = source.schedulePatterns(employeeFilter)

    override suspend fun fetchOne(id: String): RegistryVersion<SchedulePatternResponse> = source.schedulePattern(id)

    override suspend fun create(input: SchedulePatternInput): RegistryVersion<SchedulePatternResponse> =
        source.createSchedulePattern(input)

    override suspend fun update(
        id: String,
        input: SchedulePatternInput,
        etag: String,
    ): RegistryVersion<SchedulePatternResponse> =
        source.updateSchedulePattern(
            id,
            etag,
            SchedulePatternUpdateInput(input.kind, input.shiftId, input.startsOn, input.endsOn, input.weekdays),
        )

    override suspend fun setActive(
        item: SchedulePatternResponse,
        active: Boolean,
    ): SchedulePatternResponse =
        if (active) {
            throw UnsupportedOperationException("padrão não tem reativar")
        } else {
            source.deactivateSchedulePattern(idOf(item))
        }

    override fun idOf(item: SchedulePatternResponse): String = item.id.toString()

    override fun isActive(item: SchedulePatternResponse): Boolean = item.active

    override fun nameOf(item: SchedulePatternResponse): String = "${employeeNameOf(item)} (${summaryOf(item)})"

    override fun fill(item: SchedulePatternResponse?) {
        kind = item?.let { PatternKind.valueOf(it.kind.name) } ?: PatternKind.TWELVE_THIRTY_SIX
        startsOn = item?.let { dateText(it.startsOn) }.orEmpty()
        endsOn = item?.let { (it.endsOn as? Option.Some)?.value?.let(::dateText) }.orEmpty()
        weekdays =
            item
                ?.weekdays
                ?.map { DayOfWeek.valueOf(it.value) }
                ?.toSet()
                .orEmpty()
        employeeId =
            item?.employeeId?.toString()
                ?: employeeFilter?.takeIf { id -> activeEmployees.any { it.id.toString() == id } }
        shiftId = item?.shiftId?.toString()
        employeeEditable = item == null
    }

    override fun checked(errors: MutableMap<String, String>): SchedulePatternInput? {
        val chosenEmployee = employeeId
        if (chosenEmployee == null) errors[PATTERN_EMPLOYEE] = StaffConfigText.EMPLOYEE_REQUIRED
        val chosenShift = shiftId
        if (chosenShift == null) errors[PATTERN_SHIFT] = StaffConfigText.SHIFT_REQUIRED
        val start = typedDate(PATTERN_STARTS_ON, startsOn, required = true, errors)
        val end = typedDate(PATTERN_ENDS_ON, endsOn, required = false, errors)
        if (start != null && end != null && end.isBefore(start)) {
            errors[PATTERN_ENDS_ON] = StaffConfigText.ENDS_BEFORE_START
        }
        if (kind == PatternKind.FIXED && weekdays.isEmpty()) {
            errors[PATTERN_WEEKDAYS] = StaffConfigText.WEEKDAYS_REQUIRED
        }
        if (errors.isNotEmpty()) return null
        val days = if (kind == PatternKind.FIXED) weekdays else emptySet()
        return SchedulePatternInput(
            checkNotNull(chosenEmployee),
            kind,
            checkNotNull(chosenShift),
            checkNotNull(start),
            end,
            days,
        )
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

    private fun dateText(iso: String): String =
        runCatching { DateInput.format(BusinessDate(LocalDate.parse(iso))) }.getOrDefault(iso)
}
