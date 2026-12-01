package com.zeny.desktop.app.folio

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.AreaContent
import com.zeny.desktop.app.cashier.FakeCashierSource
import com.zeny.desktop.app.shell.Area
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestPage
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"

/** A seção "Pedidos de recebimento" da conta (Pix e cartão): a lista, o filtro, "Carregar mais" e "Alocar". */
@OptIn(ExperimentalTestApi::class)
class ReceiptRequestsScreenTest {
    private fun ComposeUiTest.accounts(
        receipts: ReceiptRequestSource?,
        permissions: Set<String>,
        folios: FolioSource = FakeFolioSource(),
        account: FolioAccountSource? = null,
    ) {
        val connection =
            FolioConnection(
                folios,
                cashier = FakeCashierSource(),
                payments = FakePaymentSource(),
                receipts = receipts,
                account = account,
            )
        setContent { ZenyTheme { AreaContent(Area.ACCOUNTS, connection, "A", permissions) } }
        waitForIdle()
        onNodeWithText("Contas").performClick()
        waitForIdle()
        onNodeWithTag("folio-row-$FOLIO_ID").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag("folio-panel").performScrollToNode(hasTestTag(tag))
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun sourceWith(vararg ids: Pair<String, String>) =
        FakeReceiptRequestSource().apply {
            page = { _, _ ->
                ReceiptRequestPage(ids.map { (id, status) -> receiptRequestOf(id = id, status = status) }, null)
            }
        }

    @Test
    fun sectionNeedsReadPermissionAndThePort() {
        runComposeUiTest {
            accounts(null, setOf(READ, RECEIVE))
            onNodeWithTag("pix-requests").assertDoesNotExist()
        }
        runComposeUiTest {
            accounts(sourceWith(), setOf(READ))
            onNodeWithTag("pix-requests").assertExists()
        }
    }

    @Test
    fun listShowsRowsWithoutCopyAndPaste() =
        runComposeUiTest {
            accounts(sourceWith("a" to "AWAITING_PAYMENT", "b" to "UNALLOCATED"), setOf(READ))

            onNodeWithTag("pix-request-row-0").assertExists()
            onNodeWithText("Situação: Aguardando pagamento").assertExists()
            onNodeWithText("Situação: A alocar").assertExists()
            onNodeWithText(PIX_COPY_AND_PASTE, substring = true).assertDoesNotExist()
        }

    @Test
    fun firstPageFailureOffersRetry() =
        runComposeUiTest {
            var failures = 1
            val receipts =
                FakeReceiptRequestSource().apply {
                    page = { _, _ ->
                        if (failures-- > 0) throw ApiError.Network(java.io.IOException("sem rede"))
                        ReceiptRequestPage(listOf(receiptRequestOf(id = "a")), null)
                    }
                }
            accounts(receipts, setOf(READ))
            onNodeWithTag("pix-requests-error").assertExists()
            onNodeWithTag("pix-request-row-0").assertDoesNotExist()

            click("pix-requests-retry")

            onNodeWithTag("pix-requests-error").assertDoesNotExist()
            onNodeWithTag("pix-request-row-0").assertExists()
        }

    @Test
    fun filterAsksTheServerForTheStatus() =
        runComposeUiTest {
            val seen = mutableListOf<String?>()
            val receipts =
                FakeReceiptRequestSource().apply {
                    page =
                        { s, _ ->
                            seen += s?.name
                            ReceiptRequestPage(emptyList(), null)
                        }
                }
            accounts(receipts, setOf(READ))

            click("pix-filter-UNALLOCATED")

            assertEquals(listOf(null, "UNALLOCATED"), seen.takeLast(2))
        }

    @Test
    fun allocateShowsOnlyOnUnallocatedWithPermissionAndRereads() =
        runComposeUiTest {
            val receipts = sourceWith("a" to "AWAITING_PAYMENT", "b" to "UNALLOCATED")
            accounts(receipts, setOf(READ, RECEIVE))

            onNodeWithTag("pix-allocate-0").assertDoesNotExist()
            click("pix-allocate-1")

            assertEquals(listOf("b"), receipts.allocateCalls.map { it.first })
        }

    @Test
    fun noAllocateWithoutReceivePermission() =
        runComposeUiTest {
            accounts(sourceWith("b" to "UNALLOCATED"), setOf(READ))
            onNodeWithTag("pix-allocate-0").assertDoesNotExist()
        }

    @Test
    fun folioClosedPointsToReopenAccount() =
        runComposeUiTest {
            val receipts = sourceWith("b" to "UNALLOCATED")
            receipts.allocate = { _, _ -> throw ApiError.Problem(422, "FOLIO_CLOSED", null, emptyList()) }
            val folios = FakeFolioSource()
            accounts(receipts, setOf(READ, RECEIVE, "billing.folios.manage"), folios, FakeFolioAccountSource())
            folios.folio = { folioOf(status = com.zeny.desktop.sdk.model.FolioResponse.Status.CLOSED) }

            click("pix-allocate-0")

            onNodeWithText("A conta está encerrada. Reabra a conta (Reabrir conta) e aloque de novo.").assertExists()
            onNodeWithTag("folio-reopen").assertExists()
        }

    private fun cardSource(request: ReceiptRequest) =
        FakeReceiptRequestSource().apply { page = { _, _ -> ReceiptRequestPage(listOf(request), null) } }

    @Test
    fun sectionIsTitledPedidosDeRecebimento() =
        runComposeUiTest {
            accounts(sourceWith(), setOf(READ))
            onNodeWithTag("pix-requests").assertTextEquals("Pedidos de recebimento")
        }

    @Test
    fun cardRowShowsMethodTerminalAndCardChargeStatus() =
        runComposeUiTest {
            accounts(cardSource(cardRequestOf(chargeStatus = "FAILED")), setOf(READ))

            onNodeWithText("Forma: Cartão de crédito").assertExists()
            onNodeWithText("Terminal: RECEPCAO_01").assertExists()
            onNodeWithText("Cobrança: Recusada").assertExists()
            onNodeWithText("ADQUIRENTE_X", substring = true).assertDoesNotExist()
        }

    @Test
    fun debitAndUnknownMethodsAndStatusesDoNotBreakTheRow() =
        runComposeUiTest {
            accounts(
                cardSource(cardRequestOf(method = "DEBIT_CARD", chargeStatus = "NOVA", terminalId = null)),
                setOf(READ),
            )
            onNodeWithText("Forma: Cartão de débito").assertExists()
            onNodeWithText("Cobrança: Outro (NOVA)").assertExists()
            onNodeWithText("Terminal:", substring = true).assertDoesNotExist()
        }

    @Test
    fun unknownMethodShowsOutro() =
        runComposeUiTest {
            accounts(cardSource(cardRequestOf(method = "QUANTUM")), setOf(READ))
            onNodeWithText("Forma: Outro (QUANTUM)").assertExists()
        }

    @Test
    fun pixRowKeepsTheSameLinesPlusTheMethod() =
        runComposeUiTest {
            accounts(sourceWith("a" to "AWAITING_PAYMENT"), setOf(READ))
            onNodeWithText("Forma: Pix").assertExists()
            onNodeWithText("Cobrança: Pendente").assertExists()
            onNodeWithText("Terminal:", substring = true).assertDoesNotExist()
        }

    @Test
    fun allocateShowsOnAnUnallocatedCardRequestAndUsesTheSameRule() =
        runComposeUiTest {
            val receipts = cardSource(cardRequestOf(id = "c", status = "UNALLOCATED", chargeStatus = "SUCCEEDED"))
            accounts(receipts, setOf(READ, RECEIVE))

            click("pix-allocate-0")

            assertEquals(listOf("c"), receipts.allocateCalls.map { it.first })
        }

    @Test
    fun noAllocateOnAwaitingCardRequest() =
        runComposeUiTest {
            accounts(cardSource(cardRequestOf(status = "AWAITING_PAYMENT")), setOf(READ, RECEIVE))
            onNodeWithTag("pix-allocate-0").assertDoesNotExist()
        }
}
