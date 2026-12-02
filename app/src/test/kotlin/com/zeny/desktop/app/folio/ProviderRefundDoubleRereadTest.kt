package com.zeny.desktop.app.folio

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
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

private const val V_READ = "billing.folios.read"
private const val V_OPERATE = "billing.cashier.operate"
private const val V_RECEIVE = "billing.payments.receive"
private val PIX_A = Uuid.parse("70000000-0000-0000-0000-0000000000d1")
private val PIX_B = Uuid.parse("70000000-0000-0000-0000-0000000000d2")
private val CASH_C = Uuid.parse("70000000-0000-0000-0000-0000000000d3")
private val PIX_ZERO = Uuid.parse("70000000-0000-0000-0000-0000000000d4")

/**
 * Ataques à regra do botão "Devolver pelo provedor": cada condição sozinha (o método do pedido de recebimento, o
 * método do pagamento, o reembolsável e a página do pedido) precisa bastar para tirar ou dar o botão.
 */
@OptIn(ExperimentalTestApi::class)
class ProviderRefundDoubleRereadTest {
    private fun payments() =
        FakePaymentSource().apply {
            payments = {
                listOf(
                    paymentOf(id = PIX_A, amount = "100.00", method = "PIX", refundable = "80.00"),
                    paymentOf(id = PIX_B, amount = "50.00", method = "PIX", refundable = "50.00"),
                    paymentOf(id = CASH_C, amount = "30.00", method = "CASH", refundable = "30.00"),
                    paymentOf(id = PIX_ZERO, amount = "20.00", method = "PIX", refundable = "0.00"),
                )
            }
        }

    private fun linked(
        paymentId: Uuid,
        method: String,
    ): ReceiptRequest =
        receiptRequestOf(
            id = "50000000-0000-0000-0000-0000000000${paymentId.toString().takeLast(2)}",
            status = "RECORDED",
        ).copy(paymentId = paymentId.toString(), method = method)

    /** Os pedidos `RECORDED` em páginas, na ordem; os outros estados vêm vazios. */
    private fun receipts(vararg pages: List<ReceiptRequest>) =
        FakeReceiptRequestSource().apply {
            page = { status, cursor ->
                if (status != ReceiptRequestStatus.RECORDED) {
                    ReceiptRequestPage(emptyList(), null)
                } else {
                    val index = cursor?.removePrefix("p")?.toInt() ?: 0
                    ReceiptRequestPage(pages[index], "p${index + 1}".takeIf { index + 1 < pages.size })
                }
            }
        }

    private fun ComposeUiTest.accounts(
        receipts: ReceiptRequestSource,
        folios: FakeFolioSource = FakeFolioSource(),
        refunds: FakeRefundRequestSource = FakeRefundRequestSource(),
    ) {
        val connection =
            FolioConnection(
                folios,
                cashier = FakeCashierSource(),
                payments = payments(),
                receipts = receipts,
                refunds = refunds,
            )
        setContent { ZenyTheme { AreaContent(Area.ACCOUNTS, connection, "A", setOf(V_READ, V_OPERATE, V_RECEIVE)) } }
        waitForIdle()
        onNodeWithText("Contas").performClick()
        waitForIdle()
        onNodeWithTag("folio-row-$FOLIO_ID").performClick()
        waitForIdle()
        onNodeWithTag("folio-panel").performScrollToNode(hasTestTag("payment-0"))
    }

    @Test
    fun aRecordedCardReceiptRequestPointingAtAPixPaymentGivesNoButton() =
        runComposeUiTest {
            accounts(receipts(listOf(linked(PIX_A, "CREDIT_CARD"), linked(PIX_B, "PIX"))))

            onNodeWithTag("provider-refund-0").assertDoesNotExist()
            onNodeWithTag("provider-refund-1").assertExists()
        }

    @Test
    fun aRecordedPixReceiptRequestPointingAtACashPaymentGivesNoButton() =
        runComposeUiTest {
            accounts(receipts(listOf(linked(CASH_C, "PIX"))))

            onNodeWithTag("refund-2").assertExists()
            listOf(0, 1, 2, 3).forEach { onNodeWithTag("provider-refund-$it").assertDoesNotExist() }
        }

    @Test
    fun aLinkedPixWithNothingLeftToRefundGivesNoButton() =
        runComposeUiTest {
            accounts(receipts(listOf(linked(PIX_ZERO, "PIX"), linked(PIX_A, "PIX"))))

            onNodeWithTag("provider-refund-0").assertExists()
            onNodeWithTag("provider-refund-3").assertDoesNotExist()
        }

    @Test
    fun aPixReceiptRequestOnALaterPageStillGivesTheButton() =
        runComposeUiTest {
            accounts(receipts(listOf(linked(CASH_C, "CASH")), emptyList(), listOf(linked(PIX_B, "PIX"))))

            onNodeWithTag("provider-refund-1").assertExists()
            onNodeWithTag("provider-refund-0").assertDoesNotExist()
        }

    @Test
    fun aRequestThatComesBackRecordedRereadsTheAccountOnce() =
        runComposeUiTest {
            val folios = FakeFolioSource()
            var sent = false
            val refunds =
                FakeRefundRequestSource().apply {
                    request = { _, _ ->
                        sent = true
                        refundRequestOf(paymentId = PIX_A.toString(), status = "RECORDED")
                    }
                    list = {
                        if (sent) {
                            listOf(refundRequestOf(paymentId = PIX_A.toString(), status = "RECORDED"))
                        } else {
                            emptyList()
                        }
                    }
                }
            accounts(receipts(listOf(linked(PIX_A, "PIX"))), folios, refunds)
            val before = folios.folioCalls.size

            onNodeWithTag("provider-refund-0").performClick()
            waitForIdle()
            onNodeWithTag("provider-refund-reason").performTextInput("Cobrado em dobro")
            onNodeWithTag("provider-refund-submit").performClick()
            waitForIdle()

            kotlin.test.assertEquals(1, refunds.requestCalls.size)
            kotlin.test.assertEquals(
                1,
                folios.folioCalls.size - before,
                "o diálogo e a seção viram o mesmo RECORDED: a conta é relida uma vez",
            )
        }
}
