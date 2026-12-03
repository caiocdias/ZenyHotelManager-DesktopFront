package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PurgeSimulation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Bordas do estado da simulação do expurgo: fuso do hotel, leituras repetidas, fechamento e erros do cliente. */
@OptIn(ExperimentalCoroutinesApi::class)
class PurgeSimulationStateEdgeTest {
    /** Conta as leituras do fuso e pode falhar nelas. */
    private class ZoneCountingSource(
        val simulation: PurgeSimulation = purgeSimulation(),
        var zone: ZoneId? = ZoneId.of("America/Sao_Paulo"),
        var zoneFailure: Exception? = null,
    ) : PurgeSimulationSource {
        var reads = 0
        var zoneReads = 0

        override suspend fun simulation(): PurgeSimulation {
            reads++
            return simulation
        }

        override suspend fun hotelZone(): ZoneId? {
            zoneReads++
            zoneFailure?.let { throw it }
            return zone
        }
    }

    private fun TestScope.state(source: PurgeSimulationSource) =
        PurgeSimulationState(source, backgroundScope).also { runCurrent() }

    @Test
    fun asOfWithFractionAndOffsetIsFormattedInTheHotelZone() =
        runTest {
            val asOf = "2026-12-02T10:15:30.123456-03:00"
            val manaus = FakePurgeSimulationSource(purgeSimulation(asOf = asOf), zone = ZoneId.of("America/Manaus"))
            assertEquals("02/12/2026 09:15", assertNotNull(state(manaus).view).cutoff)
            val utc = FakePurgeSimulationSource(purgeSimulation(asOf = asOf), zone = ZoneId.of("UTC"))
            assertEquals("02/12/2026 13:15", assertNotNull(state(utc).view).cutoff)
        }

    @Test
    fun hotelZoneIsReadOnceAcrossSimulateAgain() =
        runTest {
            val source = ZoneCountingSource()
            val state = state(source)
            state.simulate()
            runCurrent()
            state.simulate()
            runCurrent()
            assertEquals(3, source.reads)
            assertEquals(1, source.zoneReads)
        }

    @Test
    fun hotelZoneFailureFallsBackToTheSystemZoneWithoutAnError() =
        runTest {
            val asOf = "2026-12-02T10:15:30.123456-03:00"
            val source =
                ZoneCountingSource(purgeSimulation(asOf = asOf), zoneFailure = IOException("sem fuso"))
            val state = state(source)
            val expected =
                DateTimeFormatter
                    .ofPattern("dd/MM/yyyy HH:mm")
                    .format(Instant.parse("2026-12-02T13:15:30.123456Z").atZone(ZoneId.systemDefault()))
            assertNull(state.error)
            assertEquals(expected, assertNotNull(state.view).cutoff)
            source.zoneFailure = null
            source.zone = ZoneId.of("UTC")
            state.simulate()
            runCurrent()
            assertEquals(2, source.zoneReads)
            assertEquals("02/12/2026 13:15", assertNotNull(state.view).cutoff)
        }

    @Test
    fun manyClicksWhileReadingAddOneReadAndAClickAfterwardReadsAgain() =
        runTest {
            val source = FakePurgeSimulationSource()
            val state = state(source)
            val gate = CompletableDeferred<Unit>()
            source.gate = gate
            repeat(5) { state.simulate() }
            runCurrent()
            assertEquals(2, source.reads)
            gate.complete(Unit)
            runCurrent()
            state.simulate()
            runCurrent()
            assertEquals(3, source.reads)
            assertFalse(state.loading)
        }

    @Test
    fun noRereadHappensByItselfOverTime() =
        runTest {
            val source = FakePurgeSimulationSource()
            state(source)
            advanceTimeBy(ONE_DAY_MS)
            runCurrent()
            assertEquals(1, source.reads)
        }

    @Test
    fun simulateAgainClearsThePreviousErrorWhileReading() =
        runTest {
            val source = FakePurgeSimulationSource(failure = IOException("sem rede"))
            val state = state(source)
            assertNotNull(state.error)
            source.failure = null
            source.gate = CompletableDeferred()
            state.simulate()
            runCurrent()
            assertTrue(state.loading)
            assertNull(state.error)
        }

    @Test
    fun closeCancelsTheReadInCourseAndIgnoresLaterSimulate() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val source = FakePurgeSimulationSource().apply { this.gate = gate }
            val state = state(source)
            assertEquals(1, source.reads)
            state.close()
            gate.complete(Unit)
            runCurrent()
            assertNull(state.view)
            state.simulate()
            runCurrent()
            assertEquals(1, source.reads)
        }

    @Test
    fun forbiddenWithoutProblemBodyOffersNoRetryLikeAnyClientError() =
        runTest {
            // 403 sem corpo de problema (por exemplo, de um proxy) chega do core como ApiError.Unexpected(403).
            val state = state(FakePurgeSimulationSource(failure = ApiError.Unexpected(403)))
            assertNotNull(state.error)
            assertFalse(state.retryable, "um 4xx não oferece \"Tentar de novo\" (KDoc do PurgeSimulationState)")
        }

    @Test
    fun forbiddenWithTheServerCodeShowsCatalogTextWithoutTheRawCode() =
        runTest {
            val state =
                state(FakePurgeSimulationSource(failure = ApiError.Problem(403, "FORBIDDEN", null, emptyList())))
            val message = assertNotNull(state.error)
            assertFalse("FORBIDDEN" in message, message)
            assertFalse("{" in message, message)
        }

    private companion object {
        const val ONE_DAY_MS = 86_400_000L
    }
}
