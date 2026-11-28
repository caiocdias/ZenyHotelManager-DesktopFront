package com.zeny.desktop.seed.housekeeping

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.booking.FakeBookingGateway
import com.zeny.desktop.seed.booking.ReservationRef
import com.zeny.desktop.seed.config.SeededConfig
import com.zeny.desktop.seed.data.DemoCatalog
import com.zeny.desktop.seed.data.SeedReport
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A porta das avulsas num teste: os tipos de limpeza e as avulsas gravadas (local, tipo e data), como o servidor. */
internal class FakeHousekeepingGateway : HousekeepingGateway {
    var types =
        listOf(
            CleaningTypeFound("type-stay", "STAYOVER", true),
            CleaningTypeFound("type-checkout", "CHECKOUT", true),
        )
    val stored = mutableListOf<AdHocTaskSpec>()
    var calls = 0

    override suspend fun cleaningTypes(): List<CleaningTypeFound> = types

    override suspend fun adHocRooms(
        date: LocalDate,
        cleaningTypeId: String,
    ): Set<String> = stored.filter { it.date == date && it.cleaningTypeId == cleaningTypeId }.map { it.roomId }.toSet()

    override suspend fun request(task: AdHocTaskSpec) {
        calls++
        val duplicate =
            stored.any { it.roomId == task.roomId && it.cleaningTypeId == task.cleaningTypeId && it.date == task.date }
        if (duplicate) {
            throw ApiError.Problem(409, "HOUSEKEEPING_TASK_ALREADY_EXISTS", "detalhe do servidor", emptyList())
        }
        stored += task
    }
}

class HousekeepingSeederTest {
    private val date = LocalDate.of(2026, 11, 27)
    private val data = DemoCatalog.build(date)
    private val config =
        SeededConfig(
            roomTypeIds = mapOf("STD" to "rt-std", "LUX" to "rt-lux", "SUI" to "rt-sui"),
            roomIds = data.rooms.associate { it.number to "room-${it.number}" },
            ratePlanId = "plan-1",
            activeRoomsByType = emptyMap(),
            outOfOrderRoomsByType = emptyMap(),
        )
    private val bookings = FakeBookingGateway(config, date)
    private val gateway = FakeHousekeepingGateway()

    /** As UHs com reserva do seed (chegada ou hospedagem) e a em OOO não são vagas. */
    private val notVacant =
        data.reservations.mapNotNull { it.roomNumber }.toSet() + data.rooms.filter { it.outOfOrder }.map { it.number }

    private fun allocatedArrival() {
        bookings.reservations["DEMO-SEED-A1"] = ReservationRef("res-a1", "CONFIRMED", "room-101")
    }

    private suspend fun seed(report: SeedReport = SeedReport()) =
        report.also { HousekeepingSeeder(gateway, bookings, it).seed(data, config, date) }

    @Test
    fun seedsThreeAdHocTasksOnTheBusinessDate() =
        runTest {
            allocatedArrival()
            val report = seed()

            assertEquals(3, gateway.stored.size)
            gateway.stored.forEach {
                assertEquals(date, it.date)
                assertEquals("type-checkout", it.cleaningTypeId, "o tipo de chave de saída")
            }
            val rooms = gateway.stored.map { it.roomId.removePrefix("room-") }
            assertEquals("101", rooms.last(), "a UH com chegada alocada do seed")
            rooms.take(2).forEach { assertTrue(it !in notVacant, "$it não é vaga") }
            assertEquals(2, rooms.take(2).toSet().size)
            assertEquals(listOf("Avulsa de demonstração"), gateway.stored.mapNotNull { it.notes })
            assertEquals(listOf("Tarefas de governança: 3 avulsas criadas, 0 já existiam"), report.lines())
        }

    @Test
    fun housekeepingSeedIsIdempotent() =
        runTest {
            allocatedArrival()
            seed()
            val again = seed()

            assertEquals(3, gateway.stored.size, "a segunda execução não cria nada")
            assertEquals(listOf("Tarefas de governança: 0 avulsas criadas, 3 já existiam"), again.lines())
        }

