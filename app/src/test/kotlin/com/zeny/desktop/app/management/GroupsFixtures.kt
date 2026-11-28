package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.OverbookingLimitInput
import com.zeny.desktop.sdk.model.InventoryDayResponse
import com.zeny.desktop.sdk.model.InventoryRecountResponse
import com.zeny.desktop.sdk.model.InventoryResponse
import com.zeny.desktop.sdk.model.OverbookingLimitResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import kotlinx.coroutines.CompletableDeferred
import java.time.LocalDate
import kotlin.uuid.Uuid

@Suppress("LongParameterList") // um parâmetro por contador do dia
internal fun inventoryDay(
    date: String,
    typeId: String = TYPE_1,
    total: Int = 10,
    sold: Int = 0,
    blocked: Int = 0,
    outOfOrder: Int = 0,
    limit: Int = 0,
) = InventoryDayResponse(
    available = total - sold - blocked - outOfOrder + limit,
    blocked = blocked,
    date = date,
    outOfOrder = outOfOrder,
    overbookingLimit = limit,
    roomTypeId = Uuid.parse(typeId),
    sold = sold,
    total = total,
)

/** A fonte da seção "Grupos" em memória: o que pediram fica nas listas; [failWith] faz a próxima chamada falhar. */
internal class FakeGroupsSource : GroupsSource {
    var types: List<RoomTypeResponse> =
        listOf(roomTypeResponse(TYPE_1, "STD", "Standard"), roomTypeResponse(TYPE_2, "LUX", "Luxo"))
    var days: List<InventoryDayResponse> = emptyList()
    val inventoryReads = mutableListOf<Triple<String, LocalDate, LocalDate>>()
    val limits = mutableListOf<OverbookingLimitInput>()
    val recounts = mutableListOf<Pair<LocalDate?, LocalDate?>>()
    var failWith: Exception? = null
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun roomTypes(): List<RoomTypeResponse> = types

    override suspend fun inventory(
        roomTypeId: String,
        from: LocalDate,
        to: LocalDate,
    ): InventoryResponse {
        inventoryReads += Triple(roomTypeId, from, to)
        failIfAsked()
        return InventoryResponse(days.filter { it.roomTypeId.toString() == roomTypeId })
    }

    override suspend fun setOverbookingLimit(input: OverbookingLimitInput): OverbookingLimitResponse {
        limits += input
        gate?.await()
        failIfAsked()
        days =
            days.map {
                if (it.roomTypeId.toString() in input.roomTypeIds) {
                    it.copy(
                        overbookingLimit = input.limit,
                        available = it.available - it.overbookingLimit + input.limit,
                    )
                } else {
                    it
                }
            }
        return OverbookingLimitResponse(changedRows = 3, matchedDates = 2)
    }

    override suspend fun recount(
        from: LocalDate?,
        to: LocalDate?,
    ): InventoryRecountResponse {
        recounts += from to to
        gate?.await()
        failIfAsked()
        return InventoryRecountResponse(changedRows = 4, from = "2026-12-01", roomTypes = 2, to = "2026-12-31")
    }

    private fun failIfAsked() {
        failWith?.let {
            failWith = null
            throw it
        }
    }
}
