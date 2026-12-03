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

private const val RECEIVE = "billing.payments.receive"

private fun problem(
    code: String,
    vararg fields: String,
    status: Int = 422,
) = ApiError.Problem(status, code, null, fields.map { FieldError(it, "INVALID", "texto do campo $it") })

/** A opção "Caução no terminal" do check-in e do walk-in: visibilidade, escolhas, valor e recusas. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um teste por regra do brief
class StayDepositOptionStateTest {
    private val receipts = FakeReceiptRequestSource()
    private var changed = 0

    private fun TestScope.newState(
        permissions: Set<String> = setOf(RECEIVE),
        tef: Boolean = false,
        source: FakeReceiptRequestSource? = receipts,
    ) = StayDepositOptionState(permissions, source, tef, backgroundScope) { changed++ }

    private fun TestScope.loaded(
        terminals: List<String> = listOf("POS-1", "POS-2"),
        tef: Boolean = true,
    ): StayDepositOptionState {
        receipts.terminals = { terminals }
        return newState(tef = tef).also {
            it.load()
            runCurrent()
        }
    }

    @Test
    fun withoutPermissionItIsUnavailableAndDoesNotReadTerminals() =
        runTest {
            receipts.terminals = { listOf("POS-1") }
            val state = newState(permissions = emptySet(), tef = true)
            state.load()
            runCurrent()
            assertFalse(state.available)
            assertEquals(0, receipts.cardTerminalCalls)
        }

    @Test
    fun withoutPortUnavailableUnlessTef() =
        runTest {
            val state = newState(source = null, tef = true)
            state.load()
            runCurrent()
            assertTrue(state.available)
            assertEquals(listOf(StayDepositMode.TEF), state.modes)
            assertFalse(newState(source = null).also { it.load() }.available)
        }

    @Test
    fun noTerminalsAndNoTefIsUnavailable() =
        runTest {
            assertFalse(loaded(emptyList(), tef = false).available)
        }

    @Test
    fun readsTerminalsOnceOnly() =
        runTest {
            val state = loaded()
            state.load()
            runCurrent()
            assertEquals(1, receipts.cardTerminalCalls)
        }

    @Test
    fun failedReadCountsAsEmpty() =
        runTest {
            val failures =
                listOf<Throwable>(problem("FORBIDDEN", status = 403), problem("X", status = 503), IOException("rede"))
            for (failure in failures) {
                receipts.terminals = { throw failure }
                val withTef = newState(tef = true).also { it.load() }
                runCurrent()
                assertTrue(withTef.available)
                assertEquals(listOf(StayDepositMode.TEF), withTef.modes)
                assertEquals(emptyList(), withTef.terminals)
                val without = newState(tef = false).also { it.load() }
                runCurrent()
                assertFalse(without.available)
            }
        }

    @Test
    fun withBothModesNoneIsChosen() =
        runTest {
            val state = loaded()
            assertEquals(listOf(StayDepositMode.SMART_POS, StayDepositMode.TEF), state.modes)
            assertNull(state.mode)
            assertNull(state.terminal)
        }

    @Test
    fun singleModeAndSingleTerminalAreChosen() =
        runTest {
            val state = loaded(listOf("POS-1"), tef = false)
            assertEquals(StayDepositMode.SMART_POS, state.mode)
            assertEquals("POS-1", state.terminal)
        }

    @Test
    fun disabledHasNoInputAndIsValid() =
        runTest {
            val state = loaded()
            assertFalse(state.enabled)
            assertNull(state.input())
            assertTrue(state.valid)
        }

    @Test
    fun invalidAmountsGiveErrorAndInvalid() =
        runTest {
            val state = loaded(listOf("POS-1"), tef = false)
            state.enabled = true
            for (text in listOf("0", "-5", "0,001", "1000000,01", "")) {
                state.amount = text
                assertNotNull(state.amountError, text)
                assertFalse(state.valid, text)
                assertNull(state.input(), text)
            }
        }

    @Test
    fun validAmountBuildsTheInput() =
        runTest {
            val state = loaded(listOf("POS-1"), tef = false)
            state.enabled = true
            state.amount = "92,05"
            assertNull(state.amountError)
            assertTrue(state.valid)
            val input = assertNotNull(state.input())
            assertEquals("92.05", input.amount.toApi())
            assertEquals(StayDepositMode.SMART_POS, input.mode)
            assertEquals("POS-1", input.terminal)
        }

    @Test
    fun smartPosWithoutTerminalChosenIsInvalid() =
        runTest {
            val state = loaded()
            state.enabled = true
            state.amount = "10,00"
            state.mode = StayDepositMode.SMART_POS
            assertFalse(state.valid)
            state.terminal = "POS-2"
            assertTrue(state.valid)
            assertEquals("POS-2", state.input()?.terminal)
        }

    @Test
    fun tefInputHasNoTerminal() =
        runTest {
            val state = loaded()
            state.enabled = true
            state.amount = "10,00"
            state.terminal = "POS-2"
            state.mode = StayDepositMode.TEF
            assertNull(state.input()?.terminal)
            assertEquals(StayDepositMode.TEF, state.input()?.mode)
        }

    @Test
    fun changesNotifyTheDialog() =
        runTest {
            val state = loaded()
            val before = changed
            state.enabled = true
            state.amount = "1,00"
            state.mode = StayDepositMode.TEF
            assertEquals(before + 3, changed)
        }

    private fun TestScope.enabledState(): StayDepositOptionState =
        loaded().also {
            it.enabled = true
            it.amount = "10,00"
        }

    @Test
    fun amountFieldRefusalGoesToAmountError() =
        runTest {
            val state = enabledState()
            val refusal = problem("VALIDATION_FAILED", "deposit.amount")
            assertTrue(state.applyRejection(refusal))
            assertEquals("texto do campo deposit.amount", state.amountError)
            assertNull(state.terminalError)
            assertNull(state.depositError)
        }

    @Test
    fun terminalFieldRefusalGoesToTerminalError() =
        runTest {
            val state = enabledState()
            assertTrue(state.applyRejection(problem("VALIDATION_FAILED", "deposit.card.terminal")))
            assertEquals("texto do campo deposit.card.terminal", state.terminalError)
        }

    @Test
    fun unknownTerminalGoesToTerminalErrorAndRereadsTheList() =
        runTest {
            val state = enabledState()
            state.terminal = "POS-2"
            receipts.terminals = { listOf("POS-9") }
            val refusal = problem("CARD_TERMINAL_UNKNOWN")
            assertTrue(state.applyRejection(refusal))
            assertEquals(refusal.userMessage, state.terminalError)
            assertNull(state.terminal)
            runCurrent()
            assertEquals(2, receipts.cardTerminalCalls)
            assertEquals(listOf("POS-9"), state.terminals)
        }

    @Test
    fun otherDepositFieldsGoToDepositErrorWithTheCatalogText() =
        runTest {
            for (field in listOf("deposit", "deposit.card", "deposit.method", "deposit.expiresInMinutes")) {
                val state = enabledState()
                val refusal = problem("VALIDATION_FAILED", field)
                assertTrue(state.applyRejection(refusal), field)
                assertEquals(refusal.userMessage, state.depositError, field)
                assertNull(state.amountError, field)
                assertNull(state.terminalError, field)
            }
        }

    @Test
    fun billingRefusalWithDepositFieldGoesToDepositError() =
        runTest {
            val state = enabledState()
            val refusal = problem("PAYMENT_METHOD_NOT_ALLOWED", "deposit.method", status = 409)
            assertTrue(state.applyRejection(refusal))
            assertEquals(refusal.userMessage, state.depositError)
            assertFalse(state.depositError.orEmpty().contains("PAYMENT_METHOD_NOT_ALLOWED"))
        }

    @Test
    fun refusalWithoutDepositFieldReturnsFalseAndKeepsErrors() =
        runTest {
            val state = enabledState()
            state.applyRejection(problem("VALIDATION_FAILED", "deposit.amount"))
            assertFalse(state.applyRejection(problem("VALIDATION_FAILED", "guests[0].guestId")))
            assertFalse(state.applyRejection(problem("ROOM_NOT_AVAILABLE")))
            assertEquals("texto do campo deposit.amount", state.amountError)
        }

    @Test
    fun editingClearsTheMatchingRefusal() =
        runTest {
            val state = enabledState()
            state.applyRejection(problem("VALIDATION_FAILED", "deposit.amount"))
            state.amount = "20,00"
            assertNull(state.amountError)
        }

    @Test
    fun toStringHidesTerminalAndAmount() =
        runTest {
            val state = enabledState()
            state.terminal = "POS-1"
            assertFalse(state.toString().contains("POS-1"))
            assertFalse(state.toString().contains("10"))
        }
}
