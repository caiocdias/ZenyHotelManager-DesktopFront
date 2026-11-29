package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.StaffApi
import com.zeny.desktop.sdk.model.CreateShiftRequest
import com.zeny.desktop.sdk.model.DepartmentRequest
import com.zeny.desktop.sdk.model.DepartmentResponse
import com.zeny.desktop.sdk.model.ShiftResponse
import com.zeny.desktop.sdk.model.UpdateShiftRequest
import de.quati.kotlin.util.Option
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

/**
 * A configuração de pessoal: setores e turnos. A lista traz todas as páginas; leitura, criação e alteração devolvem o
 * valor com o `ETag` (sem ele, `IncompatibleResponse`) e a alteração manda o `If-Match`. Os horários vão em `HH:mm`.
 * Um `id` que não é UUID lança `IllegalArgumentException` antes de ir à rede; nenhum `POST` leva `Idempotency-Key`.
 */
@Suppress("TooManyFunctions") // duas operações de leitura e duas de escrita por cadastro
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
