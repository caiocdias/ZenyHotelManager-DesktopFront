package com.zeny.desktop.app.folio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.AreaContent
import com.zeny.desktop.app.cashier.FakeCashierSource
import com.zeny.desktop.app.shell.Area
import com.zeny.desktop.app.tef.LocalTefDesk
import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import com.zeny.desktop.design.theme.ZenyTheme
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

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"

/** "Cartão TEF" na seção "Pagamentos" da conta: só com o simulador ligado e o terminal da estação configurado. */
@OptIn(ExperimentalTestApi::class, ExperimentalPathApi::class)
class FolioTefScreenTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-screen")
    private val scope = CoroutineScope(SupervisorJob())
    private val locks = mutableListOf<TefInstanceLock>()

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        locks.forEach { it.close() }
        base.removeNode()
        dir.deleteRecursively()
    }

    private fun desk(
        simulator: Boolean = true,
        terminal: String? = "CAIXA_01",
    ): TefDesk {
        val lock = checkNotNull(TefInstanceLock.acquire(Files.createTempDirectory(dir, "lock"))).also { locks += it }
        val terminalDevice = TefSimulator(MemoryTefSimulatorStore())
        val station = TefStation(base.node("tef${UUID.randomUUID()}"), { if (simulator) "true" else null }, lock)
        station.terminalId = terminal
        return TefDesk(station, terminalDevice, TefSaleFlow(terminalDevice, MemoryTefJournal(), scope), scope)
    }

    private fun ComposeUiTest.accounts(
        receipts: ReceiptRequestSource?,
        tef: TefDesk?,
    ) {
        val connection =
            FolioConnection(
                FakeFolioSource(),
                cashier = FakeCashierSource(),
                payments = FakePaymentSource(),
                receipts = receipts,
            )
        setContent {
            ZenyTheme {
                CompositionLocalProvider(LocalTefDesk provides tef) {
                    AreaContent(Area.ACCOUNTS, connection, "A", setOf(READ, RECEIVE))
                }
            }
        }
        waitForIdle()
        click("Contas", byText = true)
        click("folio-row-$FOLIO_ID")
    }

    private fun ComposeUiTest.click(
        target: String,
        byText: Boolean = false,
    ) {
        (if (byText) onNodeWithText(target) else onNodeWithTag(target)).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.scrollAndClick(tag: String) {
        onNodeWithTag("folio-panel").performScrollToNode(hasTestTag(tag))
        click(tag)
    }

    @Test
    fun withoutTheSimulatorOrWithoutATerminalTheFolioIsTheSameAsBefore() {
        listOf(null, desk(simulator = false), desk(terminal = null)).forEach { tef ->
            runComposeUiTest {
                accounts(FakeReceiptRequestSource(), tef)
                onNodeWithTag("request-tef").assertDoesNotExist()
                onNodeWithTag("request-pix").assertExists()
                onNodeWithTag("receive-payment").assertExists()
            }
        }
    }

    @Test
    fun withTheSimulatorAndATerminalTheActionExistsAndTheDialogHasOnlyTheAmountAsTextField() =
        runComposeUiTest {
            accounts(FakeReceiptRequestSource(), desk())
            scrollAndClick("request-tef")

            onNodeWithTag("tef-dialog").assertExists()
            onAllNodes(hasSetTextAction().and(hasAnyAncestor(hasTestTag("tef-dialog")))).assertCountEquals(1)
            onNodeWithTag("tef-method-credit").assertExists()
            onNodeWithTag("tef-deposit").assertExists()
        }

    @Test
    fun anApprovedSaleShowsTheSimulatorThenTheRecordedText() =
        runComposeUiTest {
            val receipts = FakeReceiptRequestSource()
            accounts(receipts, desk())
            scrollAndClick("request-tef")
            onNodeWithTag("tef-amount").performTextInput("150,00")
            click("tef-submit")

            onNodeWithText("Simulador do terminal TEF — R$ 150,00").assertExists()
            click("tef-approve")
            waitUntil(timeoutMillis = 5_000) { receipts.reportCalls.isNotEmpty() }
            waitForIdle()

            assertEquals(1, receipts.tefCalls.size)
            onNodeWithText("Venda aprovada e registrada. Confirmada no terminal.").assertExists()
            onNodeWithTag("tef-approve").assertDoesNotExist()
        }

    @Test
    fun aDeclinedSaleSaysNothingWasCharged() =
        runComposeUiTest {
            val receipts = FakeReceiptRequestSource().apply { reportCardResult = { "DECLINED" } }
            accounts(receipts, desk())
            scrollAndClick("request-tef")
            onNodeWithTag("tef-amount").performTextInput("150,00")
            click("tef-submit")
            click("tef-decline")
            waitUntil(timeoutMillis = 5_000) { receipts.reportCalls.isNotEmpty() }
            waitForIdle()

            onNodeWithText("A venda foi recusada no terminal. O saldo não mudou.").assertExists()
        }
}
