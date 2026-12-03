package com.zeny.desktop.app.folio

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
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
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestPage
import com.zeny.desktop.core.facade.ReceiptRequestStatus
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.uuid.Uuid

private const val READ = "billing.folios.read"
private const val OPERATE = "billing.cashier.operate"
private const val RECEIVE = "billing.payments.receive"
private val LINKED_PIX = Uuid.parse(REFUND_PAYMENT_ID)
private val MANUAL_PIX = Uuid.parse("70000000-0000-0000-0000-0000000000c2")
private val LINKED_CASH = Uuid.parse("70000000-0000-0000-0000-0000000000c3")

/** O botão "Devolver pelo provedor": só no Pix ligado a um pedido de recebimento Pix `RECORDED`; o diálogo. */
@OptIn(ExperimentalTestApi::class)
class ProviderRefundScreenTest {
    private fun payments() =
        FakePaymentSource().apply {
            payments = {
                listOf(
                    paymentOf(id = LINKED_PIX, amount = "100.00", method = "PIX", refundable = "80.00"),
                    paymentOf(id = MANUAL_PIX, amount = "50.00", method = "PIX", refundable = "50.00"),
                    paymentOf(id = LINKED_CASH, amount = "30.00", method = "CASH", refundable = "30.00"),
                )
            }
        }

    private fun receipts(vararg recorded: ReceiptRequest) =
        FakeReceiptRequestSource().apply {
            page = { status, _ ->
                ReceiptRequestPage(
                    if (status ==
                        ReceiptRequestStatus.RECORDED
                    ) {
                        recorded.toList()
                    } else {
                        emptyList()
                    },
                    null,
                )
            }
        }

    private fun recorded(
        paymentId: Uuid,
        method: String = "PIX",
    ) = receiptRequestOf(
        id = "50000000-0000-0000-0000-0000000000${paymentId.toString().takeLast(2)}",
        status = "RECORDED",
    ).copy(paymentId = paymentId.toString(), method = method)

    private fun ComposeUiTest.accounts(
        receipts: ReceiptRequestSource?,
        refunds: RefundRequestSource? = FakeRefundRequestSource(),
    ) {
        val connection =
            FolioConnection(
                FakeFolioSource(),
                cashier = FakeCashierSource(),
                payments = payments(),
                receipts = receipts,
                refunds = refunds,
            )
        setContent { ZenyTheme { AreaContent(Area.ACCOUNTS, connection, "A", setOf(READ, OPERATE, RECEIVE)) } }
        waitForIdle()
        onNodeWithText("Contas").performClick()
        waitForIdle()
        onNodeWithTag("folio-row-$FOLIO_ID").performClick()
        waitForIdle()
        onNodeWithTag("folio-panel").performScrollToNode(hasTestTag("payment-0"))
    }

    @Test
    fun buttonOnlyOnThePixLinkedToARecordedPixReceiptRequest() =
        runComposeUiTest {
            accounts(receipts(recorded(LINKED_PIX), recorded(LINKED_CASH, method = "CASH")))

            onNodeWithTag("provider-refund-0").assertExists()
            onNodeWithText("Devolver pelo provedor").assertExists()
            onNodeWithTag("provider-refund-1").assertDoesNotExist()
            onNodeWithTag("provider-refund-2").assertDoesNotExist()
            // E14: o Pix integrado só tem "Devolver pelo provedor"; o "Reembolsar" manual fica nos outros recebimentos.
            onNodeWithTag("refund-0").assertDoesNotExist()
            onNodeWithTag("refund-1").assertExists()
        }

    @Test
    fun noReceiptRequestsMeansNoButtonAnywhere() =
        runComposeUiTest {
            accounts(receipts())

            onNodeWithTag("refund-0").assertExists()
            listOf(0, 1, 2).forEach { onNodeWithTag("provider-refund-$it").assertDoesNotExist() }
        }

    @Test
    fun failingReadGivesNoButton() =
        runComposeUiTest {
            accounts(FakeReceiptRequestSource().apply { page = { _, _ -> error("sem rede") } })

            onNodeWithTag("provider-refund-0").assertDoesNotExist()
        }

    @Test
    fun withoutTheRefundPortThereIsNoButton() =
        runComposeUiTest {
            accounts(receipts(recorded(LINKED_PIX)), refunds = null)

            onNodeWithTag("provider-refund-0").assertDoesNotExist()
        }

    @Test
    fun dialogHasOnlyAmountAndReasonAndShowsTheStatusAfterSending() =
        runComposeUiTest {
            val refunds = FakeRefundRequestSource()
            accounts(receipts(recorded(LINKED_PIX)), refunds)

            onNodeWithTag("provider-refund-0").performClick()
            waitForIdle()
            onNodeWithTag("provider-refund-dialog").assertExists()
            onNodeWithTag("provider-refund-amount").assertExists()
            onNodeWithTag("provider-refund-reason").assertExists()
            onNodeWithTag("provider-refund-nsu").assertDoesNotExist()
            onNodeWithTag("provider-refund-authorization_code").assertDoesNotExist()

            onNodeWithTag("provider-refund-reason").performTextInput("Cobrado em dobro")
            onNodeWithTag("provider-refund-submit").performClick()
            waitForIdle()

            onNodeWithTag("provider-refund-status").assertExists()
            onNodeWithTag("provider-refund-status").assertTextEquals("Situação: Aguardando o provedor")
            kotlin.test.assertEquals(1, refunds.requestCalls.size)
        }
}
