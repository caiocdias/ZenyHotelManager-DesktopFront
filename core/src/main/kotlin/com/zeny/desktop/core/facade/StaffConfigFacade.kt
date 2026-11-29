package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.StaffApi
import com.zeny.desktop.sdk.model.CreateSchedulePatternRequest
import com.zeny.desktop.sdk.model.CreateShiftRequest
import com.zeny.desktop.sdk.model.DepartmentRequest
import com.zeny.desktop.sdk.model.DepartmentResponse
import com.zeny.desktop.sdk.model.EmployeeRequest
import com.zeny.desktop.sdk.model.EmployeeResponse
import com.zeny.desktop.sdk.model.GenerateScheduleRequest
import com.zeny.desktop.sdk.model.RecordScheduleEntriesRequest
import com.zeny.desktop.sdk.model.SchedulePatternRequest
import com.zeny.desktop.sdk.model.SchedulePatternResponse
import com.zeny.desktop.sdk.model.ShiftResponse
import com.zeny.desktop.sdk.model.UpdateShiftRequest
import de.quati.kotlin.util.Option
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.uuid.Uuid

private const val CONFIG_PAGE_SIZE = 200
private val HOUR_MINUTE: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** O turno novo: o setor, o nome e o início e o fim (`HH:mm`, o fim pode ser antes do início). */
data class ShiftInput(
    val departmentId: String,
    val name: String,
    val start: LocalTime,
    val end: LocalTime,
)

/** O que a alteração de um turno manda: só o nome e os horários (o setor não muda). */
data class ShiftUpdateInput(
    val name: String,
    val start: LocalTime,
    val end: LocalTime,
)

/** O colaborador a gravar; `email`, `phone` e `userId` vazios vão como `null`. Dado pessoal fora do `toString`. */
data class EmployeeInput(
    val departmentId: String,
    val name: String,
    val position: String,
    val email: String?,
    val phone: String?,
    val userId: String?,
) {
    override fun toString(): String = "EmployeeInput(departmentId=$departmentId, userId=${userId != null})"
}

/** O tipo do padrão de escala. */
enum class PatternKind { TWELVE_THIRTY_SIX, SIX_ON_ONE_OFF, FIXED }

/** O padrão novo; `weekdays` só vale no [PatternKind.FIXED] e vai sempre explícito (vazio nos outros). */
data class SchedulePatternInput(
    val employeeId: String,
    val kind: PatternKind,
    val shiftId: String,
    val startsOn: LocalDate,
    val endsOn: LocalDate?,
    val weekdays: Set<DayOfWeek>,
)

/** O que a alteração de um padrão manda: o colaborador não muda. */
data class SchedulePatternUpdateInput(
    val kind: PatternKind,
    val shiftId: String,
    val startsOn: LocalDate,
    val endsOn: LocalDate?,
    val weekdays: Set<DayOfWeek>,
)

/** O período a gerar, de [from] a [to] inclusive; com [departmentId] ou [employeeId], só os deles (`null` = todos). */
data class GenerateInput(
    val from: LocalDate,
    val to: LocalDate,
    val departmentId: String?,
    val employeeId: String?,
)

/** O que a geração fez, da resposta do servidor: entradas criadas, refeitas, retiradas e lançadas à mão mantidas. */
data class GenerationResult(
    val from: LocalDate,
    val to: LocalDate,
    val created: Int,
    val updated: Int,
    val removed: Int,
    val keptManual: Int,
)

/**
 * A entrada avulsa de [employeeId] em cada data de [from] a [to] (`null` = só [from]). O turno só vale em
 * [ScheduleKind.SHIFT] e [ScheduleKind.SWAP]; nos outros tipos vai `null`. A nota é dado pessoal: fora do `toString`.
 */
data class RecordEntriesInput(
    val employeeId: String,
    val kind: ScheduleKind,
    val shiftId: String?,
    val from: LocalDate,
    val to: LocalDate?,
    val note: String?,
) {
    override fun toString(): String = "RecordEntriesInput(employeeId=$employeeId, kind=$kind, shiftId=$shiftId)"
}

/**
 * A configuração de pessoal: setores, turnos, colaboradores e padrões de escala. A lista traz todas as páginas;
 * leitura, criação e alteração devolvem o valor com o `ETag` (sem ele, `IncompatibleResponse`) e a alteração manda o
 * `If-Match`. Os horários vão em `HH:mm`.
 * Um `id` que não é UUID lança `IllegalArgumentException` antes de ir à rede; nenhum `POST` leva `Idempotency-Key`.
 */
