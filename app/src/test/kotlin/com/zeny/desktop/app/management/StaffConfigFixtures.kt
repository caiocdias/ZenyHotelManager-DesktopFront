package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.EmployeeInput
import com.zeny.desktop.core.facade.GenerateInput
import com.zeny.desktop.core.facade.GenerationResult
import com.zeny.desktop.core.facade.RecordEntriesInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.ScheduleEntry
import com.zeny.desktop.core.facade.SchedulePatternInput
import com.zeny.desktop.core.facade.SchedulePatternUpdateInput
import com.zeny.desktop.core.facade.ShiftInput
import com.zeny.desktop.core.facade.ShiftUpdateInput
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.DepartmentResponse
import com.zeny.desktop.sdk.model.EmployeeResponse
import com.zeny.desktop.sdk.model.SchedulePatternResponse
import com.zeny.desktop.sdk.model.ShiftResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import java.time.LocalDate
import kotlin.uuid.Uuid

internal const val DEPARTMENT_RECEPTION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc101"
internal const val DEPARTMENT_CUSTOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc102"
internal const val DEPARTMENT_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc103"
internal const val SHIFT_MORNING = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc201"
internal const val SHIFT_NIGHT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc202"
internal const val SHIFT_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc203"
internal const val EMPLOYEE_ANA = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc301"
internal const val EMPLOYEE_BRUNO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc302"
internal const val EMPLOYEE_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc303"
internal const val PATTERN_FIXED = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc401"
internal const val PATTERN_OLD = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc402"
internal const val PATTERN_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc403"
private const val STAMP = "2026-11-12T10:00:00Z"

internal fun departmentResponse(
    id: String = DEPARTMENT_RECEPTION,
    name: String = "Recepção",
    key: DepartmentResponse.Key? = DepartmentResponse.Key.RECEPTION,
) = DepartmentResponse(
    createdAt = STAMP,
    id = Uuid.parse(id),
    key = Option.Some(key),
    name = name,
    updatedAt = STAMP,
)

@Suppress("LongParameterList") // o turno lido, campo a campo
internal fun shiftResponse(
    id: String = SHIFT_MORNING,
    department: String = DEPARTMENT_RECEPTION,
    name: String = "Manhã",
    start: String = "06:00",
    end: String = "14:00",
    crossesMidnight: Boolean = false,
) = ShiftResponse(
    createdAt = STAMP,
    crossesMidnight = crossesMidnight,
    departmentId = Uuid.parse(department),
    end = end,
    id = Uuid.parse(id),
    name = name,
    start = start,
    updatedAt = STAMP,
)

@Suppress("LongParameterList") // o colaborador lido, campo a campo
internal fun employeeResponse(
    id: String = EMPLOYEE_ANA,
    department: String = DEPARTMENT_RECEPTION,
    name: String = "Ana Souza",
    position: String = "Recepcionista",
    active: Boolean = true,
    userId: String? = null,
    email: String? = null,
    phone: String? = null,
) = EmployeeResponse(
    active = active,
    createdAt = STAMP,
    departmentId = Uuid.parse(department),
    email = Option.Some(email),
    id = Uuid.parse(id),
    name = name,
    phone = Option.Some(phone),
    position = position,
    updatedAt = STAMP,
    userId = Option.Some(userId?.let(Uuid::parse)),
)

@Suppress("LongParameterList") // o padrão lido, campo a campo
internal fun patternResponse(
    id: String = PATTERN_FIXED,
    employee: String = EMPLOYEE_ANA,
    kind: SchedulePatternResponse.Kind = SchedulePatternResponse.Kind.FIXED,
    shift: String = SHIFT_MORNING,
    startsOn: String = "2026-12-01",
    endsOn: String? = null,
    weekdays: List<SchedulePatternResponse.WeekdaysItem> =
        listOf(SchedulePatternResponse.WeekdaysItem.MONDAY, SchedulePatternResponse.WeekdaysItem.FRIDAY),
    active: Boolean = true,
) = SchedulePatternResponse(
    active = active,
    createdAt = STAMP,
    employeeId = Uuid.parse(employee),
    endsOn = Option.Some(endsOn),
    id = Uuid.parse(id),
    kind = kind,
    shiftId = Uuid.parse(shift),
    startsOn = startsOn,
    updatedAt = STAMP,
    weekdays = weekdays,
)

