package com.zeny.desktop.app.folio

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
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
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

private const val READ = "billing.folios.read"
private const val REFUND = "billing.payments.refund"

/** A seção "Pedidos de devolução" da conta: ausente sem pedidos, a lista e "Alocar" só no `UNALLOCATED`. */
@OptIn(ExperimentalTestApi::class)
class RefundRequestsScreenTest {
    private fun ComposeUiTest.accounts(
        refunds: RefundRequestSource?,
        permissions: Set<String>,
        folios: FakeFolioSource = FakeFolioSource(),
    ) {
        val connection =
            FolioConnection(
                folios,
                cashier = FakeCashierSource(),
                payments = FakePaymentSource(),
                refunds = refunds,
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

    private fun sourceWith(vararg rows: RefundRequest) = FakeRefundRequestSource().apply { list = { rows.toList() } }

    @Test
    fun noRequestsMeansNoSection() =
        runComposeUiTest {
            accounts(sourceWith(), setOf(READ, REFUND))

            onNodeWithTag("refund-requests").assertDoesNotExist()
            onNodeWithText("Pedidos de devolução").assertDoesNotExist()
        }

    @Test
    fun sectionNeedsThePort() =
        runComposeUiTest {
            accounts(null, setOf(READ, REFUND))
            onNodeWithTag("refund-requests").assertDoesNotExist()
        }

    @Test
    fun rowsShowAmountMethodStatusAndPortugueseFailure() =
        runComposeUiTest {
            accounts(
                sourceWith(
                    refundRequestOf(id = "a", status = "AWAITING_REFUND"),
                    refundRequestOf(id = "b", status = "FAILED", failureCode = "CODIGO_QUE_NAO_EXISTE"),
                ),
                setOf(READ, REFUND),
            )

            onNodeWithTag("refund-requests").assertExists()
            onAllNodesWithText("Valor: R$ 40,00").assertCountEquals(2)
            onAllNodesWithText("Forma: Pix").assertCountEquals(2)
            onNodeWithText("Situação: Aguardando o provedor").assertExists()
            onNodeWithText("Situação: Recusada pelo provedor").assertExists()
            onNodeWithText("Motivo da recusa: O provedor recusou a devolução.").assertExists()
            onNodeWithText("CODIGO_QUE_NAO_EXISTE", substring = true).assertDoesNotExist()
        }

    @Test
    fun allocateShowsOnlyOnUnallocatedWithPermissionAndRereadsTheAccount() =
        runComposeUiTest {
            val folios = FakeFolioSource()
            val refunds =
                sourceWith(
                    refundRequestOf(id = "a", status = "AWAITING_REFUND"),
                    refundRequestOf(id = "b", status = "UNALLOCATED"),
                )
            accounts(refunds, setOf(READ, REFUND), folios)
            val before = folios.folioCalls.size

            onNodeWithTag("refund-allocate-0").assertDoesNotExist()
            click("refund-allocate-1")

            assertEquals(listOf("b"), refunds.allocateCalls.map { it.first })
            assertEquals(before + 1, folios.folioCalls.size)
        }

    @Test
    fun noAllocateWithoutRefundPermission() =
        runComposeUiTest {
            accounts(sourceWith(refundRequestOf(status = "UNALLOCATED")), setOf(READ))

            onNodeWithTag("refund-request-row-0").assertExists()
            onNodeWithTag("refund-allocate-0").assertDoesNotExist()
        }

    @Test
    fun awaitingAndUnallocatedNeverRereadTheAccount() =
        runComposeUiTest {
            val folios = FakeFolioSource()
            val refunds = sourceWith(refundRequestOf(id = "a", status = "UNALLOCATED"))
            accounts(refunds, setOf(READ, REFUND), folios)
            val before = folios.folioCalls.size

            refunds.allocate = { _, _ -> throw ApiError.Problem(422, "CASHIER_SHIFT_REQUIRED", null, emptyList()) }
            click("refund-allocate-0")

            onNodeWithTag("refund-allocate-message").assertTextEquals("É preciso um turno de caixa aberto.")
            assertEquals(before, folios.folioCalls.size)
        }

    @Test
    fun listFailureKeepsTheAccountAndShowsTheWarning() =
        runComposeUiTest {
            val refunds =
                FakeRefundRequestSource().apply { list = { throw ApiError.Network(java.io.IOException("x")) } }
            accounts(refunds, setOf(READ, REFUND))

            onNodeWithTag("refund-requests-error").assertTextEquals("Não foi possível ler os pedidos de devolução.")
            onNodeWithTag("folio-balance").assertExists()
        }
}
