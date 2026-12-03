package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PurgeSimulationStateTest {
    private fun TestScope.state(source: FakePurgeSimulationSource) =
        PurgeSimulationState(source, backgroundScope).also { runCurrent() }

    @Test
    fun opensWithOneReadAndShowsTheViewInTheHotelZone() =
        runTest {
            val source = FakePurgeSimulationSource()
            val state = state(source)
            assertEquals(1, source.reads)
            val view = assertNotNull(state.view)
            assertEquals("Simulação — o job só conta, sem apagar", view.mode)
            assertEquals("30 dias depois do último check-out ou da gravação do dado", view.retention)
            assertEquals("45 dias a mais para uma submissão da FNRH com falha", view.cap)
            assertEquals("02/12/2026 10:15", view.cutoff)
            assertEquals(listOf(11, 22, 33, 44, 55, 66), view.counts.map { it.value })
            assertEquals(
                listOf(
                    "No prazo",
                    "A expurgar",
                    "A expurgar depois do teto",
                    "Retidos por estadia",
                    "Retidos pela FNRH pendente",
                    "Retidos pela FNRH com falha",
                ),
                view.counts.map { it.label },
            )
            assertFalse(state.loading)
        }

    @Test
    fun unknownModeIsOtherAndZerosStayZeros() =
        runTest {
            val source = FakePurgeSimulationSource(purgeSimulation("ARCHIVE", counts = List(6) { 0 }))
            val view = assertNotNull(state(source).view)
            assertEquals("Outro (ARCHIVE)", view.mode)
            assertTrue(view.counts.all { it.value == 0 })
        }

    @Test
    fun knownModesHaveTheirTexts() =
        runTest {
            assertEquals("Desligado — o job não roda", PurgeSimulationText.mode("OFF"))
            assertEquals("Expurgo — o job apaga os dados vencidos", PurgeSimulationText.mode("PURGE"))
        }

    @Test
    fun simulateAgainReadsAgainAndIsIgnoredWhileReading() =
        runTest {
            val source = FakePurgeSimulationSource()
            val state = state(source)
            val gate = CompletableDeferred<Unit>()
            source.gate = gate
            state.simulate()
            state.simulate()
            runCurrent()
            assertTrue(state.loading)
            assertEquals(2, source.reads)
            gate.complete(Unit)
            runCurrent()
            assertFalse(state.loading)
            assertEquals(2, source.reads)
        }

    @Test
    fun forbiddenShowsTheCatalogMessageWithoutRetry() =
        runTest {
            val denied = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val state = state(FakePurgeSimulationSource(failure = denied))
            assertEquals(denied.userMessage, state.error)
            assertFalse(state.retryable)
            assertNull(state.view)
        }

    @Test
    fun networkFailureOffersRetryThatReads() =
        runTest {
            val source = FakePurgeSimulationSource(failure = IOException("sem rede"))
            val state = state(source)
            assertNotNull(state.error)
            assertTrue(state.retryable)
            source.failure = null
            state.simulate()
            runCurrent()
            assertEquals(2, source.reads)
            assertNull(state.error)
            assertNotNull(state.view)
        }

    @Test
    fun timeoutAndTooManyRequestsAreTransientAndOtherClientErrorsAreNot() =
        runTest {
            listOf(408, 429).forEach {
                assertTrue(
                    state(FakePurgeSimulationSource(failure = ApiError.Problem(it, null, null, emptyList()))).retryable,
                    "$it",
                )
                assertTrue(state(FakePurgeSimulationSource(failure = ApiError.Unexpected(it))).retryable, "$it")
            }
            listOf(400, 401, 404).forEach {
                assertFalse(state(FakePurgeSimulationSource(failure = ApiError.Unexpected(it))).retryable, "$it")
            }
        }

    @Test
    fun clientErrorAfterAGoodReadClearsTheOldView() =
        runTest {
            val source = FakePurgeSimulationSource()
            val state = state(source)
            assertNotNull(state.view)
            source.failure = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            state.simulate()
            runCurrent()
            assertNotNull(state.error)
            assertNull(state.view)
        }

    @Test
    fun networkFailureAfterAGoodReadKeepsTheView() =
        runTest {
            val source = FakePurgeSimulationSource()
            val state = state(source)
            source.failure = IOException("sem rede")
            state.simulate()
            runCurrent()
            assertNotNull(state.error)
            assertNotNull(state.view)
        }

    @Test
    fun serverErrorOffersRetry() =
        runTest {
            val state = state(FakePurgeSimulationSource(failure = ApiError.Problem(503, null, null, emptyList())))
            assertTrue(state.retryable)
        }

    @Test
    fun withoutHotelZoneTheSystemZoneIsUsed() =
        runTest {
            val view = assertNotNull(state(FakePurgeSimulationSource(zone = null)).view)
            assertTrue(Regex("""\d\d/\d\d/\d{4} \d\d:\d\d""").matches(view.cutoff), view.cutoff)
        }
}
