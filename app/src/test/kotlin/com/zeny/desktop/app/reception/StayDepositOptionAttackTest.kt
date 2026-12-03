package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.StayDepositMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ATTACK_RECEIVE = "billing.payments.receive"

/** O valor digitado em pt-BR que vira o `amount` enviado, os limites e a releitura dos terminais (testador). */
@OptIn(ExperimentalCoroutinesApi::class)
class StayDepositOptionAttackTest {
    private val receipts = FakeReceiptRequestSource()

    private fun TestScope.loaded(
        terminals: List<String> = listOf("POS-1"),
        tef: Boolean = false,
    ): StayDepositOptionState {
        receipts.terminals = { terminals }
        return StayDepositOptionState(setOf(ATTACK_RECEIVE), receipts, tef, backgroundScope) {}.also {
            it.load()
            runCurrent()
            it.enabled = true
        }
    }

    private fun StayDepositOptionState.sent(typed: String): String? {
        amount = typed
        return input()?.amount?.toApi()
    }

    @Test
    fun ptBrAmountsBecomeTheApiDecimalWithTwoPlaces() =
        runTest {
            val option = loaded()
            assertEquals("1234.50", option.sent("1.234,5"))
            assertEquals("1234.56", option.sent("R$ 1.234,56"))
            assertEquals("92.05", option.sent("92,05"))
            assertEquals("1.50", option.sent("1,5"))
            assertEquals("150.00", option.sent("150"))
        }

    @Test
    fun theLimitsAreInclusiveAtOneCentAndOneMillion() =
        runTest {
            val option = loaded()
            assertEquals("0.01", option.sent("0,01"))
            assertNull(option.amountError)
            assertEquals("1000000.00", option.sent("1.000.000,00"))
            assertNull(option.amountError)
            assertTrue(option.valid)
        }

    @Test
    fun outOfRangeOrMalformedAmountsSendNothing() =
        runTest {
            val option = loaded()
            for (typed in listOf("1.000.000,01", "12,345", "-0,01", "abc", "0,00", "1000000,001")) {
                assertNull(option.sent(typed), typed)
                assertNotNull(option.amountError, typed)
                assertFalse(option.valid, typed)
            }
        }

    @Test
    fun aFieldThatOnlyStartsWithDepositIsNotADepositRefusal() =
        runTest {
            val option = loaded()
            val refusal =
                ApiError.Problem(422, "VALIDATION_FAILED", null, listOf(FieldError("depositor", "INVALID", "x")))
            assertFalse(option.applyRejection(refusal))
            assertNull(option.depositError)
        }

    @Test
    fun unknownTerminalWithTheChosenOneRemovedLeavesNoTerminalChosen() =
        runTest {
            val option = loaded(terminals = listOf("POS-1", "POS-2"))
            option.terminal = "POS-2"
            option.amount = "150,00"
            assertTrue(option.valid)
            receipts.terminals = { listOf("POS-1", "POS-3") }
            assertTrue(option.applyRejection(ApiError.Problem(422, "CARD_TERMINAL_UNKNOWN", null, emptyList())))
            runCurrent()
            assertEquals(listOf("POS-1", "POS-3"), option.terminals)
            assertNull(option.terminal)
            assertNotNull(option.terminalError)
            assertFalse(option.valid)
            assertNull(option.input())
        }

    @Test
    fun unknownTerminalWithAFailedRereadKeepsTheListAndTheError() =
        runTest {
            val option = loaded(terminals = listOf("POS-1", "POS-2"))
            option.terminal = "POS-2"
            option.amount = "150,00"
            receipts.terminals = { throw IOException("rede") }
            option.applyRejection(ApiError.Problem(422, "CARD_TERMINAL_UNKNOWN", null, emptyList()))
            runCurrent()
            assertEquals(listOf("POS-1", "POS-2"), option.terminals)
            assertTrue(option.available)
            assertNotNull(option.terminalError)
            assertNull(option.terminal)
        }

    @Test
    fun withBothModesTheTefInputCarriesNoTerminalEvenWithOneChosen() =
        runTest {
            val option = loaded(terminals = listOf("POS-1"), tef = true)
            option.amount = "150,00"
            assertNull(option.input(), "dois modos: nenhum escolhido ainda")
            option.mode = StayDepositMode.TEF
            val input = checkNotNull(option.input())
            assertEquals(StayDepositMode.TEF, input.mode)
            assertNull(input.terminal)
        }
}
