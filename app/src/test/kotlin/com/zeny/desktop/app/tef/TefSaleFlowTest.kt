package com.zeny.desktop.app.tef

import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.LocalValidationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** O fluxo da venda TEF com a fonte falsa, o simulador com loja em memória e o tempo virtual. */
@OptIn(ExperimentalCoroutinesApi::class)
class TefSaleFlowTest {
    private val journal = MemoryTefJournal()
    private val store = MemoryTefSimulatorStore()
    private val simulator = TefSimulator(store, Random(7))
    private val terminal = RecordingTerminal(simulator, journal)
    private val source = FakeReceiptRequestSource()
    private val reportPhases = mutableListOf<TefPhase?>()

    private fun problem(
        status: Int,
        code: String?,
    ) = ApiError.Problem(status, code, null, emptyList())

    /** Responde aos reportes na ordem: `String` é o `outcome`, `Throwable` é lançado; o último se repete. */
    private fun respond(vararg answers: Any) {
        source.reportCardResult = { call ->
            reportPhases += journal.all().firstOrNull()?.phase
            when (val answer = answers[minOf(source.reportCalls.size - 1, answers.size - 1)]) {
                is Throwable -> throw answer
                else -> answer as String
            }
        }
    }

    private val keys get() = source.reportCalls.map { it.intent.key }

    private fun TestScope.flow() = TefSaleFlow(terminal, journal, backgroundScope)

