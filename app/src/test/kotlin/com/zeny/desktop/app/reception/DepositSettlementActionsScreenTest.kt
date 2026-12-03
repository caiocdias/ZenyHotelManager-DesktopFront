package com.zeny.desktop.app.reception

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.folio.paymentOf
import com.zeny.desktop.core.facade.RefundSuggestion
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

/** As ações TEF e a devolução sugerida na seção do acerto. */
@OptIn(ExperimentalTestApi::class)
class DepositSettlementActionsScreenTest {
    private var rig: SettlementRig? = null

    @AfterTest
    fun cleanUp() {
        rig?.cleanUp()
    }

    private fun ComposeUiTest.open(tef: Boolean = true): SettlementRig {
        lateinit var made: SettlementRig
        setContent {
            val scope = rememberCoroutineScope()
            val state =
                remember {
                    made = SettlementRig(scope, tefOnStation = tef).also { rig = it }
                    made.payments.payments = {
                        listOf(paymentOf(id = Uuid.parse(SETTLEMENT_PAYMENT), method = "PIX", refundable = "100.00"))
                    }
                    made.source.settle = {
                        settlementOf(
                            listOf(TEF_CAPTURE),
                            listOf(TEF_RELEASE),
                            listOf(RefundSuggestion(SETTLEMENT_PAYMENT, Money.parse("20.00"))),
                        )
                    }
                    made.state
                }
            ZenyTheme { CheckOutDialog(state) }
        }
        waitForIdle()
        scrollTo("settlement-settle")
        onNodeWithTag("settlement-settle").performClick()
        waitForIdle()
        return made
    }

    private fun ComposeUiTest.scrollTo(tag: String) {
        onNodeWithTag("check-out-body").performScrollToNode(hasTestTag(tag))
    }

    @Test
    fun captureOnTheTerminalShowsTheSimulatorAndTheSuggestionOpensTheRefundDialog() =
        runComposeUiTest {
            val made = open()
            scrollTo("settlement-capture-0-0")
            onNodeWithTag("settlement-capture-0-0").performClick()
            waitForIdle()
            assertEquals(1, made.cards.nsuCalls.size)
            scrollTo("tef-simulator")
            onNodeWithTag("tef-approve").performClick()
            waitForIdle()

            scrollTo("settlement-refund-0-2")
            onNodeWithTag("settlement-refund-0-2").performClick()
            waitForIdle()
            onNodeWithTag("provider-refund-dialog").assertExists()
        }

    @Test
    fun withoutTheTefTheTerminalButtonsDoNotAppearAndConcludeSaysWhy() =
        runComposeUiTest {
            open(tef = false)
            scrollTo("settlement-blocked")
            onNodeWithTag("settlement-blocked").assertExists()
            onNodeWithTag("settlement-capture-0-0").assertDoesNotExist()
            onNodeWithTag("settlement-release-0-1").assertDoesNotExist()
            onNodeWithTag("check-out-conclude").assertIsNotEnabled()
        }
}
