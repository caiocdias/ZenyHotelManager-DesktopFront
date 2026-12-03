package com.zeny.desktop.app.reception

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.folio.AUTHORIZATION_ID
import com.zeny.desktop.app.folio.CAPTURE_RECEIPT_ID
import com.zeny.desktop.app.folio.FOLIO_ID
import com.zeny.desktop.app.folio.FakeCardAuthorizationSource
import com.zeny.desktop.app.folio.FakeFolioSource
import com.zeny.desktop.app.folio.FakePaymentSource
import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.folio.cardAuthorizationOf
import com.zeny.desktop.app.folio.folioOf
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.core.facade.DepositSettlementResult
import com.zeny.desktop.core.facade.SettlementCapture
import com.zeny.desktop.core.facade.SettlementFolio
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** O passo do acerto no diálogo do check-out ([DepositSettlementSection]). */
@OptIn(ExperimentalTestApi::class)
class DepositSettlementSectionTest {
    private fun ComposeUiTest.dialog(
        source: FakeCheckOutSource,
        detect: Boolean,
    ) {
        val cards =
            FakeCardAuthorizationSource().apply {
                page = { CardAuthorizationPage(listOf(cardAuthorizationOf()), null) }
            }
        setContent {
            val scope = rememberCoroutineScope()
            val state =
                remember {
                    val wiring =
                        FolioWiring(
                            FakeFolioSource().apply { byReservation = { listOf(folioOf(balance = "0.00")) } },
                            setOf("billing.folios.read", "billing.payments.receive"),
                            { null },
                            null,
                            null,
                            payments = FakePaymentSource(),
                            receipts = FakeReceiptRequestSource().takeIf { detect },
                            cardAuthorizations = cards.takeIf { detect },
                        )
                    CheckOutState(source, wiring, scope, "20000000-0000-0000-0000-0000000000e3") { _, _ -> }
                }
            ZenyTheme { CheckOutDialog(state) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.scrollTo(tag: String) {
        onNodeWithTag("check-out-body").performScrollToNode(hasTestTag(tag))
    }

    @Test
    fun withoutTheIntegratedPortsTheStepDoesNotAppear() =
        runComposeUiTest {
            dialog(FakeCheckOutSource(), detect = false)
            onNodeWithTag("settlement-warning").assertDoesNotExist()
            onNodeWithTag("check-out-conclude").assertIsEnabled()
        }

    @Test
    fun theStepWarnsSettlesAndShowsTheLines() =
        runComposeUiTest {
            val source =
                FakeCheckOutSource().apply {
                    settle = {
                        val capture =
                            SettlementCapture(AUTHORIZATION_ID, CAPTURE_RECEIPT_ID, "SMART_POS", Money.parse("300.00"))
                        DepositSettlementResult.Settled(
                            listOf(
                                SettlementFolio(
                                    FOLIO_ID.toString(),
                                    "F-0001",
                                    Money.parse("0.00"),
                                    listOf(capture),
                                    emptyList(),
                                    emptyList(),
                                    Money.parse("0.00"),
                                ),
                            ),
                            latePosted = false,
                        )
                    }
                }
            dialog(source, detect = true)
            scrollTo("settlement-warning")
            onNodeWithTag("settlement-warning").assertTextEquals(DepositSettlementText.WARNING)
            onNodeWithTag("check-out-conclude").assertIsNotEnabled()
            scrollTo("settlement-settle")
            onNodeWithTag("settlement-settle").assertTextEquals(DepositSettlementText.SETTLE).performClick()
            waitForIdle()
            assertEquals(1, source.settleCalls.size)
            scrollTo("settlement-item-0-0")
            onNodeWithTag("settlement-item-0-0")
                .assertTextEquals("Captura Smart POS de R\$ 300,00: ${DepositSettlementText.CAPTURE_SENT}")
            onNodeWithTag("check-out-conclude").assertIsNotEnabled()
        }
}
