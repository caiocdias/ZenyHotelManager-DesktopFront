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
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.FolioResponse
import kotlin.test.Test
import kotlin.test.assertEquals

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"

/** "Pedir Pix" na seção "Pagamentos" da conta: quando aparece e o que o diálogo mostra. */
@OptIn(ExperimentalTestApi::class)
class FolioPixScreenTest {
    private fun ComposeUiTest.accounts(
        folios: FolioSource,
        receipts: ReceiptRequestSource?,
        permissions: Set<String>,
    ) {
        val connection =
            FolioConnection(folios, cashier = FakeCashierSource(), payments = FakePaymentSource(), receipts = receipts)
        setContent { ZenyTheme { AreaContent(Area.ACCOUNTS, connection, "A", permissions) } }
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

    private fun ComposeUiTest.requestPix(amount: String = "150,00") {
        scrollAndClick("request-pix")
        onNodeWithTag("pix-amount").performTextInput(amount)
        click("pix-submit")
    }

    @Test
    fun requestPixNeedsPermissionThePortAndAnOpenFolio() {
        runComposeUiTest {
            accounts(FakeFolioSource(), FakeReceiptRequestSource(), setOf(READ))
            onNodeWithTag("request-pix").assertDoesNotExist()
        }
        runComposeUiTest {
            accounts(FakeFolioSource(), null, setOf(READ, RECEIVE))
            onNodeWithTag("receive-payment").assertExists()
            onNodeWithTag("request-pix").assertDoesNotExist()
        }
        runComposeUiTest {
            val closed = FakeFolioSource().apply { folio = { folioOf(status = FolioResponse.Status.CLOSED) } }
            accounts(closed, FakeReceiptRequestSource(), setOf(READ, RECEIVE))
            onNodeWithText("Situação: Conta encerrada").assertExists()
            onNodeWithTag("request-pix").assertDoesNotExist()
        }
        runComposeUiTest {
            accounts(FakeFolioSource(), FakeReceiptRequestSource(), setOf(READ, RECEIVE))
            onNodeWithTag("request-pix").assertExists()
        }
    }

    @Test
    fun requestShowsCopyAndPasteExpiryAndCloseClearsIt() =
        runComposeUiTest {
            val receipts = FakeReceiptRequestSource()
            accounts(FakeFolioSource(), receipts, setOf(READ, RECEIVE))

            requestPix()

            onNodeWithTag("pix-copy-and-paste").assertExists()
            onNodeWithTag("pix-copy").assertExists()
            onNodeWithTag("pix-qr").assertExists()
            onNodeWithText("Situação: Aguardando pagamento").assertExists()
            onNodeWithTag("pix-expires").assertExists()
            assertEquals(
                "150.00",
                receipts.requestCalls
                    .single()
                    .input.amount
                    .toApi(),
            )

            click("pix-back")

            onNodeWithTag("pix-dialog").assertDoesNotExist()
            onNodeWithTag("pix-qr").assertDoesNotExist()
            onNodeWithText(PIX_COPY_AND_PASTE, substring = true).assertDoesNotExist()
        }

    @Test
    fun heldShowsTheExplanationAndNoCopyAndPaste() =
        runComposeUiTest {
            val receipts = FakeReceiptRequestSource().apply { request = { _, _ -> receiptRequestOf(held = true) } }
            accounts(FakeFolioSource(), receipts, setOf(READ, RECEIVE))

            requestPix()

            onNodeWithTag("pix-warning").assertExists()
            onNodeWithTag("pix-copy-and-paste").assertDoesNotExist()
            onNodeWithTag("pix-copy").assertDoesNotExist()
            onNodeWithTag("pix-qr").assertDoesNotExist()
        }

    @Test
    fun notConfiguredShowsPortugueseInTheDialog() =
        runComposeUiTest {
            val receipts =
                FakeReceiptRequestSource().apply {
                    request = { _, _ -> throw ApiError.Problem(422, "PAYMENT_PIX_NOT_CONFIGURED", null, emptyList()) }
                }
            accounts(FakeFolioSource(), receipts, setOf(READ, RECEIVE))

            requestPix()

            onNodeWithText("O Pix não está configurado para este hotel.").assertExists()
            onNodeWithTag("pix-copy-and-paste").assertDoesNotExist()
        }
}
