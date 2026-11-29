package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.BlockPickUpInput
import com.zeny.desktop.core.facade.BlockReservationInput
import com.zeny.desktop.core.facade.OverbookingLimitInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoomBlockChangeInput
import com.zeny.desktop.core.facade.RoomBlockInput
import com.zeny.desktop.core.facade.RoomingListInput
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.BlockAllocationResponse
import com.zeny.desktop.sdk.model.BookingResponse
import com.zeny.desktop.sdk.model.InventoryDayResponse
import com.zeny.desktop.sdk.model.InventoryRecountResponse
import com.zeny.desktop.sdk.model.InventoryResponse
import com.zeny.desktop.sdk.model.OverbookingLimitResponse
import com.zeny.desktop.sdk.model.RatePlanResponse
import com.zeny.desktop.sdk.model.RoomBlockResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import kotlinx.coroutines.CompletableDeferred
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.uuid.Uuid

internal const val BLOCK_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
internal const val BLOCK_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e02"
internal const val BLOCK_GUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e03"
internal const val BLOCK_COMPANY = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e04"
internal const val BLOCK_PLAN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e05"
internal const val BLOCK_FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e06"

@Suppress("LongParameterList") // um parâmetro por contador da noite
internal fun allocationResponse(
    date: String,
    typeId: String = TYPE_1,
    quantity: Int = 5,
    pickedUp: Int = 0,
    rate: String = "250.00",
    released: Int = 0,
) = BlockAllocationResponse(
    date = date,
    pickedUp = pickedUp,
    quantity = quantity,
    rate = rate,
    released = released,
    remaining = quantity - pickedUp - released,
    roomTypeId = Uuid.parse(typeId),
)

@Suppress("LongParameterList") // um parâmetro por campo do bloqueio que os testes variam
internal fun roomBlockResponse(
    id: String = BLOCK_1,
    name: String = "Casamento Silva",
    status: String = "ACTIVE",
    code: String = "GRP-0001",
    cutoff: String = "2026-12-20",
    guestId: String? = BLOCK_GUEST,
    companyId: String? = null,
    allocations: List<BlockAllocationResponse> = emptyList(),
    version: Long = 1,
) = RoomBlockResponse(
    allocations = allocations,
    code = code,
    createdAt = "2026-11-12T10:00:00Z",
    cutoffDate = cutoff,
    folioId = Uuid.parse(BLOCK_FOLIO),
    holderCompanyId =
        de.quati.kotlin.util.Option
            .Some(companyId?.let(Uuid::parse)),
    holderGuestId =
        de.quati.kotlin.util.Option
            .Some(guestId?.let(Uuid::parse)),
    id = Uuid.parse(id),
    name = name,
    ratePlanId = Uuid.parse(BLOCK_PLAN),
    status = status,
    totalPickedUp = allocations.sumOf { it.pickedUp },
    totalQuantity = allocations.sumOf { it.quantity },
    version = version,
)

