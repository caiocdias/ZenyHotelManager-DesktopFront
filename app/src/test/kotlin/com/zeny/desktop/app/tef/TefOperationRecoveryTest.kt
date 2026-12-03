package com.zeny.desktop.app.tef

import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A operação da caução interrompida: aprovada no simulador, o app fecha antes da resposta do reporte e a abertura
 * seguinte (flow novo sobre o mesmo diário e a mesma loja em preferências) desfaz, confirma ou deixa para conferência.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TefOperationRecoveryTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val journalNode = base.node("tef/journal")
    private val storeNode = base.node("tef/simulator")
    private val journal = PreferencesTefJournal(journalNode)
    private val store = PreferencesTefSimulatorStore(storeNode)

    @AfterTest
    fun cleanUp() {
        base.removeNode()
    }

    /** Abre o "app" de novo: simulador e flow novos sobre o mesmo diário e a mesma loja. */
    private fun TestScope.reopen(): Pair<RecordingTerminal, TefSaleFlow> {
        val terminal = RecordingTerminal(TefSimulator(PreferencesTefSimulatorStore(storeNode)), journal)
        return terminal to TefSaleFlow(terminal, PreferencesTefJournal(journalNode), backgroundScope)
    }

    private fun entry(
        id: String,
        phase: TefPhase,
        kind: TefOperationKind,
    ) = TefJournalEntry(id, FOLIO_ID, RECEIPT_REQUEST_ID, Money.parse("300.00"), TERMINAL_ID, phase, kind)

    @Test
    fun anApprovedOperationWithoutAnswerIsUndoneOnTheNextOpening() =
        runTest {
            cautionKinds.forEach { kind ->
                val rig = TefOperationRig(kind, this, journal, store)
                rig.receipts.reportCardResult = { awaitCancellation() }
                rig.authorizations.reportAuthorization = { _, _, _ -> awaitCancellation() }
                rig.authorizations.reportRelease = { _, _, _ -> awaitCancellation() }
                val app = CoroutineScope(backgroundScope.coroutineContext + Job())
                rig.start(rig.flow(app), app)
                runCurrent()
                rig.simulator.choose(true)
                runCurrent()
                assertEquals(listOf(TefPhase.REPORTING), journal.all().map { it.phase }, "$kind")
                assertEquals(1, store.all().size, "$kind")
                app.cancel()

                val (terminal, flow) = reopen()
                val interrupted = flow.recover()

                val expected = TefInterruptedSale(rig.op.operationId, rig.op.amount, TERMINAL_ID, true, kind)
                assertEquals(listOf(expected), interrupted, "$kind")
                assertEquals(listOf("undo:${rig.op.operationId}"), terminal.calls, "$kind")
                assertTrue(store.all().isEmpty() && journal.all().isEmpty(), "$kind")
            }
        }

    @Test
    fun aRecordedOperationIsConfirmedNeverUndoneAndSilent() =
        runTest {
            cautionKinds.forEach { kind ->
                store.put(TefSimulatorSale("op-$kind", Money.parse("300.00"), TERMINAL_ID))
                journal.put(entry("op-$kind", TefPhase.RECORDED, kind))

                val (terminal, flow) = reopen()

                assertTrue(flow.recover().isEmpty(), "$kind")
                assertEquals(listOf("confirm:op-$kind"), terminal.calls, "$kind")
                assertTrue(store.all().isEmpty() && journal.all().isEmpty(), "$kind")
            }
        }

    @Test
    fun anEscalatedOperationStaysForReviewWithItsKind() =
        runTest {
            cautionKinds.forEach { kind ->
                store.put(TefSimulatorSale("op-$kind", Money.parse("300.00"), TERMINAL_ID))
                journal.put(entry("op-$kind", TefPhase.ESCALATED, kind))

                val (terminal, flow) = reopen()
                val interrupted = flow.recover()

                val expected = TefInterruptedSale("op-$kind", Money.parse("300.00"), TERMINAL_ID, false, kind)
                assertEquals(listOf(expected), interrupted)
                assertTrue(terminal.calls.isEmpty(), "$kind")
                assertEquals(1, store.all().size)
                flow.acknowledge("op-$kind")
                store.remove("op-$kind")
                assertTrue(journal.all().isEmpty())
            }
        }

    @Test
    fun anEntryAndAPendingSaleWrittenByTheE03AreRecoveredAsASale() =
        runTest {
            journalNode.put("venda-e03", "$FOLIO_ID|$RECEIPT_REQUEST_ID|150.00|$TERMINAL_ID|REPORTING")
            storeNode.put("venda-e03", "1|150.00|$TERMINAL_ID")
            journalNode.flush()
            storeNode.flush()
            assertEquals(listOf("venda-e03"), store.all().map { it.saleId })

            val (terminal, flow) = reopen()
            val interrupted = flow.recover()

            val sale = TefInterruptedSale("venda-e03", Money.parse("150.00"), TERMINAL_ID, true, TefOperationKind.SALE)
            assertEquals(listOf(sale), interrupted)
            assertEquals(listOf("undo:venda-e03"), terminal.calls)
            assertTrue(store.all().isEmpty() && journal.all().isEmpty())
        }

    @Test
    fun theNoticeNamesTheOperationWithTheAmountAndTheTerminal() {
        val amount = Money.parse("300.00")
        val names =
            mapOf(
                TefOperationKind.SALE to "Uma venda no cartão",
                TefOperationKind.PRE_AUTHORIZATION to "Uma caução (pré-autorização)",
                TefOperationKind.CAPTURE to "Uma captura da caução",
                TefOperationKind.RELEASE to "Uma liberação da caução",
            )
        names.forEach { (kind, name) ->
            val undone = TefInterruptedSale("op", amount, TERMINAL_ID, true, kind).noticeText()
            val held = TefInterruptedSale("op", amount, TERMINAL_ID, false, kind).noticeText()
            listOf(undone, held).forEach {
                assertTrue(it.startsWith("$name de R$ 300,00 no terminal $TERMINAL_ID"), it)
            }
            assertTrue("foi desfeita no terminal" in undone, undone)
            assertTrue("para conferência" in held && "não foi desfeita" in held, held)
        }
    }
}
