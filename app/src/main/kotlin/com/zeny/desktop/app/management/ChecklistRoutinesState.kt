package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.ChecklistRoutineInput
import com.zeny.desktop.core.facade.Department
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.AreaResponse
import com.zeny.desktop.sdk.model.ChecklistRoutineResponse
import com.zeny.desktop.sdk.model.ChecklistRoutineResponse.Frequency
import com.zeny.desktop.sdk.model.ChecklistSubjectDto
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import com.zeny.desktop.sdk.model.RoomResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import java.time.DayOfWeek
import kotlin.uuid.Uuid

private const val EMPLOYEES_READ = "staff.employees.read"
private const val ROOM_SUBJECT = "rooms.room"
private const val AREA_SUBJECT = "rooms.area"
private const val FIELD_NAME = "name"
private const val FIELD_TEMPLATE = "templateId"
private const val FIELD_DEPARTMENT = "departmentId"
private const val FIELD_WEEKDAYS = "weekdays"
private const val FIELD_DUE_AT = "dueAt"
private const val NAME_LIMIT = 120

/**
 * A aba "Rotinas" da seção "Checklists": a lista em ordem de nome (ativas e inativas) e o formulário (nome, modelo,
 * setor, frequência, dias da semana, horário `HH:mm` e local opcional, UH ou área). A semanal pede ao menos um dia; na
 * diária, `weekdays` vai `[]`. Só os modelos ativos com versão publicada são oferecidos, mais o modelo da rotina
 * aberta, mesmo inativo. Na alteração, o local lido volta quando o usuário não mexe nele (ADR 0016), mesmo de tipo
 * desconhecido ("Outro local"). Sem `checklists.templates.read`, `staff.employees.read` ou `rooms.registry.read`, o
 * nome aparece pelo identificador curto e o formulário diz por que não lista. Escreve com `checklists.routines.manage`.
 */
