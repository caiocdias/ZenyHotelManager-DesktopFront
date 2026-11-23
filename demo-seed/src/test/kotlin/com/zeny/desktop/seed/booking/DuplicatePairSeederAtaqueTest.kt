package com.zeny.desktop.seed.booking

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.config.SeededConfig
import com.zeny.desktop.seed.data.DemoCatalog
import com.zeny.desktop.seed.data.SeedItem
import com.zeny.desktop.seed.data.SeedReport
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Ataque ao par de duplicados do seed: as contagens na repetição, a marca cancelada e a recusa na reserva. */
class DuplicatePairSeederAtaqueTest {
    private val date = LocalDate.of(2026, 11, 12)
    private val data = DemoCatalog.build(date)
    private val pair = data.duplicatePair
    private val config =
        SeededConfig(
            roomTypeIds = mapOf("STD" to "rt-std", "LUX" to "rt-lux", "SUI" to "rt-sui"),
            roomIds = data.rooms.associate { it.number to "room-${it.number}" },
            ratePlanId = "plan-1",
            activeRoomsByType = mapOf("STD" to 12, "LUX" to 6, "SUI" to 1),
            outOfOrderRoomsByType = mapOf("STD" to 0, "LUX" to 0, "SUI" to 1),
        )
    private val fake = FakeBookingGateway(config, date)

    private fun SeedReport.total(item: SeedItem) = createdCount(item) + keptCount(item)

    @Test
    fun theReportCountsTheSamePairOnTheFirstRunOnARerunAndAfterTheDemoMerged() =
        runTest {
            val first = SeedReport()
            DuplicatePairSeeder(fake, first).seed(pair, config)
            val rerun = SeedReport()
            DuplicatePairSeeder(fake, rerun).seed(pair, config)
            // Depois da mesclagem pela demo, o absorvido some das buscas pelo passaporte.
            fake.passports.clear()
            val afterMerge = SeedReport()
            DuplicatePairSeeder(fake, afterMerge).seed(pair, config)

            assertEquals(2, first.createdCount(SeedItem.GUEST))
            assertEquals(1, first.createdCount(SeedItem.RESERVATION))
            for ((label, report) in listOf("repetição" to rerun, "depois da mesclagem" to afterMerge)) {
                assertEquals(first.total(SeedItem.GUEST), report.total(SeedItem.GUEST), label)
                assertEquals(first.total(SeedItem.RESERVATION), report.total(SeedItem.RESERVATION), label)
                assertEquals(0, report.createdCount(SeedItem.GUEST), label)
                assertEquals(0, report.createdCount(SeedItem.RESERVATION), label)
                assertTrue("par de duplicados: já existia" in report.lines(), "$label: ${report.lines()}")
            }
            assertEquals(1, fake.reservations.size)
            assertEquals(1, fake.passportCreateCalls, "o absorvido nunca é criado de novo")
        }

    @Test
    fun aCancelledMarkerReservationStillMeansThePairWasSeeded() =
        runTest {
            DuplicatePairSeeder(fake, SeedReport()).seed(pair, config)
            val externalId = pair.reservation.externalId
            fake.reservations[externalId] = fake.reservations.getValue(externalId).copy(status = "CANCELLED")
            fake.passports.clear()
            val guestsBefore = fake.guests.size

            DuplicatePairSeeder(fake, SeedReport()).seed(pair, config)

            assertEquals(1, fake.reservations.size, "a marca cancelada não ganha uma segunda reserva")
            assertEquals(1, fake.passportCreateCalls, "nem um segundo absorvido")
            assertEquals(guestsBefore, fake.guests.size)
        }

    @Test
    fun aRefusedReservationLeavesNoMarkAndTheNextRunCreatesOnlyTheReservation() =
        runTest {
            fake.createFailures += ApiError.Problem(409, "ROOM_TYPE_UNAVAILABLE", null, emptyList())
            val refused = SeedReport()
            assertFailsWith<ApiError.Problem> { DuplicatePairSeeder(fake, refused).seed(pair, config) }
            assertTrue(fake.reservations.isEmpty())
            assertTrue(refused.lines().none { it.startsWith("par de duplicados") }, "a linha do par só sai completa")

            val resumed = SeedReport()
            DuplicatePairSeeder(fake, resumed).seed(pair, config)

            assertEquals(0, resumed.createdCount(SeedItem.GUEST))
            assertEquals(2, resumed.keptCount(SeedItem.GUEST))
            assertEquals(1, resumed.createdCount(SeedItem.RESERVATION))
            assertEquals(1, fake.passportCreateCalls)
            assertEquals(fake.passports.values.single(), fake.holders[pair.reservation.externalId])
        }
}