    @Test
    fun withoutTheCheckoutKeyTheFirstActiveTypeIsUsed() =
        runTest {
            allocatedArrival()
            gateway.types =
                listOf(
                    CleaningTypeFound("type-off", "CHECKOUT", false),
                    CleaningTypeFound("type-manual", null, true),
                    CleaningTypeFound("type-stay", "STAYOVER", true),
                )
            seed()

            assertEquals(setOf("type-manual"), gateway.stored.map { it.cleaningTypeId }.toSet())
        }

    @Test
    fun withoutAnActiveTypeOnlyWarns() =
        runTest {
            gateway.types = listOf(CleaningTypeFound("type-off", "CHECKOUT", false))
            val report = seed()

            assertEquals(0, gateway.calls)
            assertEquals(
                listOf("aviso: nenhum tipo de limpeza ativo; as tarefas avulsas da demonstração não foram criadas."),
                report.lines(),
            )
        }

    @Test
    fun withoutAnAllocatedArrivalFallsBackToAVacantRoomAndWarns() =
        runTest {
            // A chegada do seed já fez check-in (ou nem existe): a terceira avulsa vai para outra UH vaga.
            bookings.reservations["DEMO-SEED-A1"] = ReservationRef("res-a1", "IN_HOUSE", "room-101")
            val report = seed()

            val rooms = gateway.stored.map { it.roomId.removePrefix("room-") }
            assertEquals(3, rooms.toSet().size)
            rooms.forEach { assertTrue(it !in notVacant, "$it não é vaga") }
            assertEquals(
                listOf(
                    "Tarefas de governança: 3 avulsas criadas, 0 já existiam",
                    "aviso: sem chegada alocada do seed na data; a terceira avulsa foi para uma UH vaga.",
                ),
                report.lines(),
            )
        }

    @Test
    fun anArrivalMovedToAnotherRoomIsNotUsed() =
        runTest {
            bookings.reservations["DEMO-SEED-A1"] = ReservationRef("res-a1", "CONFIRMED", "room-108")
            bookings.reservations["DEMO-SEED-A2"] = ReservationRef("res-a2", "CONFIRMED", "room-102")
            seed()

            assertEquals("room-102", gateway.stored.last().roomId, "a próxima chegada alocada do seed")
        }

    @Test
    fun rerunAfterTheArrivalCheckInCreatesNothing() =
        runTest {
            allocatedArrival()
            seed()
            // A demo fez o check-in da chegada: a reserva não está mais CONFIRMED.
            bookings.reservations["DEMO-SEED-A1"] = ReservationRef("res-a1", "IN_HOUSE", "room-101")
            val again = seed()

            assertEquals(3, gateway.stored.size, "uma quarta avulsa noutra UH")
            assertEquals(listOf("Tarefas de governança: 0 avulsas criadas, 3 já existiam"), again.lines())
        }

    @Test
    fun rerunAfterTheFallbackKeepsTheFallbackRoom() =
        runTest {
            seed()
            val fallback = gateway.stored.last().roomId
            // A chegada passou a estar alocada: a avulsa da UH vaga já existe e fica.
            allocatedArrival()
            val again = seed()

            assertEquals(3, gateway.stored.size)
            assertEquals(fallback, gateway.stored.last().roomId)
            assertEquals(listOf("Tarefas de governança: 0 avulsas criadas, 3 já existiam"), again.lines())
        }

    @Test
    fun anotherTypeOnTheArrivalRoomDoesNotCount() =
        runTest {
            // Uma avulsa de outro tipo na UH da chegada não é a do seed: a terceira segue a regra da chegada.
            gateway.stored += AdHocTaskSpec("room-108", "type-stay", date, null)
            allocatedArrival()
            seed()

            assertEquals("room-101", gateway.stored.last().roomId)
        }
}
