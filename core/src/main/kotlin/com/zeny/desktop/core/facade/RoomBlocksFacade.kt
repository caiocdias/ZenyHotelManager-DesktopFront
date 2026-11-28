package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.ReservationsApi
import com.zeny.desktop.sdk.model.BlockAllocationRequest
import com.zeny.desktop.sdk.model.ListRoomBlocksParamStatus
import com.zeny.desktop.sdk.model.RoomBlockChangeRequest
import com.zeny.desktop.sdk.model.RoomBlockRequest
import com.zeny.desktop.sdk.model.RoomBlockResponse
import de.quati.kotlin.util.Option
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.uuid.Uuid

/** As unidades de um tipo de UH num período de noites (de [from] a [to], inclusive), à tarifa do grupo [rate]. */
data class BlockAllocationInput(
    val roomTypeId: String,
    val from: LocalDate,
    val to: LocalDate,
    val quantity: Int,
    val rate: BigDecimal,
)

/** O bloqueio novo: o titular é [holderGuestId] **ou** [holderCompanyId] (o outro vai `null` explícito). */
data class RoomBlockInput(
    val name: String,
    val holderGuestId: String?,
    val holderCompanyId: String?,
    val ratePlanId: String,
    val cutoffDate: LocalDate,
    val allocations: List<BlockAllocationInput>,
)

/** O que se altera num bloqueio ativo: [allocations] só das noites a partir da data operacional. */
data class RoomBlockChangeInput(
    val name: String,
    val cutoffDate: LocalDate,
    val allocations: List<BlockAllocationInput>,
)

/**
 * Os bloqueios de grupo: a lista por cursor (do mais novo ao mais antigo), a leitura com o `ETag` (sem ele,
 * `IncompatibleResponse`), a criação com `Idempotency-Key` da [Intent] e a alteração com `If-Match`. Todo campo do
 * request vai explícito (ADR 0014 e 0016). Um `id` que não é UUID lança `IllegalArgumentException` antes da rede.
 */
class RoomBlocksFacade internal constructor(
    private val reservations: ReservationsApi,
    private val executor: ApiExecutor,
) {
    /** Uma página dos bloqueios; [status] `ACTIVE` ou `RELEASED` filtra, `null` traz todos. */
    suspend fun blocks(
        status: String?,
        cursor: String?,
        limit: Int,
    ): Page<RoomBlockResponse> {
        val filter =
            status?.let { wanted ->
                ListRoomBlocksParamStatus.entries.firstOrNull { it.value == wanted }
                    ?: throw IllegalArgumentException("situação inválida")
            }
        val page = executor.execute { reservations.listRoomBlocks(filter, cursor, limit, it.headers) }.value
        return Page(page.items, page.nextCursor.valueOrNull())
    }

    suspend fun block(id: String): RegistryVersion<RoomBlockResponse> {
        val blockId = uuidOf(id)
        return versionOf(executor.execute { reservations.getRoomBlock(blockId, it.headers) })
    }

    /** Cria o bloqueio; repetir com a mesma [intent] repete a `Idempotency-Key`. */
    suspend fun create(
        input: RoomBlockInput,
        intent: Intent,
    ): RoomBlockResponse {
        val request =
            RoomBlockRequest(
                allocations = input.allocations.map(::requestOf),
                cutoffDate = input.cutoffDate.toString(),
                holderCompanyId = Option.Some(input.holderCompanyId?.let(::uuidOf)),
                holderGuestId = Option.Some(input.holderGuestId?.let(::uuidOf)),
                name = input.name,
                ratePlanId = uuidOf(input.ratePlanId),
            )
        return executor
            .execute(intent) { reservations.createRoomBlock(it.requireIdempotencyKey(), request, it.headers) }
            .value
    }

    suspend fun change(
        id: String,
        input: RoomBlockChangeInput,
        etag: String,
    ): RegistryVersion<RoomBlockResponse> {
        val blockId = uuidOf(id)
        val request =
            RoomBlockChangeRequest(
                allocations = input.allocations.map(::requestOf),
                cutoffDate = input.cutoffDate.toString(),
                name = input.name,
            )
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { reservations.changeRoomBlock(blockId, etag, request, it.headers) })
    }

    private fun requestOf(input: BlockAllocationInput) =
        BlockAllocationRequest(
            from = input.from.toString(),
            quantity = input.quantity,
            rate = input.rate.toPlainString(),
            roomTypeId = uuidOf(input.roomTypeId),
            to = input.to.toString(),
        )

    private fun Option<String?>.valueOrNull(): String? = (this as? Option.Some)?.value?.takeIf { it.isNotBlank() }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")

    private fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T> {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return RegistryVersion(response.value, etag)
    }
}
