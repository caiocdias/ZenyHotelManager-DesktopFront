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
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.AreaContent
import com.zeny.desktop.app.cashier.FakeCashierSource
import com.zeny.desktop.app.shell.Area
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"

/** "Capturar" e "Liberar" na tela da conta: onde os botões aparecem e o que cada diálogo mostra. */
@OptIn(ExperimentalTestApi::class)
class CardAuthorizationActionsScreenTest {
    private val authorizations = FakeCardAuthorizationSource()

    private fun ComposeUiTest.accounts(
        vararg items: CardAuthorization,
        permissions: Set<String> = setOf(READ, RECEIVE),
    ) {
        authorizations.page = { CardAuthorizationPage(items.toList(), null) }
        val connection =
            FolioConnection(
                FakeFolioSource(),
                cashier = FakeCashierSource(),
                payments = FakePaymentSource(),
                receipts = FakeReceiptRequestSource(),
                cardAuthorizations = authorizations,
            )
        setContent { ZenyTheme { AreaContent(Area.ACCOUNTS, connection, "A", permissions) } }
        waitForIdle()
        onNodeWithText("Contas").performClick()
        waitForIdle()
        onNodeWithTag("folio-row-$FOLIO_ID").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.scrollTo(tag: String) = onNodeWithTag("folio-panel").performScrollToNode(hasTestTag(tag))

    @Test
    fun buttonsAppearOnlyOnAuthorizedRowsWithThePermission() =
        runComposeUiTest {
            accounts(cardAuthorizationOf(), cardAuthorizationOf(id = "b", status = "CAPTURED"))
            scrollTo("capture-card-authorization-0")
            onNodeWithTag("capture-card-authorization-0").assertExists()
            onNodeWithTag("release-card-authorization-0").assertExists()
            onNodeWithTag("capture-card-authorization-1").assertDoesNotExist()
            onNodeWithTag("release-card-authorization-1").assertDoesNotExist()
        }

    @Test
    fun withoutTheReceivePermissionThereAreNoButtons() =
        runComposeUiTest {
            accounts(cardAuthorizationOf(), permissions = setOf(READ))
            scrollTo("card-authorization-row-0")
            onNodeWithTag("capture-card-authorization-0").assertDoesNotExist()
            onNodeWithTag("release-card-authorization-0").assertDoesNotExist()
        }

    @Test
    fun theCaptureDialogHasOnlyTheAmountFieldPrefilledAndSendsTheTotal() =
        runComposeUiTest {
            accounts(cardAuthorizationOf())
            scrollTo("capture-card-authorization-0")
            onNodeWithTag("capture-card-authorization-0").performClick()
            waitForIdle()
            onNodeWithTag("card-authorization-capture-amount").assertExists()
            onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag("card-authorization-capture-dialog")))
                .assertCountEquals(1)
            onNodeWithTag("card-authorization-capture-submit").performClick()
            waitForIdle()
            assertEquals(
                "500.00",
                authorizations.captureCalls
                    .single()
                    .amount
                    .toApi(),
            )
        }

    @Test
    fun theReleaseDialogAsksForConfirmationWithoutATextFieldAndReleasesOnce() =
        runComposeUiTest {
            accounts(cardAuthorizationOf())
            scrollTo("release-card-authorization-0")
            onNodeWithTag("release-card-authorization-0").performClick()
            waitForIdle()
            onNodeWithText("Liberar a caução de R$ 500,00? O valor deixa de ficar retido no cartão.").assertExists()
            onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag("card-authorization-release-dialog")))
                .assertCountEquals(0)
            assertEquals(0, authorizations.releaseCalls.size)
            onNodeWithTag("card-authorization-release-submit").performClick()
            waitForIdle()
            assertEquals(1, authorizations.releaseCalls.size)
            onNodeWithTag("card-authorization-release-dialog").assertDoesNotExist()
        }
}