@Suppress("TooManyFunctions") // a base pede uma função por papel; o resto é o formulário
class ChecklistRoutinesState(
    private val source: ChecklistConfigSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<ChecklistRoutineResponse, ChecklistRoutineInput>(
        scope,
        permissions,
        CHECKLIST_ROUTINES_MANAGE,
        setOf(FIELD_NAME, FIELD_TEMPLATE, FIELD_DEPARTMENT, "frequency", FIELD_WEEKDAYS, FIELD_DUE_AT, "location"),
        mapOf(
            "UNKNOWN_CHECKLIST_TEMPLATE" to FIELD_TEMPLATE,
            "CHECKLIST_TEMPLATE_INACTIVE" to FIELD_TEMPLATE,
            "UNKNOWN_DEPARTMENT" to FIELD_DEPARTMENT,
        ),
    ) {
    var name by mutableStateOf("")
    var frequency by mutableStateOf(Frequency.DAILY)
    var dueAtText by mutableStateOf("")

    /** Os dias marcados (só valem na semanal). */
    var weekdays by mutableStateOf<Set<DayOfWeek>>(emptySet())
        private set

    /** O modelo escolhido; `null` enquanto não escolhido. */
    var templateId by mutableStateOf<String?>(null)
        private set

    /** O setor escolhido; `null` enquanto não escolhido. */
    var departmentId by mutableStateOf<String?>(null)
        private set

    /** O local que vai no envio: o lido, até o usuário escolher outro ou tirar. */
    var location by mutableStateOf<ChecklistSubjectDto?>(null)
        private set

    private var templates by mutableStateOf<List<ChecklistTemplateSummaryResponse>>(emptyList())
    private var departments by mutableStateOf<List<Department>>(emptyList())
    private var rooms by mutableStateOf<List<RoomResponse>>(emptyList())
    private var areas by mutableStateOf<List<AreaResponse>>(emptyList())

    val canListTemplates = CHECKLIST_TEMPLATES_READ in permissions
    val canListDepartments = EMPLOYEES_READ in permissions
    val canListLocations = ROOMS_REGISTRY_READ in permissions

    /** Os avisos do formulário sobre o que não dá para listar; vazios quando dá. */
    val templatesNote: String = if (canListTemplates) "" else ChecklistConfigText.TEMPLATES_NO_READ
    val departmentsNote: String = if (canListDepartments) "" else ChecklistConfigText.DEPARTMENTS_NO_READ
    val locationsNote: String = if (canListLocations) "" else ChecklistConfigText.LOCATIONS_NO_READ

    /** Os modelos ativos com versão publicada, mais o da rotina aberta, mesmo inativo, por nome. */
    val offeredTemplates: List<ChecklistTemplateSummaryResponse>
        get() =
            templates
                .filter { it.id.toString() == templateId || (it.active && it.publishedVersion.valueOrNull() != null) }
                .sortedBy { it.name.lowercase() }

    val offeredDepartments: List<Department> get() = departments
    val offeredRooms: List<RoomResponse> get() = rooms.filter { it.active || isChosen(ROOM_SUBJECT, it.id) }
    val offeredAreas: List<AreaResponse> get() = areas.filter { it.active || isChosen(AREA_SUBJECT, it.id) }

    /** O local do formulário, só para ler ("UH 101", "Área Piscina", "Outro local"); vazio sem local. */
    val locationLabel: String get() = location?.let(::subjectText).orEmpty()

    override val createdText = ChecklistConfigText.ROUTINE_CREATED
    override val savedText = ChecklistConfigText.ROUTINE_SAVED
    override val deactivatedText = ChecklistConfigText.ROUTINE_DEACTIVATED
    override val reactivatedText = ChecklistConfigText.ROUTINE_REACTIVATED

    init {
        reload()
    }

    fun chooseTemplate(id: String) {
        templateId = id
    }

    fun chooseDepartment(id: String) {
        departmentId = id
    }

    fun chooseRoom(id: String) {
        location = ChecklistSubjectDto(Uuid.parse(id), ROOM_SUBJECT)
    }

    fun chooseArea(id: String) {
        location = ChecklistSubjectDto(Uuid.parse(id), AREA_SUBJECT)
    }

    /** Tira o local: a rotina vale sem local. */
    fun clearLocation() {
        location = null
    }

    fun toggleWeekday(day: DayOfWeek) {
        weekdays = if (day in weekdays) weekdays - day else weekdays + day
    }

    /** "Diária" ou "Semanal: seg, qua, sex". */
    fun frequencyOf(item: ChecklistRoutineResponse): String =
        ChecklistConfigText.frequency(item.frequency == Frequency.DAILY, daysOf(item))

    /** O modelo da rotina pelo nome; sem a leitura, o identificador curto. */
    fun templateNameOf(item: ChecklistRoutineResponse): String =
        item.templateId.toString().let { id ->
            templates.firstOrNull { it.id.toString() == id }?.name ?: ChecklistConfigText.shortId(id)
        }

    fun departmentNameOf(item: ChecklistRoutineResponse): String =
        item.departmentId.toString().let { id ->
            departments.firstOrNull { it.id == id }?.name ?: ChecklistConfigText.shortId(id)
        }

    /** O local da rotina; vazio sem local. */
    fun locationOf(item: ChecklistRoutineResponse): String =
        (item.location as? Option.Some)?.value?.let(::subjectText).orEmpty()

    /** Abre o formulário vazio e relê as escolhas: um modelo publicado na outra aba já aparece. */
    override fun startCreate() {
        super.startCreate()
        refreshChoices()
    }

    /** Abre a edição e relê as escolhas, pelo mesmo motivo de [startCreate]. */
    override fun edit(item: ChecklistRoutineResponse) {
        super.edit(item)
        refreshChoices()
    }

    override suspend fun loadChoices() {
        if (canListTemplates) templates = readOr(emptyList()) { source.templates() }
        if (canListDepartments) departments = readOr(emptyList()) { source.departments() }
        if (canListLocations) {
            rooms = readOr(emptyList()) { source.rooms() }
            areas = readOr(emptyList()) { source.areas() }
        }
    }

    override suspend fun fetchAll(): List<ChecklistRoutineResponse> =
        source.routines().sortedWith(compareBy({ it.name.lowercase() }, { it.id.toString() }))

    override suspend fun fetchOne(id: String): RegistryVersion<ChecklistRoutineResponse> = source.routine(id)

    override suspend fun create(input: ChecklistRoutineInput): RegistryVersion<ChecklistRoutineResponse> =
        source.createRoutine(input)

    override suspend fun update(
        id: String,
        input: ChecklistRoutineInput,
        etag: String,
    ): RegistryVersion<ChecklistRoutineResponse> = source.updateRoutine(id, etag, input)

    override suspend fun setActive(
        item: ChecklistRoutineResponse,
        active: Boolean,
    ): ChecklistRoutineResponse =
        if (active) source.reactivateRoutine(item.id.toString()) else source.deactivateRoutine(item.id.toString())

    override fun idOf(item: ChecklistRoutineResponse): String = item.id.toString()

    override fun isActive(item: ChecklistRoutineResponse): Boolean = item.active

    override fun nameOf(item: ChecklistRoutineResponse): String = item.name

    override fun fill(item: ChecklistRoutineResponse?) {
        name = item?.name.orEmpty()
        templateId = item?.templateId?.toString()
        departmentId = item?.departmentId?.toString()
        frequency = item?.frequency ?: Frequency.DAILY
        weekdays = item?.let(::daysOf).orEmpty().toSet()
        dueAtText = item?.dueAt?.let(::hourMinute).orEmpty()
        location = (item?.location as? Option.Some)?.value
    }

    override fun checked(errors: MutableMap<String, String>): ChecklistRoutineInput? {
        val typedName = name.trim()
        when {
            typedName.isEmpty() -> errors[FIELD_NAME] = ChecklistConfigText.ROUTINE_NAME_REQUIRED
            typedName.length > NAME_LIMIT -> errors[FIELD_NAME] = ChecklistConfigText.ROUTINE_NAME_TOO_LONG
        }
        val template = templateId
        if (template == null) errors[FIELD_TEMPLATE] = ChecklistConfigText.TEMPLATE_REQUIRED
        val department = departmentId
        if (department == null) errors[FIELD_DEPARTMENT] = ChecklistConfigText.DEPARTMENT_REQUIRED
        val daily = frequency == Frequency.DAILY
        if (!daily && weekdays.isEmpty()) errors[FIELD_WEEKDAYS] = ChecklistConfigText.WEEKDAYS_REQUIRED
        val dueAt = typedTime(FIELD_DUE_AT, dueAtText, errors)
        if (errors.isNotEmpty()) return null
        return ChecklistRoutineInput(
            name = typedName,
            templateId = checkNotNull(template),
            departmentId = checkNotNull(department),
            frequency = frequency,
            weekdays = if (daily) emptyList() else weekdays.sorted(),
            dueAt = checkNotNull(dueAt),
            location = location,
        )
    }

    private fun daysOf(item: ChecklistRoutineResponse): List<DayOfWeek> =
        item.weekdays.map { DayOfWeek.valueOf(it.name) }.sorted()

    private fun isChosen(
        type: String,
        id: Uuid,
    ): Boolean = location?.let { it.type == type && it.id == id } == true

    private fun subjectText(subject: ChecklistSubjectDto): String {
        val id = subject.id?.toString()
        return when (subject.type) {
            ROOM_SUBJECT -> {
                val number = rooms.firstOrNull { it.id.toString() == id }?.number
                "${ChecklistConfigText.ROOM_PREFIX} ${number ?: shortOf(id)}"
            }

            AREA_SUBJECT -> {
                val areaName = areas.firstOrNull { it.id.toString() == id }?.name
                "${ChecklistConfigText.AREA_PREFIX} ${areaName ?: shortOf(id)}"
            }

            else -> {
                ChecklistConfigText.OTHER_LOCATION
            }
        }
    }

    private fun shortOf(id: String?): String = id?.let(ChecklistConfigText::shortId).orEmpty()

    private fun Option<Int?>.valueOrNull(): Int? = (this as? Option.Some)?.value
}
