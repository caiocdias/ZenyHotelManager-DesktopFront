package com.zeny.desktop.core.facade

import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.sdk.client.ReservationsApi
import com.zeny.desktop.sdk.model.InventoryRecountRequest
import com.zeny.desktop.sdk.model.InventoryRecountResponse
import com.zeny.desktop.sdk.model.InventoryResponse
import com.zeny.desktop.sdk.model.OverbookingLimitRequest
import com.zeny.desktop.sdk.model.OverbookingLimitResponse
import de.quati.kotlin.util.Option
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.uuid.Uuid

/**
 * O limite de overbooking que a tela grava: o mesmo [limit] (0 a 50) nos [roomTypeIds] × as datas de [from] a [to] nos
 * [weekdays]. Vazio em [weekdays] é "todos os dias", escolha da tela.
 */
data class OverbookingLimitInput(
    val roomTypeIds: List<String>,
    val from: LocalDate,
    val to: LocalDate,
    val limit: Int,
    val weekdays: Set<DayOfWeek>,
)

/**
 * O inventário por tipo de UH: a consulta de um período, o limite de overbooking e a recontagem. Todo campo do
 * pedido vai explícito (ADR 0014); [recount] sem datas deixa o período para o servidor. Um `id` que não é UUID lança
 * `IllegalArgumentException` antes de ir à rede; nenhum `POST` leva `Idempotency-Key` (repetir é inofensivo).
 */
class RoomInventoryFacade internal constructor(
    private val reservations: ReservationsApi,
    private val executor: ApiExecutor,
) {
    /** O inventário do tipo [roomTypeId] de [from] a [to], com as datas em ordem do servidor. */
    suspend fun inventory(
        roomTypeId: String,
        from: LocalDate,
        to: LocalDate,
    ): InventoryResponse {
        val typeId = uuidOf(roomTypeId)
        val (start, end) = from.toString() to to.toString()
        return executor.execute { reservations.listRoomTypeInventory(typeId, start, end, it.headers) }.value
    }

    suspend fun setOverbookingLimit(input: OverbookingLimitInput): OverbookingLimitResponse {
        val request =
            OverbookingLimitRequest(
                from = input.from.toString(),
                limit = input.limit,
                roomTypeIds = input.roomTypeIds.map(::uuidOf),
                to = input.to.toString(),
                weekdays =
                    Option.Some(
                        DayOfWeek.entries
                            .filter { it in input.weekdays }
                            .map { OverbookingLimitRequest.WeekdaysItem.valueOf(it.name) },
                    ),
            )
        return executor.execute { reservations.setRoomTypeOverbookingLimit(request, it.headers) }.value
    }

    /** Refaz os contadores de [from] a [to]; o que vem `null` o servidor decide. */
    suspend fun recount(
        from: LocalDate?,
        to: LocalDate?,
    ): InventoryRecountResponse {
        val request =
            InventoryRecountRequest(
                from = from?.let { Option.Some(it.toString()) } ?: Option.Undefined,
                to = to?.let { Option.Some(it.toString()) } ?: Option.Undefined,
            )
        return executor.execute { reservations.recountRoomTypeInventory(request, it.headers) }.value
    }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")
}
