package com.zeny.desktop.app.tef

import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** Ataques do testador ao fluxo da venda TEF: a chave de cada repetição, o que nunca desfaz e quem chama. */
@OptIn(ExperimentalCoroutinesApi::class)
class TefSaleFlowAttackTest {
    private val journal = MemoryTefJournal()
    private val store = MemoryTefSimulatorStore()
    private val simulator = TefSimulator(store, Random(11))
    private val terminal = RecordingTerminal(simulator, journal)
    private val source = FakeReceiptRequestSource()

    private fun problem(
        status: Int,
        code: String?,
    ) = ApiError.Problem(status, code, null, emptyList())

    /** Responde aos reportes na ordem: `String` é o `outcome`, `Throwable` é lançado; o último se repete. */
    private fun respond(vararg answers: Any) {
        source.reportCardResult = {
            when (val answer = answers[minOf(source.reportCalls.size - 1, answers.size - 1)]) {
                is Throwable -> throw answer
                else -> answer as String
            }
        }
    }

    private val keys get() = source.reportCalls.map { it.intent.key }

    private suspend fun TestScope.approvedSale(
        flow: TefSaleFlow = TefSaleFlow(terminal, journal, backgroundScope),
        sale: TefSale = tefSale(),
    ): TefSaleOutcome {
        val outcome = async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, sale) }
        runCurrent()
        simulator.choose(true)
        return outcome.await()
    }

    /** Uma abertura nova do app sobre o mesmo diário e a mesma loja do simulador. */
    private fun TestScope.reopen(): Pair<RecordingTerminal, TefSaleFlow> {
        val reopened = RecordingTerminal(TefSimulator(store), journal)
        return reopened to TefSaleFlow(reopened, journal, backgroundScope)
    }

    @Test
    fun concurrentUpdateKeepsTheKeyAndTheServerErrorAfterItRenewsTheKey() =
        runTest {
            respond(problem(409, "CONCURRENT_UPDATE"), problem(503, null), "RECORDED")

            assertIs<TefSaleOutcome.Recorded>(approvedSale())

            assertEquals(3, keys.size)
            assertEquals(keys[0], keys[1], "409 CONCURRENT_UPDATE repete com a mesma chave")
            assertNotEquals(keys[1], keys[2], "o 503 repete com chave nova")
            assertEquals(1, terminal.confirms.size)
            assertTrue(terminal.undos.isEmpty())
        }

    @Test
    fun idempotencyKeyInUseRetriesWithTheSameKey() =
        runTest {
            respond(problem(409, "IDEMPOTENCY_KEY_IN_USE"), problem(409, "IDEMPOTENCY_KEY_IN_USE"), "RECORDED")

            assertIs<TefSaleOutcome.Recorded>(approvedSale())

            assertEquals(3, keys.size)
            assertEquals(1, keys.toSet().size)
        }

    @Test
    fun threeConcurrentUpdatesHoldWithoutConfirmOrUndoAndTheNextOpeningKeepsTheSale() =
        runTest {
            respond(problem(409, "CONCURRENT_UPDATE"))

            val held = assertIs<TefSaleOutcome.Held>(approvedSale())

            assertTrue(held.canRetry)
            assertEquals(3, source.reportCalls.size)
            assertTrue(terminal.confirms.isEmpty() && terminal.undos.isEmpty())
            assertEquals(listOf(TefPhase.ESCALATED), journal.all().map { it.phase })
            val (reopened, flow) = reopen()
            assertEquals(listOf(false), flow.recover().map { it.undone })
            assertTrue(reopened.calls.isEmpty())
            assertEquals(1, store.all().size)
        }

    @Test
    fun approvalRequiredOnTheReportNeitherConfirmsNorUndoesAndTheNextOpeningKeepsTheSale() =
        runTest {
            val permission = "billing.payments.receive"
            respond(ApiError.ApprovalRequired(permission, permission, "folio", null, null))

            val held = assertIs<TefSaleOutcome.Held>(approvedSale())

            assertTrue("permissão" in held.text)
            assertEquals(1, source.reportCalls.size)
            assertTrue(terminal.confirms.isEmpty() && terminal.undos.isEmpty())
            val (reopened, flow) = reopen()
            assertEquals(listOf(false), flow.recover().map { it.undone })
            assertTrue(reopened.calls.isEmpty())
        }

    @Test
    fun anUnknownOutcomeNeitherConfirmsNorUndoesAndTheNextOpeningKeepsTheSale() =
        runTest {
            respond("PARTIALLY_RECORDED")

            assertIs<TefSaleOutcome.Held>(approvedSale())

            assertEquals(1, source.reportCalls.size)
            assertTrue(terminal.confirms.isEmpty() && terminal.undos.isEmpty())
            val (reopened, flow) = reopen()
            flow.recover()
            assertTrue(reopened.undos.isEmpty())
        }

    @Test
    fun aRecordedEntryWhoseConfirmFailsOnRecoveryIsNeverUndoneOnLaterOpenings() =
        runTest {
            val amount = Money.parse("10.00")
            store.put(TefSimulatorSale("venda-1", amount, TERMINAL_ID))
            val recorded = TefPhase.RECORDED
            journal.put(TefJournalEntry("venda-1", FOLIO_ID, RECEIPT_REQUEST_ID, amount, TERMINAL_ID, recorded))
            val (first, flow) = reopen()
            first.failConfirm = true

            assertEquals(listOf(false), flow.recover().map { it.undone })
            assertEquals(listOf("confirm:venda-1"), first.calls)
            assertEquals(listOf(TefPhase.ESCALATED), journal.all().map { it.phase })

            val (second, again) = reopen()
            again.recover()
            assertTrue(second.calls.isEmpty(), "a venda gravada nunca é desfeita: ${second.calls}")
            assertEquals(1, store.all().size)
        }

    @Test
    fun cancellingTheCallerWithTheReportInFlightStillConfirmsARecordedSale() =
        runTest {
            val gate = CompletableDeferred<String>()
            source.reportCardResult = { gate.await() }
            val flow = TefSaleFlow(terminal, journal, backgroundScope)
            // O escopo de quem abriu o diálogo (o FolioState): a tela da conta é descartada com o reporte em voo.
            val caller = CoroutineScope(backgroundScope.coroutineContext + Job())
            val sale = tefSale()
            caller.async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, sale) }
            runCurrent()
            simulator.choose(true)
            runCurrent()
            assertEquals(1, source.reportCalls.size)

            caller.cancel()
            runCurrent()
            gate.complete("RECORDED")
            runCurrent()

            assertEquals(listOf("confirm:${sale.saleId}"), terminal.confirms)
            assertTrue(terminal.undos.isEmpty())
            assertTrue(journal.all().isEmpty())
            assertTrue(store.all().isEmpty())
        }

    @Test
    fun cancellingTheCallerWithRetriesPendingKeepsRetryingWithTheRightKey() =
        runTest {
            respond(problem(503, null), "RECORDED")
            val flow = TefSaleFlow(terminal, journal, backgroundScope)
            val caller = CoroutineScope(backgroundScope.coroutineContext + Job())
            caller.async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, tefSale()) }
            runCurrent()
            simulator.choose(true)
            runCurrent()
            caller.cancel()
            // O reporte em voo roda em segundo plano: o tempo virtual avança à mão (advanceUntilIdle o ignora).
            advanceTimeBy(10.seconds)
            runCurrent()

            assertEquals(2, keys.size)
            assertNotEquals(keys[0], keys[1])
            assertEquals(1, terminal.confirms.size)
            assertTrue(journal.all().isEmpty())
        }

    @Test
    fun theNextSaleRunsAfterACallerWasCancelledMidReport() =
        runTest {
            val gate = CompletableDeferred<String>()
            var first = true
            source.reportCardResult = {
                if (first) {
                    first = false
                    gate.await()
                } else {
                    "RECORDED"
                }
            }
            val flow = TefSaleFlow(terminal, journal, backgroundScope)
            val caller = CoroutineScope(backgroundScope.coroutineContext + Job())
            val firstSale = tefSale("40000000-0000-0000-0000-000000000001")
            caller.async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, firstSale) }
            runCurrent()
            simulator.choose(true)
            runCurrent()
            caller.cancel()
            gate.complete("RECORDED")
            runCurrent()

            val second = approvedSale(flow, tefSale("40000000-0000-0000-0000-000000000002"))

            assertIs<TefSaleOutcome.Recorded>(second)
            assertEquals(2, terminal.confirms.size)
        }
}
