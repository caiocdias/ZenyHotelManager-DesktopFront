package com.zeny.desktop.app.folio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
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
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationPage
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
private const val SECRET_NSU = "NSU-SECRETO-5521"

/** A caução TEF na tela da conta: a ação, os botões das linhas TEF e os diálogos, só com o TEF na estação. */
@OptIn(ExperimentalTestApi::class, ExperimentalPathApi::class)
class FolioTefAuthorizationScreenTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-caution-screen")
    private val scope = CoroutineScope(SupervisorJob())
    private val locks = mutableListOf<TefInstanceLock>()
    private val authorizations = FakeCardAuthorizationSource()
    private val receipts = FakeReceiptRequestSource()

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
        val device = TefSimulator(MemoryTefSimulatorStore())
        val station = TefStation(base.node("tef${UUID.randomUUID()}"), { if (simulator) "true" else null }, lock)
        station.terminalId = terminal
        return TefDesk(station, device, TefSaleFlow(device, MemoryTefJournal(), scope), scope)
    }

    private fun tefRow() = cardAuthorizationOf(mode = "TEF", terminal = null)

    private fun ComposeUiTest.accounts(
        tef: TefDesk?,
        vararg items: CardAuthorization,
    ) {
        authorizations.page = { CardAuthorizationPage(items.toList(), null) }
        authorizations.authorizationNsu = { SECRET_NSU }
        val connection =
            FolioConnection(
                FakeFolioSource(),
                cashier = FakeCashierSource(),
                payments = FakePaymentSource(),
                receipts = receipts,
                cardAuthorizations = authorizations,
            )
        setContent {
            ZenyTheme {
                CompositionLocalProvider(LocalTefDesk provides tef) {
                    AreaContent(Area.ACCOUNTS, connection, "A", setOf(READ, RECEIVE))
                }
            }
        }
        waitForIdle()
        onNodeWithText("Contas").performClick()
        waitForIdle()
        onNodeWithTag("folio-row-$FOLIO_ID").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.scrollAndClick(tag: String) {
        onNodeWithTag("folio-panel").performScrollToNode(hasTestTag(tag))
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.awaitSimulator() {
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("tef-approve")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun withoutTheTefOnTheStationTheFolioIsTheSameAsInE10() {
        listOf(null, desk(simulator = false), desk(terminal = null)).forEach { tef ->
            runComposeUiTest {
                accounts(tef, tefRow())
                onNodeWithTag("folio-panel").performScrollToNode(hasTestTag("card-authorizations"))
                onNodeWithTag("request-card-authorization-tef").assertDoesNotExist()
                onNodeWithTag("capture-card-authorization-0").assertDoesNotExist()
                onNodeWithTag("release-card-authorization-0").assertDoesNotExist()
                onNodeWithText(CardAuthorizationText.TEF_ROW_NOTE).assertExists()
            }
        }
    }

    @Test
    fun withoutTefAndWithoutRowsTheSectionStaysHiddenAsInE10() =
        runComposeUiTest {
            accounts(null)
            onNodeWithTag("card-authorizations").assertDoesNotExist()
        }

    @Test
    fun withTheTefTheActionAndTheRowButtonsAppearAndTheDialogsHaveOnlyTheAmountField() =
        runComposeUiTest {
            accounts(desk(), tefRow())
            scrollAndClick("request-card-authorization-tef")
            onNodeWithTag("card-authorization-tef-dialog").assertExists()
            onAllNodes(hasSetTextAction().and(hasAnyAncestor(hasTestTag("card-authorization-tef-dialog"))))
                .assertCountEquals(1)
            onNodeWithTag("card-authorization-tef-back").performClick()
            waitForIdle()

            scrollAndClick("capture-card-authorization-0")
            onNodeWithTag("card-authorization-tef-capture-dialog").assertExists()
            onAllNodes(hasSetTextAction().and(hasAnyAncestor(hasTestTag("card-authorization-tef-capture-dialog"))))
                .assertCountEquals(1)
            onNodeWithTag("card-authorization-tef-capture-back").performClick()
            waitForIdle()

            scrollAndClick("release-card-authorization-0")
            onNodeWithTag("card-authorization-tef-release-dialog").assertExists()
            onAllNodes(hasSetTextAction().and(hasAnyAncestor(hasTestTag("card-authorization-tef-release-dialog"))))
                .assertCountEquals(0)
            onNodeWithText("Liberar a caução de R$ 500,00 no terminal TEF?").assertExists()
        }

    @Test
    fun aReleaseAtTheSimulatorNeverShowsTheNsuOnScreen() =
        runComposeUiTest {
            accounts(desk(), tefRow())
            scrollAndClick("release-card-authorization-0")
            onNodeWithTag("card-authorization-tef-release-submit").performClick()
            waitForIdle()
            awaitSimulator()
            onNodeWithTag("tef-approve").performClick()
            waitUntil(timeoutMillis = 5_000) { authorizations.releaseReportCalls.isNotEmpty() }
            waitForIdle()

            onNodeWithText("Liberação registrada. Confirmada no terminal.").assertExists()
            onAllNodes(hasText(SECRET_NSU, substring = true)).assertCountEquals(0)
            assertEquals(1, authorizations.nsuCalls.size)
        }

    @Test
    fun aCaptureAtTheSimulatorShowsTheResultAndNeverTheNsu() =
        runComposeUiTest {
            accounts(desk(), tefRow())
            scrollAndClick("capture-card-authorization-0")
            onNodeWithTag("card-authorization-tef-capture-submit").performClick()
            waitForIdle()
            awaitSimulator()
            onNodeWithTag("tef-approve").performClick()
            waitUntil(timeoutMillis = 5_000) { receipts.reportCalls.isNotEmpty() }
            waitForIdle()

            onNodeWithText("Captura aprovada e registrada. Confirmada no terminal.").assertExists()
            onAllNodes(hasText(SECRET_NSU, substring = true)).assertCountEquals(0)
        }
}
