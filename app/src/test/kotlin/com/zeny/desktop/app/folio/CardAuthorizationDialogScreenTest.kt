package com.zeny.desktop.app.folio

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"

/** O diálogo "Caução no terminal" na tela da conta: o botão, os campos e o envio. */
@OptIn(ExperimentalTestApi::class)
class CardAuthorizationDialogScreenTest {
    private val authorizations = FakeCardAuthorizationSource()

    private fun ComposeUiTest.accounts(
        terminals: List<String> = listOf("RECEPCAO_01", "RECEPCAO_02"),
        permissions: Set<String> = setOf(READ, RECEIVE),
    ) {
        val receipts = FakeReceiptRequestSource().apply { this.terminals = { terminals } }
        // Sem `cashier` com turno aberto: a caução não exige turno de caixa.
        val connection =
            FolioConnection(
                FakeFolioSource(),
                cashier = FakeCashierSource(),
                payments = FakePaymentSource(),
                receipts = receipts,
                cardAuthorizations = authorizations,
            )
        setContent { ZenyTheme { AreaContent(Area.ACCOUNTS, connection, "A", permissions) } }
        waitForIdle()
        onNodeWithText("Contas").performClick()
        waitForIdle()
        onNodeWithTag("folio-row-$FOLIO_ID").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.openDialog() {
        onNodeWithTag("folio-panel").performScrollToNode(hasTestTag("request-card-authorization"))
        onNodeWithTag("request-card-authorization").performClick()
        waitForIdle()
    }

    @Test
    fun theButtonLivesInTheSectionOnlyWhenTheActionIsAvailable() =
        runComposeUiTest {
            accounts(terminals = emptyList())
            onNodeWithTag("request-card-authorization").assertDoesNotExist()
        }

    @Test
    fun theButtonIsThereWithoutAnOpenShift() =
        runComposeUiTest {
            accounts()
            onNodeWithTag("folio-panel").performScrollToNode(hasTestTag("request-card-authorization"))
            onNodeWithTag("request-card-authorization").assertExists()
            onNodeWithText("Caução no terminal").assertExists()
        }

    @Test
    fun theDialogHasOnlyTheAmountAsTextFieldAndTheTerminalChoice() =
        runComposeUiTest {
            accounts()
            openDialog()
            onNodeWithTag("card-authorization-dialog").assertExists()
            onAllNodes(hasSetTextAction().and(hasAnyAncestor(hasTestTag("card-authorization-dialog"))))
                .assertCountEquals(1)
            onNodeWithTag("card-authorization-terminal-0").assertExists()
            onNodeWithTag("card-authorization-terminal-1").assertExists()
        }

    @Test
    fun hostileAmountDisablesSubmitWithTheErrorOnTheFieldAndNoCall() =
        runComposeUiTest {
            accounts()
            openDialog()
            onNodeWithTag("card-authorization-terminal-0").performClick()
            onNodeWithTag("card-authorization-amount").performTextInput("1000000,01")
            waitForIdle()
            onNodeWithTag("card-authorization-submit").assertIsNotEnabled()
            onNodeWithText("O valor deve ficar entre R$ 0,01 e R$ 1.000.000,00.").assertExists()
            assertTrue(authorizations.requestCalls.isEmpty())
        }

    @Test
    fun validAmountAndTerminalSendOnceAndShowTheSituation() =
        runComposeUiTest {
            accounts()
            openDialog()
            onNodeWithTag("card-authorization-terminal-1").performClick()
            onNodeWithTag("card-authorization-amount").performTextInput("500,00")
            waitForIdle()
            onNodeWithTag("card-authorization-submit").assertIsEnabled().performClick()
            waitForIdle()
            assertEquals(1, authorizations.requestCalls.size)
            assertEquals(
                "RECEPCAO_02",
                authorizations.requestCalls
                    .single()
                    .input.terminal,
            )
            onNodeWithTag("card-authorization-situation").assertExists()
            onNodeWithText("Aguardando o terminal").assertExists()
            onNodeWithTag("card-authorization-back").performClick()
            waitForIdle()
            onNodeWithTag("card-authorization-dialog").assertDoesNotExist()
        }
}
