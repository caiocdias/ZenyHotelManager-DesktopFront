package com.zeny.desktop.app.folio

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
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
import java.io.IOException
import kotlin.test.Test

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"

/** A seção "Cauções integradas" da conta: quando aparece e o que cada linha mostra. */
@OptIn(ExperimentalTestApi::class)
class CardAuthorizationSectionTest {
    private fun ComposeUiTest.accounts(
        authorizations: CardAuthorizationSource?,
        terminals: List<String> = emptyList(),
    ) {
        val receipts = FakeReceiptRequestSource().apply { this.terminals = { terminals } }
        val connection =
            FolioConnection(
                FakeFolioSource(),
                cashier = FakeCashierSource(),
                payments = FakePaymentSource(),
                receipts = receipts,
                cardAuthorizations = authorizations,
            )
        setContent { ZenyTheme { AreaContent(Area.ACCOUNTS, connection, "A", setOf(READ, RECEIVE)) } }
        waitForIdle()
        onNodeWithText("Contas").performClick()
        waitForIdle()
        onNodeWithTag("folio-row-$FOLIO_ID").performClick()
        waitForIdle()
    }

    private fun sourceWith(vararg items: CardAuthorization) =
        FakeCardAuthorizationSource().apply { page = { CardAuthorizationPage(items.toList(), null) } }

    private fun ComposeUiTest.scrollTo(tag: String) = onNodeWithTag("folio-panel").performScrollToNode(hasTestTag(tag))

    @Test
    fun noPortNoSection() =
        runComposeUiTest {
            accounts(null, listOf("RECEPCAO_01"))
            onNodeWithTag("card-authorizations").assertDoesNotExist()
        }

    @Test
    fun emptyListWithoutTerminalShowsNothing() =
        runComposeUiTest {
            accounts(sourceWith())
            onNodeWithTag("card-authorizations").assertDoesNotExist()
            onNodeWithText("Nenhuma caução integrada nesta conta.").assertDoesNotExist()
        }

    @Test
    fun emptyListWithTerminalShowsTitleAndEmptyState() =
        runComposeUiTest {
            accounts(sourceWith(), listOf("RECEPCAO_01"))
            scrollTo("card-authorizations")
            onNodeWithText("Cauções integradas").assertExists()
            onNodeWithText("Nenhuma caução integrada nesta conta.").assertExists()
        }

    @Test
    fun aSmartPosRowShowsEveryField() =
        runComposeUiTest {
            val item =
                cardAuthorizationOf(
                    status = "PENDING",
                    requestStatus = "SENT",
                    held = true,
                    capturedAmount = "0.00",
                )
            val authorized =
                cardAuthorizationOf(
                    id = "b",
                    mode = "TEF",
                    brand = "MASTER",
                    last4 = "1111",
                    terminal = "BAR_02",
                    amount = "700.00",
                    capturedAmount = "300.00",
                    releasedAmount = "200.00",
                    status = "CAPTURED",
                )
            accounts(sourceWith(item, authorized), listOf("RECEPCAO_01"))
            scrollTo("card-authorization-row-0")
            onAllNodesWithText("Smart POS")[0].assertExists()
            onNodeWithText("Situação: Aguardando o terminal").assertExists()
            onNodeWithText("Valor: R$ 500,00").assertExists()
            onNodeWithText("Cartão: VISA final 4242").assertExists()
            onNodeWithText("Terminal: RECEPCAO_01").assertExists()
            onNodeWithText("Conclua no terminal.").assertExists()
            onNodeWithText("Segura à espera da conciliação: não peça outra caução neste cartão.").assertExists()
            scrollTo("card-authorization-row-1")
            onNodeWithText("Situação: Capturada").assertExists()
            onNodeWithText("Capturado: R$ 300,00").assertExists()
            onNodeWithText("Liberado: R$ 200,00").assertExists()
            onNodeWithText("Valor: R$ 700,00").assertExists()
        }

    @Test
    fun missingCardTerminalAndValidityShowADash() =
        runComposeUiTest {
            val item =
                cardAuthorizationOf(mode = "TEF", brand = null, last4 = null, terminal = null, validUntil = null)
            accounts(sourceWith(item))
            scrollTo("card-authorization-row-0")
            onNodeWithText("Cartão: —").assertExists()
            onNodeWithText("Terminal: —").assertExists()
            onNodeWithText("Validade: —").assertExists()
            onNodeWithText("TEF").assertExists()
        }

    @Test
    fun anUnknownModeAndStatusStillShow() =
        runComposeUiTest {
            accounts(sourceWith(cardAuthorizationOf(mode = "NOVO", status = "NOVA")))
            scrollTo("card-authorization-row-0")
            onNodeWithText("Outro terminal").assertExists()
            onNodeWithText("Situação: Situação não reconhecida").assertExists()
        }

    @Test
    fun aFailedReadWithTheActionShowsTheErrorAndRetries() =
        runComposeUiTest {
            var failures = 1
            val source =
                FakeCardAuthorizationSource().apply {
                    page = {
                        if (failures-- > 0) throw IOException("sem rede")
                        CardAuthorizationPage(listOf(cardAuthorizationOf()), null)
                    }
                }
            accounts(source, listOf("RECEPCAO_01"))
            scrollTo("card-authorizations-error")
            onNodeWithText("Não foi possível ler as cauções integradas.").assertExists()
            scrollTo("card-authorizations-retry")
            onNodeWithTag("card-authorizations-retry").performClick()
            waitForIdle()
            onNodeWithTag("card-authorizations-error").assertDoesNotExist()
            scrollTo("card-authorization-row-0")
            onNodeWithTag("card-authorization-row-0").assertExists()
        }

    @Test
    fun aFailedReadWithoutTheActionHidesTheSection() =
        runComposeUiTest {
            val source = FakeCardAuthorizationSource().apply { page = { throw IOException("sem rede") } }
            accounts(source)
            onNodeWithTag("card-authorizations").assertDoesNotExist()
            onNodeWithTag("card-authorizations-error").assertDoesNotExist()
            onNodeWithTag("folio-panel").assertExists()
        }
}
