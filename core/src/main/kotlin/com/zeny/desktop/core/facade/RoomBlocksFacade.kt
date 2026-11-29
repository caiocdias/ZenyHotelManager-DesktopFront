package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.ReservationsApi
import com.zeny.desktop.sdk.model.BlockAllocationRequest
import com.zeny.desktop.sdk.model.BlockPickUpRequest
import com.zeny.desktop.sdk.model.BlockReservationDto
import com.zeny.desktop.sdk.model.BookingResponse
import com.zeny.desktop.sdk.model.ListRoomBlocksParamStatus
import com.zeny.desktop.sdk.model.RoomBlockChangeRequest
import com.zeny.desktop.sdk.model.RoomBlockRequest
import com.zeny.desktop.sdk.model.RoomBlockResponse
import com.zeny.desktop.sdk.model.RoomingListRequest
import com.zeny.desktop.sdk.model.StayGuestRequest
import de.quati.kotlin.util.Option
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.uuid.Uuid

private val ROOMING_LIST_SIZE = 1..30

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

/** Uma reserva do pick-up ou da rooming list; [guestId] `null` manda `guests` vazio (o titular fica como principal). */
data class BlockReservationInput(
    val roomTypeId: String,
    val arrival: LocalDate,
    val departure: LocalDate,
    val adults: Int,
    val childAges: List<Int>,
    val specialRequests: String?,
    val guestId: String?,
) {
    // Dado pessoal (idades das crianças, pedidos e hóspede): nunca em log nem em mensagem.
    override fun toString(): String = "BlockReservationInput(roomTypeId=$roomTypeId, $arrival..$departure)"
}

/** O pick-up de uma reserva: [holderGuestId] `null` deixa o titular do bloqueio (obrigatório no de empresa). */
data class BlockPickUpInput(
    val holderGuestId: String?,
    val origin: String,
    val reservation: BlockReservationInput,
) {
    override fun toString(): String = "BlockPickUpInput(origin=$origin)"
}

/** A rooming list: de 1 a 30 reservas criadas numa só reserva agrupadora, tudo ou nada. */
data class RoomingListInput(
    val holderGuestId: String?,
    val origin: String,
    val reservations: List<BlockReservationInput>,
) {
    override fun toString(): String = "RoomingListInput(origin=$origin, reservations=${reservations.size})"
}

/**
 * Os bloqueios de grupo: a lista por cursor (do mais novo ao mais antigo), a leitura com o `ETag` (sem ele,
 * `IncompatibleResponse`), a criação, o pick-up e a rooming list com `Idempotency-Key` da [Intent] e a alteração com
 * `If-Match`. Todo campo do request vai explícito (ADR 0014 e 0016). Um `id` que não é UUID lança
 * `IllegalArgumentException` antes da rede.
 */
@Suppress("TooManyFunctions") // uma função por operação do bloqueio, mais os auxiliares de conversão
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

    /** Converte uma reserva do bloqueio; repetir com a mesma [intent] repete a `Idempotency-Key`. */
    suspend fun pickUp(
        id: String,
        input: BlockPickUpInput,
        intent: Intent,
    ): BookingResponse {
        val blockId = uuidOf(id)
        val request =
            BlockPickUpRequest(
                holderGuestId = Option.Some(input.holderGuestId?.let(::uuidOf)),
                origin = BlockPickUpRequest.Origin.fromSerialOrNull(input.origin) ?: throw originInvalid(),
                reservation = reservationOf(input.reservation),
            )
        return executor
            .execute(intent) {
                reservations.pickUpRoomBlock(blockId, it.requireIdempotencyKey(), request, it.headers)
            }.value
    }

    /** Cria de 1 a 30 reservas do bloqueio de uma vez, tudo ou nada. */
    suspend fun roomingList(
        id: String,
        input: RoomingListInput,
        intent: Intent,
    ): BookingResponse {
        val blockId = uuidOf(id)
        require(input.reservations.size in ROOMING_LIST_SIZE) { "a lista deve ter de 1 a 30 reservas" }
        val request =
            RoomingListRequest(
                holderGuestId = Option.Some(input.holderGuestId?.let(::uuidOf)),
                origin = RoomingListRequest.Origin.fromSerialOrNull(input.origin) ?: throw originInvalid(),
                reservations = input.reservations.map(::reservationOf),
            )
        return executor
            .execute(intent) {
                reservations.createRoomBlockRoomingList(blockId, it.requireIdempotencyKey(), request, it.headers)
            }.value
    }

    private fun originInvalid() = IllegalArgumentException("origem inválida")

    private fun reservationOf(input: BlockReservationInput) =
        BlockReservationDto(
            adults = input.adults,
            arrival = input.arrival.toString(),
            childAges = Option.Some(input.childAges),
            departure = input.departure.toString(),
            guests =
                Option.Some(
                    listOfNotNull(
                        input.guestId?.let { StayGuestRequest(guestId = uuidOf(it), primary = Option.Some(true)) },
                    ),
                ),
            roomTypeId = uuidOf(input.roomTypeId),
            segment = Option.Some(BlockReservationDto.Segment.EVENT),
            specialRequests = Option.Some(input.specialRequests),
        )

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