/** A reserva agrupadora que o pick-up e a rooming list respondem; só o código importa às telas. */
internal fun pickUpBooking(code: String = "B-77") =
    BookingResponse(
        channel = "DIRECT",
        code = code,
        createdAt = "2026-11-12T10:00:00Z",
        holderGuestId = Uuid.parse(BLOCK_GUEST),
        id = Uuid.parse("0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e07"),
        origin = "FRONT_DESK",
        reservations = emptyList(),
        restrictionAlerts = emptyList(),
        version = 1,
    )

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
    val recounts = mutableListOf<Pair<LocalDate, LocalDate>>()
    var failWith: Exception? = null
    var blocks: List<RoomBlockResponse> = emptyList()
    var plans: List<RatePlanResponse> = emptyList()
    var operational: LocalDate = LocalDate.of(2026, 12, 1)
    val blockReads = mutableListOf<Triple<String?, String?, Int>>()
    val detailReads = mutableListOf<String>()
    val created = mutableListOf<Pair<RoomBlockInput, String>>()
    val changed = mutableListOf<Triple<String, RoomBlockChangeInput, String>>()
    val pickedUp = mutableListOf<Triple<String, BlockPickUpInput, String>>()
    val roomingLists = mutableListOf<Triple<String, RoomingListInput, String>>()
    var gate: CompletableDeferred<Unit>? = null

    var typesFailWith: Exception? = null

    override suspend fun roomTypes(): List<RoomTypeResponse> {
        typesFailWith?.let {
            typesFailWith = null
            throw it
        }
        return types
    }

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
        from: LocalDate,
        to: LocalDate,
    ): InventoryRecountResponse {
        recounts += from to to
        gate?.await()
        failIfAsked()
        return InventoryRecountResponse(changedRows = 4, from = "2026-12-01", roomTypes = 2, to = "2026-12-31")
    }

    override suspend fun blocks(
        status: String?,
        cursor: String?,
        limit: Int,
    ): Page<RoomBlockResponse> {
        blockReads += Triple(status, cursor, limit)
        failIfAsked()
        val all = blocks.filter { status == null || it.status == status }
        val start = cursor?.toInt() ?: 0
        val items = all.drop(start).take(limit)
        return Page(items, (start + items.size).toString().takeIf { start + items.size < all.size })
    }

    override suspend fun block(id: String): RegistryVersion<RoomBlockResponse> {
        detailReads += id
        failIfAsked()
        val found = blocks.first { it.id.toString() == id }
        return RegistryVersion(found, "\"${found.version}\"")
    }

    override suspend fun createBlock(
        input: RoomBlockInput,
        intent: Intent,
    ): RoomBlockResponse {
        created += input to intent.key
        gate?.await()
        failIfAsked()
        val nights =
            input.allocations.flatMap { line ->
                (0..ChronoUnit.DAYS.between(line.from, line.to)).map { line to line.from.plusDays(it) }
            }
        val made =
            roomBlockResponse(
                id = BLOCK_2,
                name = input.name,
                guestId = input.holderGuestId,
                companyId = input.holderCompanyId,
                allocations =
                    nights.map { (line, day) ->
                        allocationResponse(day.toString(), line.roomTypeId, line.quantity)
                    },
            )
        blocks = listOf(made) + blocks
        days =
            days.map { day ->
                val taken =
                    nights
                        .filter { (line, date) ->
                            line.roomTypeId == day.roomTypeId.toString() &&
                                date.toString() == day.date
                        }.sumOf { it.first.quantity }
                day.copy(blocked = day.blocked + taken, available = day.available - taken)
            }
        return made
    }

    override suspend fun changeBlock(
        id: String,
        input: RoomBlockChangeInput,
        etag: String,
    ): RegistryVersion<RoomBlockResponse> {
        changed += Triple(id, input, etag)
        gate?.await()
        failIfAsked()
        val old = blocks.first { it.id.toString() == id }
        val next = old.copy(name = input.name, version = old.version + 1)
        blocks = blocks.map { if (it.id == old.id) next else it }
        return RegistryVersion(next, "\"${next.version}\"")
    }

    override suspend fun pickUp(
        id: String,
        input: BlockPickUpInput,
        intent: Intent,
    ): BookingResponse {
        pickedUp += Triple(id, input, intent.key)
        gate?.await()
        failIfAsked()
        takeUnits(id, listOf(input.reservation))
        return pickUpBooking()
    }

    override suspend fun roomingList(
        id: String,
        input: RoomingListInput,
        intent: Intent,
    ): BookingResponse {
        roomingLists += Triple(id, input, intent.key)
        gate?.await()
        failIfAsked()
        takeUnits(id, input.reservations)
        return pickUpBooking()
    }

    /** Cada noite de cada reserva converte uma unidade do bloqueio, como o servidor. */
    private fun takeUnits(
        id: String,
        stays: List<BlockReservationInput>,
    ) {
        blocks =
            blocks.map { block ->
                if (block.id.toString() != id) return@map block
                val taken = stays.flatMap { stay -> nightsOf(stay).map { stay.roomTypeId to it } }
                val next =
                    block.allocations.map { night ->
                        val used =
                            taken.count { (type, date) ->
                                type == night.roomTypeId.toString() &&
                                    date == night.date
                            }
                        night.copy(pickedUp = night.pickedUp + used, remaining = night.remaining - used)
                    }
                block.copy(allocations = next, totalPickedUp = next.sumOf { it.pickedUp })
            }
    }

    private fun nightsOf(stay: BlockReservationInput): List<String> =
        (0 until ChronoUnit.DAYS.between(stay.arrival, stay.departure)).map { stay.arrival.plusDays(it).toString() }

    override suspend fun ratePlans(): List<RatePlanResponse> = plans

    override suspend fun operationalDate(): LocalDate = operational

    private fun failIfAsked() {
        failWith?.let {
            failWith = null
            throw it
        }
    }
}
