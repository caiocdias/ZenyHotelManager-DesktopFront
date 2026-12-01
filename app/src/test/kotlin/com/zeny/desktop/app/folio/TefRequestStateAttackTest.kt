package com.zeny.desktop.app.folio

import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.RecordingTerminal
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Ataques do testador ao diálogo "Cartão TEF": duplo clique na escolha e a tela da conta descartada no meio. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class TefRequestStateAttackTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-attack")
    private val lock = checkNotNull(TefInstanceLock.acquire(dir))
    private val journal = MemoryTefJournal()
    private val source = FakeReceiptRequestSource()
    private var recorded = 0

    @AfterTest
    fun cleanUp() {
        lock.close()
        base.removeNode()
        dir.deleteRecursively()
    }

    private lateinit var simulator: TefSimulator
    private lateinit var terminal: RecordingTerminal

    private fun TestScope.desk(): TefDesk {
        simulator = TefSimulator(MemoryTefSimulatorStore())
        terminal = RecordingTerminal(simulator, journal)
        val station = TefStation(base.node("tef"), { "true" }, lock).also { it.terminalId = "CAIXA_01" }
        return TefDesk(station, simulator, TefSaleFlow(terminal, journal, backgroundScope), backgroundScope)
    }

    private fun state(
        desk: TefDesk,
        scope: CoroutineScope,
    ) = TefRequestState(source, scope, FOLIO_ID.toString(), desk, null, { recorded++ }, {})

    private fun TestScope.requested(state: TefRequestState) =
        state.also {
            it.amount = "150,00"
            it.confirm()
            runCurrent()
        }

    @Test
    fun aDoubleClickOnApproveReportsOnceAndConfirmsOnce() =
        runTest {
            val state = requested(state(desk(), backgroundScope))
            val saleId = assertNotNull(state.prompt).saleId

            state.approve()
            state.approve()
            state.decline()
            runCurrent()

            val report = source.reportCalls.single()
            assertTrue(report.input.approved)
            assertEquals(listOf("sell:$saleId", "confirm:$saleId"), terminal.calls)
            assertEquals(1, recorded)
        }

    @Test
    fun theFolioScreenDiscardedWithTheReportInFlightStillConfirmsTheRecordedSale() =
        runTest {
            val gate = CompletableDeferred<String>()
            source.reportCardResult = { gate.await() }
            // O escopo do FolioState: sai da tela da conta e ele é cancelado com o reporte em voo.
            val folioScope = CoroutineScope(backgroundScope.coroutineContext + Job())
            val state = requested(state(desk(), folioScope))
            val saleId = assertNotNull(state.prompt).saleId
            state.approve()
            runCurrent()
            assertTrue(state.reporting)

            folioScope.cancel()
            runCurrent()
            gate.complete("RECORDED")
            runCurrent()

            assertEquals(listOf("confirm:$saleId"), terminal.confirms)
            assertTrue(terminal.undos.isEmpty())
            assertTrue(journal.all().isEmpty())
        }

    @Test
    fun aSecondDialogWaitsForTheFirstSaleAndShowsItsOwnPromptAfterwards() =
        runTest {
            val desk = desk()
            val gate = CompletableDeferred<String>()
            var calls = 0
            source.reportCardResult = { if (++calls == 1) gate.await() else "RECORDED" }
            val first = requested(state(desk, backgroundScope))
            first.approve()
            runCurrent()
            first.close()

            val second = requested(state(desk, backgroundScope))
            assertEquals(null, second.prompt, "o terminal ainda está no reporte da primeira venda")
            gate.complete("RECORDED")
            runCurrent()

            assertNotNull(second.prompt)
            second.approve()
            runCurrent()
            assertIs<TefSaleOutcome.Recorded>(second.outcome)
            assertEquals(2, terminal.confirms.size)
        }
}
