package com.zeny.desktop.app.tef

import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.util.prefs.BackingStoreException
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** O diário que falha ao gravar (disco cheio) nunca leva a desfazer uma venda que o servidor pode ter gravado. */
@OptIn(ExperimentalCoroutinesApi::class)
class TefJournalFailureTest {
    private val journal = MemoryTefJournal()
    private val store = MemoryTefSimulatorStore()
    private val simulator = TefSimulator(store, Random(5))
    private val terminal = RecordingTerminal(simulator, journal)
    private val source = FakeReceiptRequestSource()

    /** O diário que lança ao gravar as fases em [failing], como um `flush` de `Preferences` sem disco. */
    private fun failingOn(vararg failing: TefPhase) =
        object : TefJournal by journal {
            override fun put(entry: TefJournalEntry) {
                if (entry.phase in failing) throw IllegalStateException(BackingStoreException("disco cheio"))
                journal.put(entry)
            }
        }

    private fun TestScope.approve(flow: TefSaleFlow): TefSaleOutcome {
        val outcome = async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, tefSale()) }
        runCurrent()
        simulator.choose(true)
        runCurrent()
        return outcome.getCompleted()
    }

    @Test
    fun aJournalFailureOnRecordedStillConfirmsOnTheTerminal() =
        runTest {
            source.reportCardResult = { "RECORDED" }
            val flow = TefSaleFlow(terminal, failingOn(TefPhase.RECORDED), backgroundScope)

            assertIs<TefSaleOutcome.Recorded>(approve(flow))

            assertEquals(1, terminal.confirms.size)
            assertTrue(terminal.undos.isEmpty())
            assertTrue(journal.all().none { it.phase == TefPhase.REPORTING || it.phase == TefPhase.SELLING })
        }

    @Test
    fun aJournalFailureOnEscalatedNeverLeavesReportingAndTheSaleIsNeverUndone() =
        runTest {
            source.reportCardResult = { throw ApiError.Problem(409, "CARD_REPORT_CONFLICT", null, emptyList()) }
            val failing = failingOn(TefPhase.ESCALATED)
            val flow = TefSaleFlow(terminal, failing, backgroundScope)

            val held = assertIs<TefSaleOutcome.Held>(approve(flow))

            assertTrue(held.canRetry)
            assertTrue(journal.all().none { it.phase == TefPhase.REPORTING || it.phase == TefPhase.SELLING })
            val reopened = RecordingTerminal(TefSimulator(store), journal)
            TefSaleFlow(reopened, journal, backgroundScope).recover()
            assertTrue(reopened.undos.isEmpty(), reopened.calls.toString())

            source.reportCardResult = { "RECORDED" }
            val retried = flow.retryReport(source, tefSale().saleId)

            assertIs<TefSaleOutcome.Recorded>(retried)
            assertEquals(1, terminal.confirms.size)
            assertTrue(terminal.undos.isEmpty())
        }

    @Test
    fun aJournalFailureOnReportingUndoesBeforeReporting() =
        runTest {
            val flow = TefSaleFlow(terminal, failingOn(TefPhase.REPORTING), backgroundScope)

            assertIs<TefSaleOutcome.Undone>(approve(flow))

            assertTrue(source.reportCalls.isEmpty())
            assertEquals(1, terminal.undos.size)
            assertTrue(terminal.confirms.isEmpty())
            assertTrue(journal.all().isEmpty())
        }

    @Test
    fun aJournalFailureOnSellingNeverReachesTheTerminal() =
        runTest {
            val flow = TefSaleFlow(terminal, failingOn(TefPhase.SELLING), backgroundScope)

            assertIs<TefSaleOutcome.Declined>(flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, tefSale()))

            assertTrue(terminal.calls.isEmpty())
            assertTrue(source.reportCalls.isEmpty())
        }

    @Test
    fun journalEntryAndInterruptedSaleToStringLeaveTheTerminalOut() {
        val entry =
            TefJournalEntry("v", FOLIO_ID, RECEIPT_REQUEST_ID, Money.parse("1.00"), "TERMINAL_X", TefPhase.SELLING)
        val interrupted = TefInterruptedSale("v", Money.parse("1.00"), "TERMINAL_X", undone = true)

        assertFalse("TERMINAL_X" in entry.toString())
        assertFalse("TERMINAL_X" in interrupted.toString())
    }
}
