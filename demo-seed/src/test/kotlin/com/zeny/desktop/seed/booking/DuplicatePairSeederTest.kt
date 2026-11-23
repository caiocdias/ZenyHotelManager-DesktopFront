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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DuplicatePairSeederTest {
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

    private fun seeder(report: SeedReport = SeedReport()) = DuplicatePairSeeder(fake, report)

    private fun survivorId() = fake.guests.getValue(pair.survivor.cpf)

    private fun absorbedId() = fake.passports.getValue(pair.absorbed.passport to pair.absorbed.country)

    private fun assertOnePointablePair() {
        assertEquals(1, fake.guests.count { it.key == pair.survivor.cpf })
        assertEquals(1, fake.passports.size)
        val survivor = survivorId()
        val absorbed = absorbedId()
        assertTrue(survivor != absorbed, "o sobrevivente e o absorvido são perfis distintos")
        assertFalse(absorbed in fake.guests.values, "o absorvido não tem CPF")
        assertEquals(pair.survivor.email, fake.emails[survivor])
        assertEquals(pair.absorbed.email, fake.emails[absorbed])
        assertEquals(absorbed, fake.holders[pair.reservation.externalId])
    }

    @Test
    fun firstRunCreatesThePairAndTheAbsorbedReservation() =
        runTest {
            val report = SeedReport()
            seeder(report).seed(pair, config)
            assertOnePointablePair()
            assertEquals(1, fake.reservations.size)
            assertEquals("rt-std", fake.reservationTypes[pair.reservation.externalId])
            assertEquals(2, report.createdCount(SeedItem.GUEST))
            assertEquals(1, report.createdCount(SeedItem.RESERVATION))
            assertTrue("par de duplicados: criado" in report.lines(), report.lines().toString())
        }

    @Test
    fun reseedAfterTheDemoMergedThePairCreatesNothing() =
        runTest {
            seeder().seed(pair, config)
            // A demo mescla: o absorvido some das buscas, o passaporte passa ao sobrevivente e a reserva também.
            fake.merge(survivor = survivorId(), absorbed = absorbedId())
            val guests = fake.guests.toMap()
            val passports = fake.passports.toMap()
            val creates = fake.createReservationCalls
            val again = SeedReport()
            seeder(again).seed(pair, config)
            assertEquals(guests, fake.guests)
            assertEquals(passports, fake.passports)
            assertEquals(creates, fake.createReservationCalls)
            assertEquals(1, fake.passportCreateCalls)
            SeedItem.entries.forEach { assertEquals(0, again.createdCount(it), it.name) }
            assertEquals(1, again.keptCount(SeedItem.RESERVATION))
            assertEquals(2, again.keptCount(SeedItem.GUEST), "os 2 perfis do par contam como já existiam")
            assertTrue("par de duplicados: já existia" in again.lines(), again.lines().toString())
        }

    @Test
    fun interruptedSeedResumesWithoutDuplicatingThePair() =
        runTest {
            fake.passportCreateFailures += ApiError.Problem(503, null, null, emptyList())
            assertFailsWith<ApiError.Problem> { seeder().seed(pair, config) }
            assertEquals(1, fake.guests.size, "o sobrevivente ficou criado")
            assertTrue(fake.passports.isEmpty())

            fake.createFailures += ApiError.Problem(422, "VALIDATION_FAILED", null, emptyList())
            assertFailsWith<ApiError.Problem> { seeder().seed(pair, config) }
            assertEquals(1, fake.passports.size, "o absorvido ficou criado")
            assertTrue(fake.reservations.isEmpty())

            val resumed = SeedReport()
            seeder(resumed).seed(pair, config)
            assertOnePointablePair()
            assertEquals(1, fake.reservations.size)
            assertEquals(2, resumed.keptCount(SeedItem.GUEST))
            assertEquals(0, resumed.createdCount(SeedItem.GUEST))
            assertEquals(1, resumed.createdCount(SeedItem.RESERVATION))
            assertTrue("par de duplicados: criado" in resumed.lines(), resumed.lines().toString())
        }

    @Test
    fun alreadySeededEnvironmentGainsAPointablePair() =
        runTest {
            BookingSeeder(fake, SeedReport()).seed(data, config)
            val before = fake.guests.toMap()
            seeder().seed(pair, config)
            assertOnePointablePair()
            assertFalse(survivorId() in before.values, "o sobrevivente é um perfil novo, não um G<n> da demo")
            assertTrue(before.values.none { fake.emails[it] == pair.survivor.email }, "nenhum G<n> tem o e-mail")
            val email = assertNotNull(fake.emails[survivorId()])
            assertEquals(email, fake.emails[absorbedId()], "o mesmo e-mail aponta o par")
            assertEquals(data.reservations.size + 1, fake.reservations.size)
        }

    @Test
    fun reportHasNoGuestDataOfThePair() =
        runTest {
            val report = SeedReport()
            seeder(report).seed(pair, config)
            val text = report.lines().joinToString("\n")
            listOf(
                pair.survivor.fullName,
                pair.survivor.cpf,
                pair.absorbed.fullName,
                pair.absorbed.passport,
                pair.absorbed.email,
            ).forEach { assertFalse(it in text, "vazou um dado do par") }
        }
}
