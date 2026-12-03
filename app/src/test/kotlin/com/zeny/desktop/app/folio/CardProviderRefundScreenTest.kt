package com.zeny.desktop.app.folio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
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
import kotlin.uuid.Uuid

private const val READ = "billing.folios.read"
private const val OPERATE = "billing.cashier.operate"
private const val RECEIVE = "billing.payments.receive"
private val SMART_POS_SALE = Uuid.parse("70000000-0000-0000-0000-0000000000d1")
private val TEF_SALE = Uuid.parse("70000000-0000-0000-0000-0000000000d2")
private val MANUAL_CARD = Uuid.parse("70000000-0000-0000-0000-0000000000d3")
private val CASH = Uuid.parse("70000000-0000-0000-0000-0000000000d4")
private val CAPTURE = Uuid.parse("70000000-0000-0000-0000-0000000000d5")
private val OTHER_TEF = Uuid.parse("70000000-0000-0000-0000-0000000000d6")

/**
 * As ações da linha dos pagamentos (E14): o recebimento manual fica igual, com "Reembolsar"; a venda de cartão
 * integrada só tem "Devolver pelo provedor" (a TEF, só com o TEF desta estação).
 */
@OptIn(ExperimentalTestApi::class, ExperimentalPathApi::class)
class CardProviderRefundScreenTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-card-refund-screen")
    private val scope = CoroutineScope(SupervisorJob())
    private val locks = mutableListOf<TefInstanceLock>()

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        locks.forEach { it.close() }
        base.removeNode()
        dir.deleteRecursively()
    }

    private fun desk(): TefDesk {
        val lock = checkNotNull(TefInstanceLock.acquire(Files.createTempDirectory(dir, "lock"))).also { locks += it }
        val device = TefSimulator(MemoryTefSimulatorStore())
        val station = TefStation(base.node("tef${UUID.randomUUID()}"), { "true" }, lock)
        station.terminalId = "CAIXA_01"
        return TefDesk(station, device, TefSaleFlow(device, MemoryTefJournal(), scope), scope)
    }

    private fun payments() =
        FakePaymentSource().apply {
            payments = {
                listOf(
                    paymentOf(
                        id = SMART_POS_SALE,
                        amount = "120.00",
                        method = "CREDIT_CARD",
                        refundable = "120.00",
                        card = saleCardOf("SMART_POS"),
                    ),
                    paymentOf(
                        id = TEF_SALE,
                        amount = "150.00",
                        method = "DEBIT_CARD",
                        refundable = "150.00",
                        card = saleCardOf("TEF"),
                        nsu = "31415926",
                    ),
                    paymentOf(
                        id = MANUAL_CARD,
                        amount = "80.00",
                        method = "CREDIT_CARD",
                        refundable = "80.00",
                        cardBrand = "VISA",
                        cardLast4 = "4242",
                    ),
                    paymentOf(id = CASH, amount = "30.00", method = "CASH", refundable = "30.00"),
                    paymentOf(
                        id = CAPTURE,
                        amount = "60.00",
                        method = "CREDIT_CARD",
                        refundable = "60.00",
                        card = saleCardOf("SMART_POS"),
                        capturedAuthorization = Uuid.parse("80000000-0000-0000-0000-0000000000e1"),
                    ),
                    paymentOf(
                        id = OTHER_TEF,
                        amount = "70.00",
                        method = "CREDIT_CARD",
                        refundable = "70.00",
                        card = saleCardOf("TEF", terminal = "CAIXA_07"),
                        nsu = "27182818",
                    ),
                )
            }
        }

    private fun ComposeUiTest.accounts(
        tef: TefDesk?,
        refunds: RefundRequestSource? = FakeRefundRequestSource(),
    ) {
        val connection =
            FolioConnection(
                FakeFolioSource(),
                cashier = FakeCashierSource(),
                payments = payments(),
                receipts = FakeReceiptRequestSource(),
                refunds = refunds,
            )
        setContent {
            ZenyTheme {
                CompositionLocalProvider(LocalTefDesk provides tef) {
                    AreaContent(Area.ACCOUNTS, connection, "A", setOf(READ, OPERATE, RECEIVE))
                }
            }
        }
        waitForIdle()
        onNodeWithText("Contas").performClick()
        waitForIdle()
        onNodeWithTag("folio-row-$FOLIO_ID").performClick()
        waitForIdle()
        onNodeWithTag("folio-panel").performScrollToNode(hasTestTag("payment-5"))
    }

    @Test
    fun manualReceiptsKeepReembolsarAndIntegratedCardSalesOnlyHaveTheProvider() =
        runComposeUiTest {
            accounts(desk())

            onNodeWithTag("provider-refund-0").assertExists()
            onNodeWithTag("refund-0").assertDoesNotExist()
            onNodeWithTag("provider-refund-1").assertExists()
            onNodeWithTag("refund-1").assertDoesNotExist()
            onNodeWithTag("refund-2").assertExists()
            onNodeWithTag("provider-refund-2").assertDoesNotExist()
            onNodeWithTag("refund-3").assertExists()
            onNodeWithTag("provider-refund-3").assertDoesNotExist()
        }

    @Test
    fun theCaptureOfACautionAndATefSaleOfAnotherTerminalKeepReembolsar() =
        runComposeUiTest {
            accounts(desk())

            onNodeWithTag("refund-4").assertExists()
            onNodeWithTag("provider-refund-4").assertDoesNotExist()
            onNodeWithTag("refund-5").assertExists()
            onNodeWithTag("provider-refund-5").assertDoesNotExist()
        }

    @Test
    fun withoutTheTefAtThisStationTheTefSaleKeepsReembolsarAndTheServerDecides() =
        runComposeUiTest {
            accounts(tef = null)

            onNodeWithTag("provider-refund-0").assertExists()
            onNodeWithTag("provider-refund-1").assertDoesNotExist()
            onNodeWithTag("refund-1").assertExists()
            onNodeWithTag("refund-2").assertExists()
        }

    @Test
    fun withoutAProviderNothingChangesForTheManualReceipts() =
        runComposeUiTest {
            accounts(tef = null, refunds = null)

            onNodeWithTag("refund-2").assertExists()
            onNodeWithTag("refund-3").assertExists()
            listOf(0, 1, 2, 3).forEach { onNodeWithTag("provider-refund-$it").assertDoesNotExist() }
        }

    @Test
    fun theCardDialogHasTheWholeAmountLocked() =
        runComposeUiTest {
            accounts(desk())
            onNodeWithTag("provider-refund-0").performClick()
            waitForIdle()

            onNodeWithTag("provider-refund-amount").assertIsNotEnabled()
            onNodeWithTag("provider-refund-amount").assert(hasText("120,00", substring = true))
        }
}
