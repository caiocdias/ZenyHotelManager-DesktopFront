package com.zeny.desktop.app.folio

import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.RecordingTerminal
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefPhase
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.app.tef.TefSaleResult
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CardMethod
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val TERMINAL = "CAIXA_01"

/** O diálogo "Cartão TEF": pedido, simulador, reporte pelo flow e o resultado em pt-BR. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class TefRequestStateTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-state")
    private val lock = checkNotNull(TefInstanceLock.acquire(dir))
    private val journal = MemoryTefJournal()
    private var recorded = 0
    private var listChanged = 0
    private var folioClosed = 0
    private val notices = mutableListOf<String>()

    @AfterTest
    fun cleanUp() {
        lock.close()
        base.removeNode()
        dir.deleteRecursively()
    }

    private class Rig(
        val desk: TefDesk,
        val terminal: RecordingTerminal,
        val source: FakeReceiptRequestSource,
        val state: TefRequestState,
    )

    private fun TestScope.rig(source: FakeReceiptRequestSource = FakeReceiptRequestSource()): Rig {
        val simulator = TefSimulator(MemoryTefSimulatorStore())
        val terminal = RecordingTerminal(simulator, journal)
        val station = TefStation(base.node("tef"), { "true" }, lock).also { it.terminalId = TERMINAL }
        val desk = TefDesk(station, simulator, TefSaleFlow(terminal, journal, backgroundScope), backgroundScope)
        val state =
            TefRequestState(
                source,
                backgroundScope,
                FOLIO_ID.toString(),
                desk,
                null,
                { recorded++ },
                { folioClosed++ },
                { listChanged++ },
                { notices += it },
            )
        return Rig(desk, terminal, source, state)
    }

    private fun TestScope.requested(
        rig: Rig,
        amount: String = "150,00",
    ) = rig.state.also {
        it.amount = amount
        it.confirm()
        runCurrent()
    }

    @Test
    fun defaultsAreCreditAndNoDeposit() =
        runTest {
            val state = rig().state
            assertEquals(CardMethod.CREDIT, state.method)
            assertFalse(state.deposit)
        }

    @Test
    fun theRequestSendsAmountMethodAndDepositWithoutTerminalAndShowsTheSimulator() =
        runTest {
            val rig = rig()
            val state = rig.state
            state.amount = "150,00"
            state.method = CardMethod.DEBIT
            state.deposit = true
            state.confirm()
            runCurrent()

            val call = rig.source.tefCalls.single()
            assertEquals("150.00", call.input.amount.toApi())
            assertEquals(CardMethod.DEBIT, call.input.method)
            assertTrue(call.input.deposit)
            assertTrue(state.requested)
            assertEquals(1, listChanged)
            val prompt = assertNotNull(state.prompt)
            assertEquals(TERMINAL, prompt.terminalId)
            assertEquals("150.00", prompt.amount.toApi())
        }

    @Test
    fun approvedAndRecordedRereadsTheFolioAndConfirmsOnTheTerminal() =
        runTest {
            val rig = rig()
            val state = requested(rig)
            val saleId = assertNotNull(state.prompt).saleId

            state.approve()
            runCurrent()

            assertEquals(1, rig.source.reportCalls.size)
            val report = rig.source.reportCalls.single()
            assertTrue(report.input.approved)
            assertEquals(listOf("confirm:$saleId"), rig.terminal.confirms)
            assertEquals(1, recorded)
            assertIs<TefSaleOutcome.Recorded>(state.outcome)
            assertEquals("Venda aprovada e registrada. Confirmada no terminal.", state.resultText)
            assertFalse(state.reporting)
            assertNull(state.prompt)
        }

    @Test
    fun declinedReportsDeclinedAndNeverRereadsTheBalance() =
        runTest {
            val rig = rig()
            rig.source.reportCardResult = { "DECLINED" }
            val state = requested(rig)

            state.decline()
            runCurrent()

            val report = rig.source.reportCalls.single()
            assertFalse(report.input.approved)
            assertIs<TefSaleOutcome.Declined>(state.outcome)
            assertEquals("A venda foi recusada no terminal. O saldo não mudou.", state.resultText)
            assertEquals(0, recorded)
            assertTrue(rig.terminal.confirms.isEmpty())
        }

    @Test
    fun theServerRefusingTefShowsTheCatalogTextAndNeverTouchesTheTerminal() =
        runTest {
            val rig = rig()
            rig.source.requestTef = { _, _ ->
                throw ApiError.Problem(422, "PAYMENT_TEF_NOT_ENABLED", null, emptyList())
            }
            val state = rig.state
            state.amount = "150,00"
            state.confirm()
            runCurrent()

            val message = assertNotNull(state.message)
            assertFalse("PAYMENT_TEF_NOT_ENABLED" in message)
            assertTrue(message.isNotBlank())
            assertFalse(state.requested)
            assertTrue(rig.terminal.calls.isEmpty())
            assertNull(state.prompt)
        }

    @Test
    fun aDoubleClickOnTheRequestMakesOneRequestOnly() =
        runTest {
            val rig = rig()
            val gate = CompletableDeferred<Unit>()
            val original = rig.source.requestTef
            rig.source.requestTef = { input, intent ->
                gate.await()
                original(input, intent)
            }
            val state = rig.state
            state.amount = "150,00"
            state.confirm()
            state.confirm()
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            state.confirm()
            runCurrent()

            assertEquals(1, rig.source.tefCalls.size)
        }

    @Test
    fun closingWithTheReportInFlightStillConfirmsAndRereadsTheFolio() =
        runTest {
            val rig = rig()
            val gate = CompletableDeferred<String>()
            rig.source.reportCardResult = { gate.await() }
            val state = requested(rig)
            val saleId = assertNotNull(state.prompt).saleId
            state.approve()
            runCurrent()
            assertTrue(state.reporting)

            state.close()
            runCurrent()
            assertEquals(0, recorded)
            gate.complete("RECORDED")
            runCurrent()

            assertEquals(listOf("confirm:$saleId"), rig.terminal.confirms)
            assertEquals(1, recorded)
            assertTrue(journal.all().isEmpty())
        }

    @Test
    fun closingBeforeTheChoiceCancelsTheSimulatorAndReportsNothing() =
        runTest {
            val rig = rig()
            val state = requested(rig)
            assertNotNull(state.prompt)

            state.close()
            runCurrent()

            assertNull(rig.desk.simulator.prompt)
            assertTrue(rig.source.reportCalls.isEmpty())
            assertEquals(0, recorded)
            assertTrue(journal.all().isEmpty())
        }

    @Test
    fun aHeldReportOffersRetryOnlyWhenNotRunningAndTheRetryRecords() =
        runTest {
            val rig = rig()
            var answer: suspend () -> String = { throw ApiError.Problem(403, "FORBIDDEN", null, emptyList()) }
            rig.source.reportCardResult = { answer() }
            val state = requested(rig)
            val saleId = assertNotNull(state.prompt).saleId
            state.approve()
            runCurrent()

            val held = assertIs<TefSaleOutcome.Held>(state.outcome)
            assertTrue(held.canRetry)
            assertTrue(state.canRetry)
            assertEquals(TefPhase.ESCALATED, journal.all().single().phase)
            assertTrue(rig.terminal.confirms.isEmpty() && rig.terminal.undos.isEmpty())

            val gate = CompletableDeferred<String>()
            answer = { gate.await() }
            state.retryReport()
            runCurrent()
            assertFalse(state.canRetry)
            state.retryReport()
            runCurrent()
            gate.complete("RECORDED")
            runCurrent()

            assertEquals(2, rig.source.reportCalls.size)
            assertEquals(listOf("confirm:$saleId"), rig.terminal.confirms)
            assertEquals(1, recorded)
            assertIs<TefSaleOutcome.Recorded>(state.outcome)
        }

    @Test
    fun aSaleWaitingForTheTerminalSaysSoAndAfterTheChoiceSaysItIsRegistering() =
        runTest {
            val first = rig()
            val gate = CompletableDeferred<String>()
            first.source.reportCardResult = { gate.await() }
            val firstState = requested(first)
            firstState.approve()
            runCurrent()
            assertEquals("Registrando a venda na conta…", firstState.progressText)
            val second =
                TefRequestState(first.source, backgroundScope, FOLIO_ID.toString(), first.desk, null, {}, {})
            requested(Rig(first.desk, first.terminal, first.source, second))

            assertNull(second.prompt)
            assertEquals("Aguardando o terminal…", second.progressText)
            gate.complete("RECORDED")
            runCurrent()
            assertNotNull(second.prompt)
            assertNull(second.progressText)
        }

    @Test
    fun aHeldResultArrivingWithTheDialogClosedGoesToTheFolioNotice() =
        runTest {
            val rig = rig()
            val gate = CompletableDeferred<String>()
            rig.source.reportCardResult = { gate.await() }
            val state = requested(rig)
            state.approve()
            runCurrent()
            state.close()

            gate.completeExceptionally(ApiError.Problem(409, "CARD_REPORT_CONFLICT", null, emptyList()))
            runCurrent()

            val text = notices.single()
            assertTrue("não foi desfeita" in text, text)
            assertFalse("CARD_REPORT_CONFLICT" in text)
        }

    @Test
    fun anUndoneResultArrivingWithTheDialogClosedGoesToTheFolioNotice() =
        runTest {
            val rig = rig()
            val gate = CompletableDeferred<String>()
            rig.source.reportCardResult = { gate.await() }
            val state = requested(rig)
            state.approve()
            runCurrent()
            state.close()

            gate.complete("DISCREPANCY")
            runCurrent()

            assertEquals(1, rig.terminal.undos.size)
            assertTrue("desfeita" in notices.single())
        }

    @Test
    fun aTerminalThatFailsShowsTheFlowTextNotDeclined() =
        runTest {
            val rig = rig()
            rig.terminal.sellOverride = { TefSaleResult.Failed("sem papel") }
            val state = requested(rig)

            assertEquals("O terminal não passou a venda. Nada foi cobrado.", state.resultText)
            assertTrue(notices.isEmpty())
        }
}