/** Servidor de mentira de pessoal: a lista é o estado; cada escrita é registrada. */
internal class FakeStaffConfigSource : StaffConfigSource {
    val departments =
        mutableListOf(
            departmentResponse(),
            departmentResponse(DEPARTMENT_CUSTOM, "Lavanderia", key = null),
        )
    val shifts =
        mutableListOf(
            shiftResponse(),
            shiftResponse(SHIFT_NIGHT, DEPARTMENT_CUSTOM, "Noite", "19:00", "07:00", crossesMidnight = true),
        )
    val departmentOneReads = mutableListOf<String>()
    val departmentCreates = mutableListOf<String>()
    val departmentUpdates = mutableListOf<Triple<String, String, String>>()
    val shiftOneReads = mutableListOf<String>()
    val shiftCreates = mutableListOf<ShiftInput>()
    val shiftUpdates = mutableListOf<Triple<String, String, ShiftUpdateInput>>()
    val employees =
        mutableListOf(
            employeeResponse(userId = USER_BIA, email = "ana@hotel.test", phone = "+55 11 98765-4321"),
            employeeResponse(EMPLOYEE_BRUNO, DEPARTMENT_CUSTOM, "Bruno Lima", "Lavador", active = false),
        )
    val patterns =
        mutableListOf(
            patternResponse(),
            patternResponse(
                PATTERN_OLD,
                kind = SchedulePatternResponse.Kind.TWELVE_THIRTY_SIX,
                weekdays = emptyList(),
                active = false,
            ),
        )
    val employeeOneReads = mutableListOf<String>()
    val employeeCreates = mutableListOf<EmployeeInput>()
    val employeeUpdates = mutableListOf<Triple<String, String, EmployeeInput>>()
    val employeeToggles = mutableListOf<Pair<String, Boolean>>()
    val patternOneReads = mutableListOf<String>()
    val patternCreates = mutableListOf<SchedulePatternInput>()
    val patternUpdates = mutableListOf<Triple<String, String, SchedulePatternUpdateInput>>()
    val patternDeactivations = mutableListOf<String>()
    var employeeListReads = 0
    var patternListReads = 0
    var departmentListReads = 0
    var shiftListReads = 0

    /** O que a criação do turno devolve em `crossesMidnight` (o servidor decide; o front não calcula). */
    var createdCrossesMidnight = false

    /** Com valor, a escrita espera por ele. */
    var gate: CompletableDeferred<Unit>? = null
    var failWith: Exception? = null

    override suspend fun departments(): List<DepartmentResponse> {
        departmentListReads++
        return departments.toList()
    }

    override suspend fun department(id: String): RegistryVersion<DepartmentResponse> {
        departmentOneReads += id
        return RegistryVersion(departments.first { it.id.toString() == id }, "\"d${departmentOneReads.size}\"")
    }

    override suspend fun createDepartment(name: String): RegistryVersion<DepartmentResponse> {
        departmentCreates += name
        gate?.await()
        failWith?.let { throw it }
        val created = departmentResponse(DEPARTMENT_NEW, name, key = null)
        departments += created
        return RegistryVersion(created, "\"dc1\"")
    }

