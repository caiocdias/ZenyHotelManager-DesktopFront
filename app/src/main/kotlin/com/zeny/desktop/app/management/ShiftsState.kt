package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.ShiftInput
import com.zeny.desktop.core.facade.ShiftUpdateInput
import com.zeny.desktop.sdk.model.DepartmentResponse
import com.zeny.desktop.sdk.model.ShiftResponse
import kotlinx.coroutines.CoroutineScope
import java.time.LocalTime

private const val SHIFT_NAME = "name"
private const val SHIFT_START = "start"
private const val SHIFT_END = "end"
private const val SHIFT_DEPARTMENT = "departmentId"
private const val SHIFT_NAME_MAX = 60

/**
 * A aba "Turnos" da seção "Pessoal": a lista por setor (na ordem dos setores, depois pelo início), com o início, o
 * fim e o "atravessa a meia-noite" que o servidor devolve (o front nunca o calcula). Criar num setor e alterar nome e
 * horários (o setor não muda). Os horários são `HH:mm`, sem segundos; início igual ao fim é recusado no campo, sem
 * rede, e fim antes do início é aceito. O nome é único no setor (`409` marca `name`). Escreve com
 * `staff.employees.manage`; turno não tem desativar.
 */
@Suppress("TooManyFunctions") // a base pede uma função por papel; o resto é o formulário
class ShiftsState(
    private val source: StaffConfigSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<ShiftResponse, ShiftInput>(
        scope,
        permissions,
        STAFF_EMPLOYEES_MANAGE,
        setOf(SHIFT_NAME, SHIFT_START, SHIFT_END, SHIFT_DEPARTMENT),
        mapOf("SHIFT_NAME_ALREADY_IN_USE" to SHIFT_NAME),
    ) {
    var name by mutableStateOf("")
    var start by mutableStateOf("")
    var end by mutableStateOf("")

    /** O setor do turno (escolhido na criação, lido na edição); `null` enquanto não escolhido. */
    var departmentId by mutableStateOf<String?>(null)
        private set

    /** O setor só se escolhe ao criar; na edição ele é só leitura. */
    var departmentEditable by mutableStateOf(true)
        private set

    /** Os setores que o formulário oferece, na ordem do servidor. */
    var departments by mutableStateOf<List<DepartmentResponse>>(emptyList())
        private set

    /** Os setores foram lidos; `false` é falha de leitura (o setor lido segue só pelo identificador). */
    var departmentsRead by mutableStateOf(true)
        private set

    override val supportsDeactivation: Boolean get() = false

    override val createdText = StaffConfigText.SHIFT_CREATED
    override val savedText = StaffConfigText.SHIFT_SAVED

    // turno não tem desativar nem reativar
    override val deactivatedText = ""
    override val reactivatedText = ""

    init {
        reload()
    }

    override fun refusalMessage(error: ApiError): String? = StaffConfigText.refusalOf(error)

    fun chooseDepartment(id: String) {
        if (departmentEditable) departmentId = id
    }

    /** O nome do setor do [item]; sem a leitura dos setores, o começo do identificador. */
    fun departmentNameOf(item: ShiftResponse): String =
        departments.firstOrNull { it.id == item.departmentId }?.name
            ?: item.departmentId.toString().take(SHORT_ID)

    /** "06:00 às 14:00", mais "atravessa a meia-noite" quando o servidor diz que atravessa. */
    fun summaryOf(item: ShiftResponse): String {
        val parts = mutableListOf("${hourMinute(item.start)} às ${hourMinute(item.end)}")
        if (item.crossesMidnight) parts += StaffConfigText.CROSSES_MIDNIGHT
        return parts.joinToString(" · ")
    }

    override suspend fun loadChoices() {
        val read = readOr<List<DepartmentResponse>?>(null) { source.departments() }
        departmentsRead = read != null
        if (read != null) departments = read
    }

    /** Por setor (na ordem do servidor), depois pelo início e pelo nome. */
    override val visible: List<ShiftResponse>
        get() {
            val order = departments.mapIndexed { index, department -> department.id to index }.toMap()
            return super.visible.sortedWith(
                compareBy<ShiftResponse> { order[it.departmentId] ?: Int.MAX_VALUE }
                    .thenBy { hourMinute(it.start) }
                    .thenBy { it.name },
            )
        }

    override suspend fun fetchAll(): List<ShiftResponse> = source.shifts()

    override suspend fun fetchOne(id: String): RegistryVersion<ShiftResponse> = source.shift(id)

    override suspend fun create(input: ShiftInput): RegistryVersion<ShiftResponse> = source.createShift(input)

    override suspend fun update(
        id: String,
        input: ShiftInput,
        etag: String,
    ): RegistryVersion<ShiftResponse> =
        source.updateShift(id, etag, ShiftUpdateInput(input.name, input.start, input.end))

    override suspend fun setActive(
        item: ShiftResponse,
        active: Boolean,
    ): ShiftResponse = throw UnsupportedOperationException("turno não tem desativar")

    override fun idOf(item: ShiftResponse): String = item.id.toString()

    override fun isActive(item: ShiftResponse): Boolean = true

    override fun nameOf(item: ShiftResponse): String = item.name

    override fun fill(item: ShiftResponse?) {
        name = item?.name.orEmpty()
        start = item?.let { hourMinute(it.start) }.orEmpty()
        end = item?.let { hourMinute(it.end) }.orEmpty()
        departmentId = item?.departmentId?.toString()
        departmentEditable = item == null
    }

    override fun checked(errors: MutableMap<String, String>): ShiftInput? {
        val typedName = name.trim()
        if (typedName.isEmpty()) {
            errors[SHIFT_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > SHIFT_NAME_MAX) {
            errors[SHIFT_NAME] = StaffConfigText.SHIFT_NAME_TOO_LONG
        }
        val chosen = departmentId
        if (chosen == null) errors[SHIFT_DEPARTMENT] = StaffConfigText.DEPARTMENT_REQUIRED
        val typedStart = typedTime(SHIFT_START, start, errors)?.let(LocalTime::parse)
        val typedEnd = typedTime(SHIFT_END, end, errors)?.let(LocalTime::parse)
        if (typedStart != null && typedStart == typedEnd) errors[SHIFT_END] = StaffConfigText.TIMES_EQUAL
        if (errors.isNotEmpty() || typedStart == null || typedEnd == null) return null
        return ShiftInput(checkNotNull(chosen), typedName, typedStart, typedEnd)
    }
}

private const val SHORT_ID = 8
