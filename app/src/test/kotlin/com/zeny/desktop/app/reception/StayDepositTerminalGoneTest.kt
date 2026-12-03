package com.zeny.desktop.app.reception

import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.StayDepositMode
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GONE_RECEIVE = "billing.payments.receive"

private fun terminalUnknown() = ApiError.Problem(422, "CARD_TERMINAL_UNKNOWN", null, emptyList())

/** A recusa do terminal que esvazia a lista: a opção não some com a caixa marcada nem muda de modo sozinha. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
class StayDepositTerminalGoneTest {
    private val receipts = FakeReceiptRequestSource().apply { terminals = { listOf("POS-1") } }
    private var changes = 0

    private fun TestScope.option(tef: Boolean): StayDepositOptionState =
        StayDepositOptionState(setOf(GONE_RECEIVE), receipts, tef, backgroundScope) { changes++ }.also {
            it.load()
            runCurrent()
            it.enabled = true
            it.amount = "150,00"
        }

    private fun TestScope.removeTheTerminal(option: StayDepositOptionState) {
        receipts.terminals = { emptyList() }
        assertTrue(option.applyRejection(terminalUnknown()))
        runCurrent()
    }

    @Test
    fun smartPosOnlyStaysVisibleWithTheErrorAndCannotBeConfirmedUntilUnchecked() =
        runTest {
            val option = option(tef = false)
            assertEquals(StayDepositMode.SMART_POS, option.mode)
            removeTheTerminal(option)

            assertTrue(option.available)
            assertNotNull(option.terminalError)
            assertNull(option.mode)
            assertNull(option.input())
            assertFalse(option.valid)

            option.enabled = false
            assertTrue(option.valid)
            assertNull(option.input())
            assertNull(option.terminalError)
            assertFalse(option.available)
        }

    @Test
    fun smartPosPlusTefDoesNotSwitchToTefOnItsOwn() =
        runTest {
            val option = option(tef = true)
            assertEquals(listOf(StayDepositMode.SMART_POS, StayDepositMode.TEF), option.modes)
            option.mode = StayDepositMode.SMART_POS
            removeTheTerminal(option)

            assertEquals(listOf(StayDepositMode.TEF), option.modes)
            assertNull(option.mode)
            assertFalse(option.valid)
            assertNull(option.input())

            option.mode = StayDepositMode.TEF
            assertTrue(option.valid)
            assertEquals(StayDepositMode.TEF, option.input()?.mode)
        }

    @Test
    fun theSectionStaysWithTheErrorAndTheCheckboxToUncheck() =
        runComposeUiTest {
            val option =
                StayDepositOptionState(setOf(GONE_RECEIVE), receipts, false, kotlinx.coroutines.MainScope()) {}
            option.enabled = true
            option.amount = "150,00"
            setContent {
                remember { option }
                ZenyTheme {
                    androidx.compose.foundation.layout
                        .Column { StayDepositSection(option, false) }
                }
            }
            waitForIdle()
            // Sem load: nenhuma lista nem TEF, mas a caixa marcada mantém a seção.
            onNodeWithTag("stay-deposit-enabled").assertExists()
            onNodeWithTag("stay-deposit-none").assertExists()
            onNodeWithTag("stay-deposit-enabled").assertIsEnabled()
            onNodeWithTag("stay-deposit-enabled").performClick()
            waitForIdle()
            onNodeWithTag("stay-deposit-enabled").assertDoesNotExist()
        }

    @Test
    fun theSectionShowsTheModeChipWhenOnlyTefRemainsAndNoModeIsChosen() =
        runComposeUiTest {
            val option =
                StayDepositOptionState(setOf(GONE_RECEIVE), receipts, true, kotlinx.coroutines.MainScope()) {}
            option.enabled = true
            option.mode = StayDepositMode.SMART_POS
            setContent {
                ZenyTheme {
                    androidx.compose.foundation.layout
                        .Column { StayDepositSection(option, false) }
                }
            }
            waitForIdle()
            onNodeWithTag("stay-deposit-mode-${StayDepositMode.TEF}").assertExists()
        }
}
