package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ReceiptRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val POLL = 5_000L

/** Ataque ao diálogo "Pedir Pix": respostas tardias, troca de `held` no meio da releitura e repetições. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um ataque por teste
class PixRequestStateAtaqueTest {
    private var recorded = 0
    private var folioClosed = 0

    private fun TestScope.newState(source: FakeReceiptRequestSource) =
        PixRequestState(
            source,
            backgroundScope,
            FOLIO_ID.toString(),
            null,
            { ZoneId.of("America/Sao_Paulo") },
            { recorded++ },
            { folioClosed++ },
        ).also { it.amount = "150,00" }

    private fun TestScope.requested(source: FakeReceiptRequestSource) =
        newState(source).also {
            it.confirm()
            runCurrent()
        }

    @Test
    fun requestAnswerArrivingAfterCloseLeavesNothingAndNeverReports() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            source.request = { _, _ -> late.await() }
            val state = newState(source)
            state.confirm()
            runCurrent()
            assertTrue(late.asked)

            state.close()
            late.answer(receiptRequestOf(status = "RECORDED"))
            runCurrent()
            advanceTimeBy(POLL * 3)

            assertEquals(0, recorded)
            assertNull(state.copyAndPaste)
            assertFalse(state.requested)
            assertTrue(source.getCalls.isEmpty())
        }

    @Test
    fun copyAndPasteDisappearsWhenAReadingTurnsHeldAndComesBackWhenReleased() =
        runTest {
            val source = FakeReceiptRequestSource()
            val copied = mutableListOf<String>()
            source.get = { receiptRequestOf(held = true) }
            val state = requested(source)
            assertEquals(PIX_COPY_AND_PASTE, state.copyAndPaste)

            advanceTimeBy(POLL + 1)
            assertNull(state.copyAndPaste)
            state.copy { copied += it }
            assertTrue(copied.isEmpty(), "segurado: nada vai para a área de transferência")
            assertNull(state.copyNotice)

            source.get = { receiptRequestOf(held = false) }
            advanceTimeBy(POLL)
            assertEquals(PIX_COPY_AND_PASTE, state.copyAndPaste)
        }

    @Test
    fun copyAndPasteDisappearsWhenTheChargeFailsInAReading() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.get = { receiptRequestOf(chargeStatus = "FAILED") }
            val state = requested(source)
            advanceTimeBy(POLL + 1)
            assertNull(state.copyAndPaste)
        }

    @Test
    fun recordedIsReportedOnceEvenWhenRequestAnswerAndReadingBothSayRecorded() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> receiptRequestOf(status = "RECORDED") }
            source.get = { receiptRequestOf(status = "RECORDED") }
            requested(source)
            advanceTimeBy(POLL * 4)
            assertEquals(1, recorded)
            assertTrue(source.getCalls.isEmpty())
        }

    @Test
    fun confirmAfterTheRequestWasDoneNeverRequestsAgain() =
        runTest {
            val source = FakeReceiptRequestSource()
            val state = requested(source)
            state.confirm()
            state.confirm()
            runCurrent()
            assertEquals(1, source.requestCalls.size)
        }

    @Test
    fun editsAfterTheRequestWasDoneAreIgnored() =
        runTest {
            val source = FakeReceiptRequestSource()
            val state = requested(source)
            state.amount = "999,00"
            state.deposit = true
            state.expiresInMinutes = "5"
            assertEquals("150,00", state.amount)
            assertFalse(state.deposit)
            assertEquals("30", state.expiresInMinutes)
        }

    @Test
    fun retryAfterNetworkErrorSendsTheSameBodyAndTheSameIntent() =
        runTest {
            val source = FakeReceiptRequestSource()
            var fail = true
            source.request = { _, _ ->
                if (fail) throw ApiError.Network(IOException("sem rede"))
                receiptRequestOf()
            }
            val state = newState(source)
            state.deposit = true
            state.expiresInMinutes = "45"
            state.confirm()
            runCurrent()
            assertTrue(state.unconfirmed)

            state.amount = "1,00"
            state.deposit = false
            state.expiresInMinutes = "1"
            fail = false
            state.confirm()
            runCurrent()

            assertEquals(2, source.requestCalls.size)
            assertEquals(source.requestCalls[0].input, source.requestCalls[1].input)
            assertEquals(true, source.requestCalls[1].input.deposit)
            assertEquals(45, source.requestCalls[1].input.expiresInMinutes)
            assertSame(source.requestCalls[0].intent, source.requestCalls[1].intent)
        }

    @Test
    fun readingFailingForeverNeverStopsNorReportsRecorded() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.get = { throw ApiError.Network(IOException("sem rede")) }
            val state = requested(source)
            advanceTimeBy(POLL * 5 + 1)
            assertEquals(5, source.getCalls.size)
            assertEquals(1, source.maxInFlightReads)
            assertEquals(0, recorded)
            assertEquals(PIX_COPY_AND_PASTE, state.copyAndPaste)
        }

    @Test
    fun readingSlowerThanTheIntervalNeverOverlapsAfterClose() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            source.get = { late.await() }
            val state = requested(source)
            advanceTimeBy(POLL + 1)
            state.close()
            advanceTimeBy(POLL * 5)
            assertEquals(1, source.getCalls.size)
        }
}
