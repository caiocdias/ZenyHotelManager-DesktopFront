package com.zeny.desktop.app.tef

import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A venda interrompida: o diário e a loja do simulador em preferências sobrevivem ao flow descartado. */
@OptIn(ExperimentalCoroutinesApi::class)
class TefRecoveryTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val journal = PreferencesTefJournal(base.node("tef/journal"))
    private val store = PreferencesTefSimulatorStore(base.node("tef/simulator"))
    private val source = FakeReceiptRequestSource()

    @AfterTest
    fun cleanUp() {
        base.removeNode()
    }

    /** Abre o "app": simulador e flow novos sobre o mesmo diário e a mesma loja. */
    private fun TestScope.open(
        scope: CoroutineScope = backgroundScope,
    ): Triple<TefSimulator, RecordingTerminal, TefSaleFlow> {
        val simulator = TefSimulator(store)
        val terminal = RecordingTerminal(simulator, journal)
        return Triple(simulator, terminal, TefSaleFlow(terminal, journal, scope))
    }

    @Test
    fun anApprovedSaleWithoutAnswerIsUndoneOnTheNextOpening() =
        runTest {
            source.reportCardResult = { awaitCancellation() }
            val firstScope = CoroutineScope(backgroundScope.coroutineContext + Job())
            val (simulator, _, flow) = open(firstScope)
            val sale = tefSale(amount = "245.90")
            firstScope.async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, sale) }
            runCurrent()
            simulator.choose(true)
            runCurrent()
            assertEquals(listOf(TefPhase.REPORTING), journal.all().map { it.phase })
            assertEquals(1, store.all().size)
            firstScope.cancel()

            val (_, terminal, reopened) = open()
            val interrupted = reopened.recover()

            assertEquals(listOf(TefInterruptedSale(sale.saleId, Money.parse("245.90"), TERMINAL_ID, true)), interrupted)
            assertEquals(listOf("undo:${sale.saleId}"), terminal.calls)
            assertTrue(store.all().isEmpty())
            assertTrue(journal.all().isEmpty())
        }

    @Test
    fun aSellingEntryIsUndoneToo() =
        runTest {
            journal.put(entry("venda-1", TefPhase.SELLING))

            val (_, terminal, flow) = open()

            assertEquals(listOf(true), flow.recover().map { it.undone })
            assertEquals(listOf("undo:venda-1"), terminal.calls)
        }

    @Test
    fun aRecordedEntryIsConfirmedNeverUndoneAndSilent() =
        runTest {
            store.put(TefSimulatorSale("venda-1", Money.parse("10.00"), TERMINAL_ID))
            journal.put(entry("venda-1", TefPhase.RECORDED))

            val (_, terminal, flow) = open()

            assertTrue(flow.recover().isEmpty())
            assertEquals(listOf("confirm:venda-1"), terminal.calls)
            assertTrue(store.all().isEmpty())
            assertTrue(journal.all().isEmpty())
        }

    @Test
    fun anEscalatedEntryStaysUntilAcknowledged() =
        runTest {
            store.put(TefSimulatorSale("venda-1", Money.parse("10.00"), TERMINAL_ID))
            journal.put(entry("venda-1", TefPhase.ESCALATED))

            val (_, terminal, flow) = open()
            val interrupted = flow.recover()

            assertEquals(listOf(TefInterruptedSale("venda-1", Money.parse("10.00"), TERMINAL_ID, false)), interrupted)
            assertTrue(terminal.calls.isEmpty())
            assertEquals(1, store.all().size)
            assertEquals(listOf(TefPhase.ESCALATED), journal.all().map { it.phase })
            assertEquals(1, open().third.recover().size)

            flow.acknowledge("venda-1")
            assertTrue(journal.all().isEmpty())
        }

    @Test
    fun threeNetworkErrorsAreNotUndoneOnTheNextOpening() =
        runTest {
            source.reportCardResult = { throw ApiError.Network(IOException("rede")) }
            val (simulator, _, flow) = open()
            val sale = tefSale()
            val outcome = async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, sale) }
            runCurrent()
            simulator.choose(true)
            assertIs<TefSaleOutcome.Held>(outcome.await())

            val (_, terminal, reopened) = open()

            assertEquals(listOf(false), reopened.recover().map { it.undone })
            assertTrue(terminal.calls.isEmpty())
            assertEquals(1, store.all().size)
        }

    @Test
    fun aFailedUndoOnRecoveryEscalates() =
        runTest {
            journal.put(entry("venda-1", TefPhase.REPORTING))
            val (_, terminal, flow) = open()
            terminal.failUndo = true

            assertEquals(listOf(false), flow.recover().map { it.undone })
            assertEquals(listOf(TefPhase.ESCALATED), journal.all().map { it.phase })
        }

    @Test
    fun theJournalSurvivesAcrossInstancesAndIgnoresUnreadableEntries() {
        journal.put(entry("venda-1", TefPhase.REPORTING))
        base.node("tef/journal").put("lixo", "não é uma entrada")

        assertEquals(
            listOf(entry("venda-1", TefPhase.REPORTING)),
            PreferencesTefJournal(base.node("tef/journal")).all(),
        )
        journal.remove("venda-1")
        journal.remove("desconhecida")
        assertTrue(PreferencesTefJournal(base.node("tef/journal")).all().isEmpty())
    }

    @Test
    fun theJournalKeepsTheKindAsTheLastFieldAndReadsTheE03FormatAsASale() {
        val node = base.node("tef/journal")
        journal.put(entry("op-1", TefPhase.REPORTING).copy(kind = TefOperationKind.RELEASE))
        val head = "$FOLIO_ID|$RECEIPT_REQUEST_ID|10.00|$TERMINAL_ID"
        assertEquals("$head|REPORTING|RELEASE", node.get("op-1", null))
        node.put("venda-e03", "$head|RECORDED")
        node.put("tipo-novo", "$head|REPORTING|FUTURE_KIND")
        node.put("sete-campos", "$head|REPORTING|SALE|x")

        val read = PreferencesTefJournal(node).all().associateBy { it.saleId }

        assertEquals(setOf("op-1", "venda-e03"), read.keys)
        assertEquals(TefOperationKind.RELEASE, read.getValue("op-1").kind)
        assertEquals(TefOperationKind.SALE, read.getValue("venda-e03").kind)
        assertEquals(TefPhase.RECORDED, read.getValue("venda-e03").phase)
    }

    private fun entry(
        saleId: String,
        phase: TefPhase,
    ) = TefJournalEntry(saleId, FOLIO_ID, RECEIPT_REQUEST_ID, Money.parse("10.00"), TERMINAL_ID, phase)
}
