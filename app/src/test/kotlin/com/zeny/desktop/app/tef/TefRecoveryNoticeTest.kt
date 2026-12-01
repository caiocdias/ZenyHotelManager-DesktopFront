package com.zeny.desktop.app.tef

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.nio.file.Files
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** O aviso da abertura do app: a venda desfeita ou deixada para conferência, com valor e terminal. */
@OptIn(ExperimentalTestApi::class, ExperimentalPathApi::class)
class TefRecoveryNoticeTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-notice")
    private val scope = CoroutineScope(SupervisorJob())
    private val locks = mutableListOf<TefInstanceLock>()
    private val journal = PreferencesTefJournal(base.node("tef/journal"))

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        locks.forEach { it.close() }
        base.removeNode()
        dir.deleteRecursively()
    }

    private fun entry(
        phase: TefPhase,
        saleId: String = "40000000-0000-0000-0000-000000000001",
    ) = TefJournalEntry(saleId, FOLIO_ID, RECEIPT_REQUEST_ID, Money.parse("150.00"), TERMINAL_ID, phase)

    /** Abre o "app": TEF novo sobre o mesmo diário e a mesma loja, com a trava própria. */
    private fun open(withLock: Boolean = true): TefDesk {
        val lock = if (withLock) checkNotNull(TefInstanceLock.acquire(Files.createTempDirectory(dir, "l"))) else null
        lock?.let { locks += it }
        val simulator = TefSimulator(PreferencesTefSimulatorStore(base.node("tef/simulator")))
        val station = TefStation(base.node("tef"), { "true" }, lock)
        return TefDesk(station, simulator, TefSaleFlow(simulator, journal, scope), scope, lock)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.show(desk: TefDesk) {
        desk.recoverOnce()
        setContent { CompositionLocalProvider(LocalTefDesk provides desk) { TefRecoveryNotices() } }
        waitUntil(timeoutMillis = 5_000) { desk.notices.isNotEmpty() }
        waitForIdle()
    }

    @Test
    fun anInterruptedSaleIsUndoneAndTheNoticeSaysTheAmountAndTheTerminal() =
        runComposeUiTest {
            journal.put(entry(TefPhase.REPORTING))
            val desk = open()
            show(desk)

            onNodeWithTag("tef-notice").assertExists()
            val text = desk.notices.single().noticeText()
            assertEquals(
                "Uma venda no cartão de R$ 150,00 no terminal CAIXA_01 ficou sem resposta do servidor e foi desfeita " +
                    "no terminal. Confira a conta antes de cobrar de novo.",
                text,
            )
            onNodeWithTag("tef-notice-text").assertExists()
            assertTrue(journal.all().isEmpty())
            onNodeWithTag("tef-notice-ack").performClick()
            waitForIdle()
            onNodeWithTag("tef-notice").assertDoesNotExist()
        }

    @Test
    fun anAcknowledgedSaleForReviewLeavesTheJournalAndDoesNotComeBack() =
        runComposeUiTest {
            journal.put(entry(TefPhase.ESCALATED))
            val desk = open()
            show(desk)

            assertEquals(
                "Uma venda no cartão de R$ 150,00 no terminal CAIXA_01 ficou para conferência e não foi desfeita. " +
                    "Confira a conta com o gerente.",
                desk.notices.single().noticeText(),
            )
            assertEquals(1, journal.all().size)
            onNodeWithTag("tef-notice-ack").performClick()
            waitForIdle()

            assertTrue(journal.all().isEmpty())
            assertTrue(open().flow.recover().isEmpty())
        }

    @Test
    fun withoutTheInstanceLockNothingIsRecovered() =
        runComposeUiTest {
            journal.put(entry(TefPhase.REPORTING))
            val desk = open(withLock = false)
            desk.recoverOnce()

            assertTrue(desk.notices.isEmpty())
            assertEquals(1, journal.all().size)
        }
}