    private fun TestScope.sell(
        flow: TefSaleFlow,
        approve: Boolean = true,
        sale: TefSale = tefSale(),
    ): Deferred<TefSaleOutcome> {
        val outcome = async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, sale) }
        runCurrent()
        simulator.choose(approve)
        return outcome
    }

    @Test
    fun recordedJournalsRecordedBeforeConfirmingAndClearsTheJournal() =
        runTest {
            respond("RECORDED")
            val sale = tefSale()

            val outcome = sell(flow(), sale = sale).await()

            val recorded = assertIs<TefSaleOutcome.Recorded>(outcome)
            assertEquals(listOf("sell:${sale.saleId}", "confirm:${sale.saleId}"), terminal.calls)
            assertEquals(TefPhase.SELLING, terminal.phaseAt["sell:${sale.saleId}"])
            assertEquals(listOf<TefPhase?>(TefPhase.REPORTING), reportPhases)
            assertEquals(TefPhase.RECORDED, terminal.phaseAt["confirm:${sale.saleId}"])
            assertTrue(journal.all().isEmpty())
            assertTrue(store.all().isEmpty())
            val report = source.reportCalls.single()
            assertEquals(FOLIO_ID, report.folioId)
            assertEquals(RECEIPT_REQUEST_ID, report.receiptRequestId)
            assertEquals(TERMINAL_ID, report.input.terminalId)
            assertTrue(report.input.approved)
            assertEquals(sale.amount, report.input.amount)
            assertEquals("SIMULADOR", report.input.acquirer)
            assertEquals(report.input.brand, recorded.brand)
            assertEquals(report.input.last4, recorded.last4)
        }

    @Test
    fun localValidationUndoesWithoutEscalation() =
        runTest {
            respond(LocalValidationException("nsu inválido"))

            val outcome = sell(flow()).await()

            assertIs<TefSaleOutcome.Undone>(outcome)
            assertEquals(1, terminal.undos.size)
            assertTrue(terminal.confirms.isEmpty())
            assertTrue(journal.all().isEmpty())
        }

    @Test
    fun cancelledAndFailedReportNothingAndClearTheJournal() =
        runTest {
            val flow = flow()
            val cancelled = async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, tefSale()) }
            runCurrent()
            simulator.cancel()
            assertIs<TefSaleOutcome.Declined>(cancelled.await())

            terminal.sellOverride = { TefSaleResult.Failed("sem papel") }
            assertIs<TefSaleOutcome.Declined>(flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, tefSale()))

            assertTrue(source.reportCalls.isEmpty())
            assertTrue(journal.all().isEmpty())
            assertTrue(terminal.confirms.isEmpty() && terminal.undos.isEmpty())
        }

    @Test
    fun declinedAtTheTerminalIsReportedAndNothingIsConfirmedNorUndone() =
        runTest {
            respond("DECLINED")

            val outcome = sell(flow(), approve = false).await()

            assertIs<TefSaleOutcome.Declined>(outcome)
            val input = source.reportCalls.single().input
            assertEquals(false, input.approved)
            assertEquals("05", input.declineCode)
            assertEquals(null, input.nsu)
            assertTrue(terminal.confirms.isEmpty() && terminal.undos.isEmpty())
            assertTrue(journal.all().isEmpty())
        }

    @Test
    fun exceptionInConfirmHoldsEscalated() =
        runTest {
            respond("RECORDED")
            terminal.failConfirm = true

            val outcome = sell(flow()).await()

            assertEquals(false, assertIs<TefSaleOutcome.Held>(outcome).canRetry)
            assertTrue(terminal.undos.isEmpty())
            assertEquals(listOf(TefPhase.ESCALATED), journal.all().map { it.phase })
        }

    @Test
    fun exceptionInUndoHoldsEscalated() =
        runTest {
            respond(problem(404, null))
            terminal.failUndo = true

            val outcome = sell(flow()).await()

            assertIs<TefSaleOutcome.Held>(outcome)
            assertEquals(listOf(TefPhase.ESCALATED), journal.all().map { it.phase })
        }

    @Test
    fun exceptionInSellTriesUndoAndHoldsEscalated() =
        runTest {
            terminal.sellOverride = { throw IOException("cabo solto") }

            val outcome = flow().run(source, FOLIO_ID, RECEIPT_REQUEST_ID, tefSale())

            assertEquals(false, assertIs<TefSaleOutcome.Held>(outcome).canRetry)
            assertEquals(1, terminal.undos.size)
            assertTrue(source.reportCalls.isEmpty())
            assertEquals(listOf(TefPhase.ESCALATED), journal.all().map { it.phase })
        }

    @Test
    fun twoSimultaneousSalesGoThroughTheTerminalOneAtATime() =
        runTest {
            respond("RECORDED")
            val flow = flow()
            val first = tefSale(saleId = "venda-1")
            val second = tefSale(saleId = "venda-2")

            val a = async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, first) }
            val b = async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, second) }
            runCurrent()
            assertEquals(listOf("sell:venda-1"), terminal.calls)
            simulator.choose(true)
            runCurrent()
            assertEquals(TefPrompt(second.saleId, TefOperationKind.SALE, second.amount), simulator.prompt)
            simulator.choose(true)

            assertIs<TefSaleOutcome.Recorded>(a.await())
            assertIs<TefSaleOutcome.Recorded>(b.await())
            assertEquals(listOf("sell:venda-1", "confirm:venda-1", "sell:venda-2", "confirm:venda-2"), terminal.calls)
        }

    @Test
    fun discrepancyUndoes() =
        runTest {
            respond("DISCREPANCY")

            val outcome = sell(flow()).await()

            assertIs<TefSaleOutcome.Undone>(outcome)
            assertEquals(1, terminal.undos.size)
            assertTrue(terminal.confirms.isEmpty())
            assertTrue(journal.all().isEmpty())
            assertTrue(store.all().isEmpty())
        }

    @Test
    fun concurrentUpdateRetriesWithTheSameKey() =
        runTest {
            respond(problem(409, "CONCURRENT_UPDATE"), problem(409, "CONCURRENT_UPDATE"), "RECORDED")

            val outcome = sell(flow()).await()

            assertIs<TefSaleOutcome.Recorded>(outcome)
            assertEquals(3, keys.size)
            assertEquals(1, keys.toSet().size)
            assertEquals(2_000L, currentTime)
            assertEquals(1, terminal.confirms.size)
        }

    @Test
    fun serverErrorRetriesWithANewKey() =
        runTest {
            respond(problem(503, null), "RECORDED")

            val outcome = sell(flow()).await()

            assertIs<TefSaleOutcome.Recorded>(outcome)
            assertEquals(2, keys.size)
            assertNotEquals(keys[0], keys[1])
            assertEquals(2_000L, currentTime)
        }

    @Test
    fun threeNetworkErrorsHoldForReviewAndRetryReportUsesAnotherKey() =
        runTest {
            respond(ApiError.Network(IOException("rede")))
            val sale = tefSale()
            val flow = flow()

            val held = assertIs<TefSaleOutcome.Held>(sell(flow, sale = sale).await())

            assertTrue(held.canRetry)
            assertEquals(3, keys.toSet().size)
            assertTrue(terminal.confirms.isEmpty() && terminal.undos.isEmpty())
            assertEquals(listOf(TefPhase.ESCALATED), journal.all().map { it.phase })

            val before = keys.toSet()
            val reported = source.reportCalls.last().input
            respond("RECORDED")
            val retried = flow.retryReport(source, sale.saleId)

            assertIs<TefSaleOutcome.Recorded>(retried)
            assertTrue(keys.last() !in before)
            assertEquals(reported, source.reportCalls.last().input)
            assertEquals(listOf("confirm:${sale.saleId}"), terminal.confirms)
            assertTrue(journal.all().isEmpty())
        }

    @Test
    fun cardReportConflictNeverUndoes() =
        runTest {
            respond(problem(409, "CARD_REPORT_CONFLICT"))

            val outcome = sell(flow()).await()

            assertTrue(assertIs<TefSaleOutcome.Held>(outcome).canRetry)
            assertTrue(terminal.undos.isEmpty() && terminal.confirms.isEmpty())
            assertEquals(listOf(TefPhase.ESCALATED), journal.all().map { it.phase })
        }

    @Test
    fun theTerminalNeverReceivesConfirmWithoutRecorded() =
        runTest {
            val answers: List<Any> =
                listOf(
                    "DISCREPANCY",
                    "DECLINED",
                    "SOMETHING_NEW",
                    problem(422, "CARD_AMOUNT_MISMATCH"),
                    problem(400, "VALIDATION_FAILED"),
                    problem(404, "RECEIPT_REQUEST_NOT_FOUND"),
                    problem(409, "CARD_REPORT_CONFLICT"),
                    problem(409, "CONCURRENT_UPDATE"),
                    problem(409, "RECEIPT_REQUEST_NOT_TEF"),
                    problem(403, null),
                    problem(500, null),
                    ApiError.Unexpected(502),
                    ApiError.SessionEnded(null),
                    problem(422, "IDEMPOTENCY_KEY_REUSED"),
                    LocalValidationException("x"),
                )
            val flow = flow()
            answers.forEachIndexed { i, answer ->
                source.reportCalls.clear()
                respond(answer)
                sell(flow, sale = tefSale(saleId = "venda-$i")).await()
            }
            assertTrue(terminal.confirms.isEmpty(), terminal.calls.toString())

            respond("RECORDED")
            sell(flow, sale = tefSale(saleId = "venda-ok")).await()
            assertEquals(listOf("confirm:venda-ok"), terminal.confirms)
        }

    @Test
    fun doubleRetryReportSendsOneReportAtATimeAndConfirmsOnce() =
        runTest {
            respond(problem(409, "CARD_REPORT_CONFLICT"))
            val sale = tefSale()
            val flow = flow()
            assertIs<TefSaleOutcome.Held>(sell(flow, sale = sale).await())
            val answer = CompletableDeferred<String>()
            source.reportCardResult = { answer.await() }

            val first = async { flow.retryReport(source, sale.saleId) }
            val second = async { flow.retryReport(source, sale.saleId) }
            runCurrent()
            assertEquals(2, source.reportCalls.size)
            answer.complete("RECORDED")

            assertIs<TefSaleOutcome.Recorded>(first.await())
            assertEquals(false, assertIs<TefSaleOutcome.Held>(second.await()).canRetry)
            assertEquals(2, source.reportCalls.size)
            assertEquals(listOf("confirm:${sale.saleId}"), terminal.confirms)
        }

    @Test
    fun aSaleCancelledWhileWaitingForTheTerminalEndsWithoutReportAndTheNextOnePasses() =
        runTest {
            val gate = CompletableDeferred<String>()
            source.reportCardResult = { if (source.reportCalls.size == 1) gate.await() else "RECORDED" }
            val flow = flow()
            val first = sell(flow, sale = tefSale(saleId = "venda-1"))
            runCurrent()
            val second = async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, tefSale(saleId = "venda-2")) }
            runCurrent()
            assertEquals(null, simulator.prompt)

            simulator.cancel("venda-2")
            gate.complete("RECORDED")

            assertIs<TefSaleOutcome.Recorded>(first.await())
            assertIs<TefSaleOutcome.Declined>(second.await())
            assertEquals(null, simulator.prompt)
            assertEquals(1, source.reportCalls.size)
            assertTrue(journal.all().isEmpty())
            val third = sell(flow, sale = tefSale(saleId = "venda-3")).await()
            assertIs<TefSaleOutcome.Recorded>(third)
            assertEquals(listOf("confirm:venda-1", "confirm:venda-3"), terminal.confirms)
            assertTrue(terminal.undos.isEmpty())
        }

    @Test
    fun closingTheDialogDoesNotCancelTheReportInFlight() =
        runTest {
            val answer = CompletableDeferred<String>()
            source.reportCardResult = { answer.await() }
            val sale = tefSale()

            val caller = sell(flow(), sale = sale)
            runCurrent()
            caller.cancel()
            answer.complete("RECORDED")
            runCurrent()

            assertEquals(listOf("confirm:${sale.saleId}"), terminal.confirms)
            assertTrue(journal.all().isEmpty())
        }
}
