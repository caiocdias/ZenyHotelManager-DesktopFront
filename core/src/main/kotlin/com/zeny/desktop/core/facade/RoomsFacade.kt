package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.RoomsApi
import com.zeny.desktop.sdk.model.HousekeepingObservationRequest
import com.zeny.desktop.sdk.model.HousekeepingObservationResponse
import com.zeny.desktop.sdk.model.HousekeepingStatusRequest
import com.zeny.desktop.sdk.model.RoomDiscrepancyResponse
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.RoomStatusChangeResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import com.zeny.desktop.sdk.model.ServiceFlagRequest
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

/** Maior página que o contrato aceita: as listas vêm inteiras, com o mínimo de idas ao servidor. */
private const val PAGE_SIZE = 200

/** A página do histórico de uma UH que o painel lê por vez. */
private const val HISTORY_PAGE_SIZE = 50

/** O número de pessoas que o contrato aceita. */
private val GUEST_COUNT_RANGE = 1..40

/** A transição de governança que a camareira ou a governanta pede (SPEC §8.4). */
enum class HousekeepingTransition { MARK_DIRTY, MARK_CLEAN, MARK_INSPECTED, REJECT_INSPECTION }

/** A ocupação que a governança encontrou ao visitar a UH. */
enum class FoundOccupancy { VACANT, OCCUPIED }

/** A sinalização do hóspede na UH; `NONE` a tira. */
enum class RoomServiceFlag { NONE, DO_NOT_DISTURB, MAKE_UP_ROOM }

/** O status da UH com o `ETag` da resposta, que a mudança de governança devolve no `If-Match`. */
data class RoomStatusVersion(
    val status: RoomStatusResponse,
    val etag: String,
) {
    override fun toString(): String =
        "RoomStatusVersion(roomId=${status.roomId}, version=${status.version}, etag=$etag)"
}

/**
 * As UHs: o painel de status, os tipos e a consulta de uma UH. As listas são lidas por inteiro, página a página.
 * Um `id` que não é UUID lança `IllegalArgumentException` antes de ir à rede. Nenhuma escrita de governança leva
 * `Idempotency-Key`.
 */
@Suppress("TooManyFunctions") // uma função por operação de UH e governança, mais os auxiliares de leitura
class RoomsFacade internal constructor(
    private val rooms: RoomsApi,
    private val executor: ApiExecutor,
) {
    suspend fun statuses(): List<RoomStatusResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { rooms.listRoomStatuses(cursor = cursor, limit = limit, block = it.headers) }
            Page(page.value.items, page.value.nextCursor.valueOrNull())
        }

    suspend fun roomTypes(): List<RoomTypeResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { rooms.listRoomTypes(cursor = cursor, limit = limit, block = it.headers) }
            Page(page.value.items, page.value.nextCursor.valueOrNull())
        }

    suspend fun room(id: String): RoomResponse {
        val roomId = uuidOf(id)
        return executor.execute { rooms.getRoom(roomId, it.headers) }.value
    }

    suspend fun status(id: String): RoomStatusResponse {
        val roomId = uuidOf(id)
        return executor.execute { rooms.getRoomStatus(roomId, it.headers) }.value
    }

    /** O status com o `ETag`; sem `ETag`, o servidor quebrou o contrato: `IncompatibleResponse`. */
    suspend fun statusVersion(id: String): RoomStatusVersion {
        val roomId = uuidOf(id)
        return versionOf(executor.execute { rooms.getRoomStatus(roomId, it.headers) })
    }

    /**
     * Muda a governança com o `ETag` de [current] no `If-Match`. `requiresInspection` vai sempre explícito: o valor
     * dado em `MARK_CLEAN` e `false` nas outras transições (o servidor só o lê em `MARK_CLEAN`). `ETag` em branco
     * lança `LocalValidationException` antes da rede.
     */
    suspend fun changeHousekeeping(
        current: RoomStatusVersion,
        transition: HousekeepingTransition,
        requiresInspection: Boolean,
    ): RoomStatusVersion {
        if (current.etag.isBlank()) throw LocalValidationException("versão da UH sem ETag")
        val roomId = current.status.roomId
        val request =
            HousekeepingStatusRequest(
                requiresInspection = Option.Some(requiresInspection && transition == HousekeepingTransition.MARK_CLEAN),
                transition = HousekeepingStatusRequest.Transition.fromSerial(transition.name),
            )
        return versionOf(
            executor.execute { rooms.changeRoomHousekeepingStatus(roomId, current.etag, request, it.headers) },
        )
    }

    /**
     * Registra a ocupação encontrada. [guestCount] nulo vai `Undefined`; de 1 a 40, só com `OCCUPIED`, vai `Some(n)`;
     * fora disso, `LocalValidationException` antes da rede, sem o valor na mensagem. Cada envio grava uma
     * observação nova.
     */
    suspend fun recordObservation(
        id: String,
        occupancy: FoundOccupancy,
        guestCount: Int?,
    ): HousekeepingObservationResponse {
        val roomId = uuidOf(id)
        if (guestCount != null) {
            if (occupancy == FoundOccupancy.VACANT) throw LocalValidationException("UH vaga não leva número de pessoas")
            if (guestCount !in GUEST_COUNT_RANGE) throw LocalValidationException("número de pessoas fora de 1 a 40")
        }
        val request =
            HousekeepingObservationRequest(
                guestCount = guestCount?.let { Option.Some(it) } ?: Option.Undefined,
                occupancy = HousekeepingObservationRequest.Occupancy.fromSerial(occupancy.name),
            )
        return executor.execute { rooms.recordRoomHousekeepingObservation(roomId, request, it.headers) }.value
    }

    suspend fun setServiceFlag(
        id: String,
        flag: RoomServiceFlag,
    ): RoomStatusVersion {
        val roomId = uuidOf(id)
        val request = ServiceFlagRequest(ServiceFlagRequest.Flag.fromSerial(flag.name))
        return versionOf(executor.execute { rooms.setRoomServiceFlag(roomId, request, it.headers) })
    }

    /** Uma página do histórico, do mais recente ao mais antigo; `nextCursor` em branco é o fim. */
    suspend fun historyPage(
        id: String,
        cursor: String?,
        limit: Int = HISTORY_PAGE_SIZE,
    ): Page<RoomStatusChangeResponse> {
        val roomId = uuidOf(id)
        val page = executor.execute { rooms.listRoomStatusHistory(roomId, cursor, limit, it.headers) }.value
        return Page(page.items, page.nextCursor.valueOrNull())
    }

    /** Todas as divergências, página a página, na ordem do servidor. */
    suspend fun discrepancies(): List<RoomDiscrepancyResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { rooms.listRoomDiscrepancies(cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    private fun versionOf(response: ApiResponse<RoomStatusResponse>): RoomStatusVersion {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return RoomStatusVersion(response.value, etag)
    }

    private suspend fun <I> readAll(fetch: suspend (cursor: String?, limit: Int) -> Page<I>): List<I> {
        val pager = CursorPager(PAGE_SIZE, fetch)
        val all = mutableListOf<I>()
        while (pager.hasMore) all += pager.next()
        return all
    }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id de UH inválido")

    private fun Option<String?>.valueOrNull(): String? = (this as? Option.Some)?.value?.takeIf { it.isNotBlank() }
}