@Suppress("TooManyFunctions") // as operações de leitura e de escrita de cada cadastro
class StaffConfigFacade internal constructor(
    private val staff: StaffApi,
    private val executor: ApiExecutor,
) {
    /** Todos os setores, todas as páginas, na ordem de criação do servidor. */
    suspend fun departments(): List<DepartmentResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { staff.listDepartments(cursor, limit, it.headers) }.value
            Page(page.items, nextOf(page.nextCursor))
        }

    suspend fun department(id: String): RegistryVersion<DepartmentResponse> {
        val departmentId = uuidOf(id)
        return versionOf(executor.execute { staff.getDepartment(departmentId, it.headers) })
    }

    suspend fun createDepartment(name: String): RegistryVersion<DepartmentResponse> =
        versionOf(executor.execute { staff.createDepartment(DepartmentRequest(name), it.headers) })

    suspend fun updateDepartment(
        id: String,
        etag: String,
        name: String,
    ): RegistryVersion<DepartmentResponse> {
        val departmentId = uuidOf(id)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(
            executor.execute { staff.updateDepartment(departmentId, etag, DepartmentRequest(name), it.headers) },
        )
    }

    /** Todos os turnos, todas as páginas; com [departmentId], só os do setor. */
    suspend fun shifts(departmentId: String? = null): List<ShiftResponse> {
        val department = departmentId?.let(::uuidOf)
        return readAll { cursor, limit ->
            val page = executor.execute { staff.listShifts(department, cursor, limit, it.headers) }.value
            Page(page.items, nextOf(page.nextCursor))
        }
    }

    suspend fun shift(id: String): RegistryVersion<ShiftResponse> {
        val shiftId = uuidOf(id)
        return versionOf(executor.execute { staff.getShift(shiftId, it.headers) })
    }

    suspend fun createShift(input: ShiftInput): RegistryVersion<ShiftResponse> {
        val request =
            CreateShiftRequest(
                departmentId = uuidOf(input.departmentId),
                end = input.end.format(HOUR_MINUTE),
                name = input.name,
                start = input.start.format(HOUR_MINUTE),
            )
        return versionOf(executor.execute { staff.createShift(request, it.headers) })
    }

    suspend fun updateShift(
        id: String,
        etag: String,
        input: ShiftUpdateInput,
    ): RegistryVersion<ShiftResponse> {
        val shiftId = uuidOf(id)
        require(etag.isNotBlank()) { "etag inválido" }
        val request =
            UpdateShiftRequest(
                end = input.end.format(HOUR_MINUTE),
                name = input.name,
                start = input.start.format(HOUR_MINUTE),
            )
        return versionOf(executor.execute { staff.updateShift(shiftId, etag, request, it.headers) })
    }

    /** Todos os colaboradores, todas as páginas; com [departmentId] e [active], só os que casam. */
    suspend fun employees(
        departmentId: String? = null,
        active: Boolean? = null,
    ): List<EmployeeResponse> {
        val department = departmentId?.let(::uuidOf)
        return readAll { cursor, limit ->
            val page = executor.execute { staff.listEmployees(department, active, cursor, limit, it.headers) }.value
            Page(page.items, nextOf(page.nextCursor))
        }
    }

    suspend fun employee(id: String): RegistryVersion<EmployeeResponse> {
        val employeeId = uuidOf(id)
        return versionOf(executor.execute { staff.getEmployee(employeeId, it.headers) })
    }

    suspend fun createEmployee(input: EmployeeInput): RegistryVersion<EmployeeResponse> {
        val request = employeeRequest(input)
        return versionOf(executor.execute { staff.createEmployee(request, it.headers) })
    }

    suspend fun updateEmployee(
        id: String,
        etag: String,
        input: EmployeeInput,
    ): RegistryVersion<EmployeeResponse> {
        val employeeId = uuidOf(id)
        require(etag.isNotBlank()) { "etag inválido" }
        val request = employeeRequest(input)
        return versionOf(executor.execute { staff.updateEmployee(employeeId, etag, request, it.headers) })
    }

    suspend fun deactivateEmployee(id: String): EmployeeResponse {
        val employeeId = uuidOf(id)
        return executor.execute { staff.deactivateEmployee(employeeId, it.headers) }.value
    }

    suspend fun reactivateEmployee(id: String): EmployeeResponse {
        val employeeId = uuidOf(id)
        return executor.execute { staff.reactivateEmployee(employeeId, it.headers) }.value
    }

    /** Todos os padrões, todas as páginas; com [employeeId], só os do colaborador. */
    suspend fun schedulePatterns(employeeId: String? = null): List<SchedulePatternResponse> {
        val employee = employeeId?.let(::uuidOf)
        return readAll { cursor, limit ->
            val page = executor.execute { staff.listSchedulePatterns(employee, cursor, limit, it.headers) }.value
            Page(page.items, nextOf(page.nextCursor))
        }
    }

    suspend fun schedulePattern(id: String): RegistryVersion<SchedulePatternResponse> {
        val patternId = uuidOf(id)
        return versionOf(executor.execute { staff.getSchedulePattern(patternId, it.headers) })
    }

    suspend fun createSchedulePattern(input: SchedulePatternInput): RegistryVersion<SchedulePatternResponse> {
        val request =
            CreateSchedulePatternRequest(
                employeeId = uuidOf(input.employeeId),
                endsOn = Option.Some(input.endsOn?.toString()),
                kind = CreateSchedulePatternRequest.Kind.fromSerial(input.kind.name),
                shiftId = uuidOf(input.shiftId),
                startsOn = input.startsOn.toString(),
                weekdays = Option.Some(input.weekdays.sorted().map(::createWeekday)),
            )
        return versionOf(executor.execute { staff.createSchedulePattern(request, it.headers) })
    }

    suspend fun updateSchedulePattern(
        id: String,
        etag: String,
        input: SchedulePatternUpdateInput,
    ): RegistryVersion<SchedulePatternResponse> {
        val patternId = uuidOf(id)
        require(etag.isNotBlank()) { "etag inválido" }
        val request =
            SchedulePatternRequest(
                endsOn = Option.Some(input.endsOn?.toString()),
                kind = SchedulePatternRequest.Kind.fromSerial(input.kind.name),
                shiftId = uuidOf(input.shiftId),
                startsOn = input.startsOn.toString(),
                weekdays = input.weekdays.sorted().map(::updateWeekday),
            )
        return versionOf(executor.execute { staff.updateSchedulePattern(patternId, etag, request, it.headers) })
    }

    suspend fun deactivateSchedulePattern(id: String): SchedulePatternResponse {
        val patternId = uuidOf(id)
        return executor.execute { staff.deactivateSchedulePattern(patternId, it.headers) }.value
    }

    /** Gera a escala do período a partir dos padrões; devolve as contagens da resposta. */
    suspend fun generateSchedule(input: GenerateInput): GenerationResult {
        val request =
            GenerateScheduleRequest(
                departmentId = Option.Some(input.departmentId?.let(::uuidOf)),
                employeeId = Option.Some(input.employeeId?.let(::uuidOf)),
                from = input.from.toString(),
                to = input.to.toString(),
            )
        val response = executor.execute { staff.generateSchedule(request, it.headers) }.value
        return GenerationResult(
            from = dateOf(response.from),
            to = dateOf(response.to),
            created = response.created,
            updated = response.updated,
            removed = response.removed,
            keptManual = response.keptManual,
        )
    }

    /** Lança a entrada avulsa em cada data do período; o turno só vai em turno e troca. */
    suspend fun recordEntries(input: RecordEntriesInput): List<ScheduleEntry> {
        val withShift = input.kind == ScheduleKind.SHIFT || input.kind == ScheduleKind.SWAP
        val request =
            RecordScheduleEntriesRequest(
                employeeId = uuidOf(input.employeeId),
                from = input.from.toString(),
                kind = RecordScheduleEntriesRequest.Kind.fromSerial(input.kind.name),
                note = Option.Some(input.note),
                shiftId = Option.Some(if (withShift) input.shiftId?.let(::uuidOf) else null),
                to = Option.Some(input.to?.toString()),
            )
        val response = executor.execute { staff.recordScheduleEntries(request, it.headers) }.value
        return response.items.map(::scheduleEntryOf)
    }

    private fun dateOf(text: String): LocalDate =
        try {
            LocalDate.parse(text)
        } catch (e: DateTimeException) {
            throw ApiError.IncompatibleResponse(ResponseFormatException(e))
        }

    private fun createWeekday(day: DayOfWeek) = CreateSchedulePatternRequest.WeekdaysItem.fromSerial(day.name)

    private fun updateWeekday(day: DayOfWeek) = SchedulePatternRequest.WeekdaysItem.fromSerial(day.name)

    private fun employeeRequest(input: EmployeeInput) =
        EmployeeRequest(
            departmentId = uuidOf(input.departmentId),
            email = Option.Some(input.email),
            name = input.name,
            phone = Option.Some(input.phone),
            position = input.position,
            userId = Option.Some(input.userId?.let(::uuidOf)),
        )

    private suspend fun <I> readAll(fetch: suspend (cursor: String?, limit: Int) -> Page<I>): List<I> {
        val pager = CursorPager(CONFIG_PAGE_SIZE, fetch)
        val all = mutableListOf<I>()
        while (pager.hasMore) all += pager.next()
        return all
    }

    private fun nextOf(cursor: Option<String?>): String? = (cursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")

    private fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T> {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return RegistryVersion(response.value, etag)
    }
}