    override suspend fun updateDepartment(
        id: String,
        etag: String,
        name: String,
    ): RegistryVersion<DepartmentResponse> {
        departmentUpdates += Triple(id, etag, name)
        gate?.await()
        failWith?.let { throw it }
        val saved = departments.first { it.id.toString() == id }.copy(name = name)
        departments.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"du${departmentUpdates.size}\"")
    }

    override suspend fun shifts(departmentId: String?): List<ShiftResponse> {
        shiftListReads++
        return shifts.filter { departmentId == null || it.departmentId.toString() == departmentId }
    }

    override suspend fun shift(id: String): RegistryVersion<ShiftResponse> {
        shiftOneReads += id
        return RegistryVersion(shifts.first { it.id.toString() == id }, "\"s${shiftOneReads.size}\"")
    }

    override suspend fun createShift(input: ShiftInput): RegistryVersion<ShiftResponse> {
        shiftCreates += input
        gate?.await()
        failWith?.let { throw it }
        val created =
            shiftResponse(
                SHIFT_NEW,
                input.departmentId,
                input.name,
                input.start.toString(),
                input.end.toString(),
                createdCrossesMidnight,
            )
        shifts += created
        return RegistryVersion(created, "\"sc1\"")
    }

    override suspend fun updateShift(
        id: String,
        etag: String,
        input: ShiftUpdateInput,
    ): RegistryVersion<ShiftResponse> {
        shiftUpdates += Triple(id, etag, input)
        gate?.await()
        failWith?.let { throw it }
        val saved =
            shifts.first { it.id.toString() == id }.copy(
                name = input.name,
                start = input.start.toString(),
                end = input.end.toString(),
            )
        shifts.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"su${shiftUpdates.size}\"")
    }

    override suspend fun employees(
        departmentId: String?,
        active: Boolean?,
    ): List<EmployeeResponse> {
        employeeListReads++
        return employees.filter {
            (departmentId == null || it.departmentId.toString() == departmentId) &&
                (active == null || it.active == active)
        }
    }

    override suspend fun employee(id: String): RegistryVersion<EmployeeResponse> {
        employeeOneReads += id
        return RegistryVersion(employees.first { it.id.toString() == id }, "\"e${employeeOneReads.size}\"")
    }

    override suspend fun createEmployee(input: EmployeeInput): RegistryVersion<EmployeeResponse> {
        employeeCreates += input
        gate?.await()
        failWith?.let { throw it }
        val created =
            employeeResponse(
                EMPLOYEE_NEW,
                input.departmentId,
                input.name,
                input.position,
                userId = input.userId,
                email = input.email,
                phone = input.phone,
            )
        employees += created
        return RegistryVersion(created, "\"ec1\"")
    }

    override suspend fun updateEmployee(
        id: String,
        etag: String,
        input: EmployeeInput,
    ): RegistryVersion<EmployeeResponse> {
        employeeUpdates += Triple(id, etag, input)
        gate?.await()
        failWith?.let { throw it }
        val old = employees.first { it.id.toString() == id }
        val saved =
            employeeResponse(
                id,
                input.departmentId,
                input.name,
                input.position,
                old.active,
                input.userId,
                input.email,
                input.phone,
            )
        employees.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"eu${employeeUpdates.size}\"")
    }

    override suspend fun deactivateEmployee(id: String): EmployeeResponse = toggleEmployee(id, false)

    override suspend fun reactivateEmployee(id: String): EmployeeResponse = toggleEmployee(id, true)

    private suspend fun toggleEmployee(
        id: String,
        active: Boolean,
    ): EmployeeResponse {
        employeeToggles += id to active
        gate?.await()
        failWith?.let { throw it }
        val saved = employees.first { it.id.toString() == id }.copy(active = active)
        employees.replaceAll { if (it.id.toString() == id) saved else it }
        return saved
    }

    override suspend fun schedulePatterns(employeeId: String?): List<SchedulePatternResponse> {
        patternListReads++
        return patterns.filter { employeeId == null || it.employeeId.toString() == employeeId }
    }

    override suspend fun schedulePattern(id: String): RegistryVersion<SchedulePatternResponse> {
        patternOneReads += id
        return RegistryVersion(patterns.first { it.id.toString() == id }, "\"p${patternOneReads.size}\"")
    }

    override suspend fun createSchedulePattern(input: SchedulePatternInput): RegistryVersion<SchedulePatternResponse> {
        patternCreates += input
        gate?.await()
        failWith?.let { throw it }
        val created =
            patternResponse(
                PATTERN_NEW,
                input.employeeId,
                SchedulePatternResponse.Kind.fromSerial(input.kind.name),
                input.shiftId,
                input.startsOn.toString(),
                input.endsOn?.toString(),
                input.weekdays.sorted().map { SchedulePatternResponse.WeekdaysItem.fromSerial(it.name) },
            )
        patterns += created
        return RegistryVersion(created, "\"pc1\"")
    }

    override suspend fun updateSchedulePattern(
        id: String,
        etag: String,
        input: SchedulePatternUpdateInput,
    ): RegistryVersion<SchedulePatternResponse> {
        patternUpdates += Triple(id, etag, input)
        gate?.await()
        failWith?.let { throw it }
        val old = patterns.first { it.id.toString() == id }
        val saved =
            patternResponse(
                id,
                old.employeeId.toString(),
                SchedulePatternResponse.Kind.fromSerial(input.kind.name),
                input.shiftId,
                input.startsOn.toString(),
                input.endsOn?.toString(),
                input.weekdays.sorted().map { SchedulePatternResponse.WeekdaysItem.fromSerial(it.name) },
                old.active,
            )
        patterns.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"pu${patternUpdates.size}\"")
    }

    override suspend fun deactivateSchedulePattern(id: String): SchedulePatternResponse {
        patternDeactivations += id
        gate?.await()
        failWith?.let { throw it }
        val saved = patterns.first { it.id.toString() == id }.copy(active = false)
        patterns.replaceAll { if (it.id.toString() == id) saved else it }
        return saved
    }

    val generations = mutableListOf<GenerateInput>()
    val recordings = mutableListOf<RecordEntriesInput>()
    var generationResult = GenerationResult(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), 5, 2, 3, 1)
    var businessDayReads = 0

    /** O dia operacional do hotel; `null` faz a leitura falhar. */
    var day: BusinessDay? = BusinessDay(BusinessDate(LocalDate.of(2026, 11, 29)), null)

    /** O que a geração faz no servidor de mentira; o padrão só devolve [generationResult]. */
    var onGenerate: (GenerateInput) -> GenerationResult = { generationResult }

    /** O que o lançamento faz no servidor de mentira; o padrão não devolve entradas. */
    var onRecord: (RecordEntriesInput) -> List<ScheduleEntry> = { emptyList() }

    override suspend fun generateSchedule(input: GenerateInput): GenerationResult {
        generations += input
        gate?.await()
        failWith?.let { throw it }
        return onGenerate(input)
    }

    override suspend fun recordEntries(input: RecordEntriesInput): List<ScheduleEntry> {
        recordings += input
        gate?.await()
        failWith?.let { throw it }
        return onRecord(input)
    }

    override suspend fun businessDay(): BusinessDay {
        businessDayReads++
        return checkNotNull(day) { "sem o dia operacional" }
    }
}
