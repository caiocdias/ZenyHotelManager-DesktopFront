package com.zeny.desktop.app.folio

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
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.design.theme.ZenyTheme
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"

/** "Cartão no terminal" na seção "Pagamentos" da conta: quando aparece e o que o diálogo mostra. */
@OptIn(ExperimentalTestApi::class)
class FolioCardScreenTest {
    private fun ComposeUiTest.accounts(
        receipts: ReceiptRequestSource?,
        permissions: Set<String> = setOf(READ, RECEIVE),
    ) {
        val connection =
            FolioConnection(
                FakeFolioSource(),
                cashier = FakeCashierSource(),
                payments = FakePaymentSource(),
                receipts = receipts,
            )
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

    private fun withTerminals(vararg names: String) =
        FakeReceiptRequestSource().apply { terminals = { names.toList() } }

    @Test
    fun withoutTerminalsTheFolioIsTheSameAsBefore() {
        runComposeUiTest {
            accounts(FakeReceiptRequestSource())
            onNodeWithTag("request-card").assertDoesNotExist()
            onNodeWithTag("request-pix").assertExists()
            onNodeWithTag("receive-payment").assertExists()
        }
        runComposeUiTest {
            val failing = FakeReceiptRequestSource().apply { terminals = { throw ApiError.Network(IOException("x")) } }
            accounts(failing)
            onNodeWithTag("request-card").assertDoesNotExist()
            onNodeWithTag("request-pix").assertExists()
            onNodeWithTag("receive-payment").assertExists()
            onNodeWithTag("folio-error").assertDoesNotExist()
        }
        runComposeUiTest {
            val forbidden =
                FakeReceiptRequestSource().apply {
                    terminals = { throw ApiError.Problem(403, "FORBIDDEN", null, emptyList()) }
                }
            accounts(forbidden)
            onNodeWithTag("request-card").assertDoesNotExist()
            onNodeWithTag("folio-error").assertDoesNotExist()
        }
    }

    @Test
    fun theActionNeedsTerminalsPermissionAndThePort() {
        runComposeUiTest {
            accounts(withTerminals("RECEPCAO_01"), setOf(READ))
            onNodeWithTag("request-card").assertDoesNotExist()
        }
        runComposeUiTest {
            accounts(null)
            onNodeWithTag("request-card").assertDoesNotExist()
        }
        runComposeUiTest {
            accounts(withTerminals("RECEPCAO_01"))
            onNodeWithTag("request-card").assertExists()
        }
    }

    @Test
    fun theDialogHasOnlyTheAmountAsTextField() =
        runComposeUiTest {
            accounts(withTerminals("RECEPCAO_01", "RECEPCAO_02"))
            scrollAndClick("request-card")

            onNodeWithTag("card-dialog").assertExists()
            onAllNodes(hasSetTextAction().and(hasAnyAncestor(hasTestTag("card-dialog")))).assertCountEquals(1)
            onNodeWithTag("card-amount").assertExists()
            onNodeWithTag("card-terminal-0").assertExists()
            onNodeWithTag("card-terminal-1").assertExists()
        }

    @Test
    fun requestShowsTheWaitingTextAndFailedOffersAskAgain() =
        runComposeUiTest {
            val receipts =
                withTerminals("RECEPCAO_01", "RECEPCAO_02").apply {
                    requestCard = { _, _ -> cardRequestOf(chargeStatus = "FAILED") }
                }
            accounts(receipts)
            scrollAndClick("request-card")
            onNodeWithTag("card-amount").performTextInput("150,00")
            click("card-method-debit")
            click("card-terminal-1")
            click("card-submit")

            val call = receipts.cardCalls.single()
            assertEquals(CardMethod.DEBIT, call.input.method)
            assertEquals("RECEPCAO_02", call.input.terminal)
            onNodeWithText("A venda foi recusada no terminal", substring = true).assertExists()
            onNodeWithTag("card-ask-again").assertExists()
        }

    @Test
    fun heldFailureNeverOffersAskAgain() =
        runComposeUiTest {
            val receipts =
                withTerminals("RECEPCAO_01").apply {
                    requestCard = { _, _ -> cardRequestOf(chargeStatus = "FAILED", held = true) }
                }
            accounts(receipts)
            scrollAndClick("request-card")
            onNodeWithTag("card-amount").performTextInput("150,00")
            click("card-submit")

            onNodeWithText("O dinheiro pode ter saído do cartão", substring = true).assertExists()
            onNodeWithTag("card-ask-again").assertDoesNotExist()
        }

    @Test
    fun missingTerminalIsRefusedBeforeNetwork() =
        runComposeUiTest {
            val receipts = withTerminals("RECEPCAO_01", "RECEPCAO_02")
            accounts(receipts)
            scrollAndClick("request-card")
            onNodeWithTag("card-amount").performTextInput("150,00")
            click("card-submit")

            onNodeWithTag("card-terminal-error").assertExists()
            assertEquals(0, receipts.cardCalls.size)
        }
}
