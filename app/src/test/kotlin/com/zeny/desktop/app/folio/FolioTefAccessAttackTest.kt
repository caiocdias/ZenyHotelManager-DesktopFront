package com.zeny.desktop.app.folio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

/** Ataques do testador: "Cartão TEF" exige `billing.payments.receive` e a trava de instância desta estação. */
@OptIn(ExperimentalTestApi::class, ExperimentalPathApi::class)
class FolioTefAccessAttackTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-access")
    private val scope = CoroutineScope(SupervisorJob())
    private val locks = mutableListOf<TefInstanceLock>()

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        locks.forEach { it.close() }
        base.removeNode()
        dir.deleteRecursively()
    }

    private fun desk(withLock: Boolean = true): TefDesk {
        val lock =
            if (withLock) {
                checkNotNull(TefInstanceLock.acquire(Files.createTempDirectory(dir, "lock"))).also { locks += it }
            } else {
                null
            }
        val simulator = TefSimulator(MemoryTefSimulatorStore())
        val station = TefStation(base.node("tef${UUID.randomUUID()}"), { "true" }, lock)
        station.terminalId = "CAIXA_01"
        return TefDesk(station, simulator, TefSaleFlow(simulator, MemoryTefJournal(), scope), scope, lock)
    }

    private fun ComposeUiTest.accounts(
        tef: TefDesk,
        permissions: Set<String>,
    ) {
        val connection =
            FolioConnection(
                FakeFolioSource(),
                cashier = FakeCashierSource(),
                payments = FakePaymentSource(),
                receipts = FakeReceiptRequestSource(),
            )
        setContent {
            ZenyTheme {
                CompositionLocalProvider(LocalTefDesk provides tef) {
                    AreaContent(Area.ACCOUNTS, connection, "A", permissions)
                }
            }
        }
        waitForIdle()
        onNodeWithText("Contas").performClick()
        waitForIdle()
        onNodeWithTag("folio-row-$FOLIO_ID").performClick()
        waitForIdle()
    }

    @Test
    fun withoutPaymentsReceiveTheFolioHasNoTefAction() =
        runComposeUiTest {
            accounts(desk(), setOf("billing.folios.read"))
            onNodeWithTag("folio-panel").assertExists()
            onNodeWithTag("request-pix").assertDoesNotExist()
            onNodeWithTag("request-tef").assertDoesNotExist()
        }

    @Test
    fun withoutTheInstanceLockTheFolioHasNoTefAction() =
        runComposeUiTest {
            accounts(desk(withLock = false), setOf("billing.folios.read", "billing.payments.receive"))
            onNodeWithTag("request-pix").assertExists()
            onNodeWithTag("request-tef").assertDoesNotExist()
        }
}
