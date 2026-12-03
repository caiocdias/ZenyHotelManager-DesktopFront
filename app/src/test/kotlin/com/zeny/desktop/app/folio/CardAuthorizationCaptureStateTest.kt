package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.facade.ReceiptRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val POLL = 5_000L

private fun problem(
    code: String,
    status: Int = 422,
) = ApiError.Problem(status, code, null, emptyList())

/** O diálogo "Capturar": valor, intenção, recusas por código, acompanhamento do pedido de recebimento e fechamento. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um teste por regra do brief
class CardAuthorizationCaptureStateTest {
    private var captured = 0
    private var recorded = 0
    private var refused = 0
    private var folioClosed = 0
    private var shiftOpened = 0
    private val receipts = FakeReceiptRequestSource()
    private val source = FakeCardAuthorizationSource()

    private fun TestScope.newState(withShift: Boolean = true) =
        CardAuthorizationCaptureState(
            source,
            receipts,
            backgroundScope,
            FOLIO_ID.toString(),
            cardAuthorizationOf(amount = "500.00"),
            if (withShift) ({ shiftOpened++ }) else null,
            { captured++ },
            { recorded++ },
            { refused++ },
            { folioClosed++ },
        )

    private fun TestScope.sent(amount: String? = null): CardAuthorizationCaptureState =
        newState().also {
            if (amount != null) it.amount = amount
            it.confirm()
            runCurrent()
        }

    @Test
    fun theAmountStartsWithTheAuthorizedValueAndSendsTotalByDefault() =
        runTest {
            val state = newState()
            assertEquals("R$ 500,00", state.amount)
            assertTrue(state.canConfirm)
            state.confirm()
            runCurrent()
            val call = source.captureCalls.single()
            assertEquals(AUTHORIZATION_ID, call.id)
            assertEquals("500.00", call.amount.toApi())
            assertTrue(state.requested)
            assertEquals(1, captured)
        }

    @Test
    fun partialCaptureSendsTheTypedAmount() =
        runTest {
            sent("300,05")
            assertEquals(
                "300.05",
                source.captureCalls
                    .single()
                    .amount
                    .toApi(),
            )
        }

    @Test
    fun hostileAmountsDisableTheSendAndCallNothing() =
        runTest {
            listOf("0,001", "-5", "0", "0,00", "1000000,01", "   ", "", "abc", "92.05", "1,2,3").forEach { text ->
                val state = newState()
                state.amount = text
                assertFalse(state.canConfirm, "[$text] não pode enviar")
                state.confirm()
                runCurrent()
                if (text.isNotBlank()) assertNotNull(state.amountError, "[$text] erro no campo")
            }
            assertTrue(source.captureCalls.isEmpty())
            listOf("92,05", "1.000,50", "0,01", "1.000.000,00").forEach {
                val state = newState()
                state.amount = it
                assertTrue(state.canConfirm, "[$it] vale")
            }
        }

    @Test
    fun doubleClickCapturesOnce() =
        runTest {
            val late = LateAnswer<ReceiptRequest>()
            source.capture = { _, _, _ -> late.await() }
            val state = newState()
            state.confirm()
            state.confirm()
            runCurrent()
            late.answer(cardRequestOf())
            runCurrent()
            state.confirm()
            runCurrent()
            assertEquals(1, source.captureCalls.size)
        }

    @Test
    fun repetitionAfterNetworkErrorReusesTheKeyAndAnEditAfterARefusalUsesAnother() =
        runTest {
            var failures = 1
            source.capture = { _, _, _ ->
                if (failures-- > 0) throw ApiError.Network(IOException("sem rede"))
                cardRequestOf()
            }
            val state = newState()
            state.amount = "100,00"
            state.confirm()
            runCurrent()
            assertTrue(state.unconfirmed)
            state.amount = "99,00"
            assertEquals("100,00", state.amount, "travado, a edição não entra")
            state.confirm()
            runCurrent()
            assertEquals(2, source.captureCalls.size)
            assertEquals(source.captureCalls[0].intent.key, source.captureCalls[1].intent.key)

            source.capture = { _, _, _ -> throw problem("CARD_CAPTURE_EXCEEDS_AUTHORIZED") }
            val other = newState()
            other.amount = "100,00"
            other.confirm()
            runCurrent()
            other.amount = "90,00"
            other.confirm()
            runCurrent()
            val keys = source.captureCalls.drop(2).map { it.intent.key }
            assertEquals(2, keys.toSet().size)
        }

    @Test
    fun exceedingTheAuthorizedValueGoesToTheAmountFieldAndRereadsTheSection() =
        runTest {
            source.capture = { _, _, _ -> throw problem("CARD_CAPTURE_EXCEEDS_AUTHORIZED") }
            val state = sent("600,00")
            assertFalse(state.requested)
            assertEquals(
                ErrorCatalog.userMessage(422, "CARD_CAPTURE_EXCEEDS_AUTHORIZED", null),
                state.amountError,
            )
            assertNull(state.message)
            assertEquals(1, refused)
            assertEquals(0, captured)
        }

    @Test
    fun otherRefusalsShowTheCatalogMessageRereadTheSectionAndFollowNoRequest() =
        runTest {
            listOf(
                "CARD_AUTHORIZATION_EXPIRED" to 422,
                "CARD_AUTHORIZATION_NOT_ACTIVE" to 409,
                "CARD_CAPTURE_IN_PROGRESS" to 409,
                "CARD_RELEASE_IN_PROGRESS" to 409,
                "FOLIO_CLOSED" to 409,
                "PAYMENT_CARD_PROVIDER_NOT_CONFIGURED" to 422,
                "CARD_AUTHORIZATION_REQUEST_NOT_FOUND" to 404,
            ).forEach { (code, status) ->
                refused = 0
                source.capture = { _, _, _ -> throw problem(code, status) }
                val state = sent()
                assertFalse(state.requested, code)
                assertEquals(ErrorCatalog.userMessage(status, code, null), state.message, code)
                assertEquals(1, refused, code)
                advanceTimeBy(POLL * 3)
                assertTrue(receipts.getCalls.isEmpty(), "$code não acompanha pedido")
            }
            assertEquals(1, folioClosed, "só FOLIO_CLOSED avisa a conta")
            refused = 0
            source.capture = { _, _, _ -> throw problem("CODIGO_NOVO", 422) }
            sent()
            assertEquals(1, refused, "toda recusa definitiva relê a seção")
        }

    @Test
    fun shiftRequiredOffersTheShortcut() =
        runTest {
            source.capture = { _, _, _ -> throw problem("CASHIER_SHIFT_REQUIRED", 409) }
            val state = sent()
            assertTrue(state.offersOpenShift)
            state.openShiftAndClose()
            assertEquals(1, shiftOpened)
            val noShortcut = newState(withShift = false)
            noShortcut.confirm()
            runCurrent()
            assertFalse(noShortcut.offersOpenShift)
            noShortcut.openShiftAndClose()
            assertEquals(1, shiftOpened)
        }

    @Test
    fun afterTheCreationItFollowsTheReceiptRequestEvery5SecondsUntilRecorded() =
        runTest {
            var reads = 0
            receipts.get = { id ->
                reads++
                val status = if (reads < 3) "AWAITING_PAYMENT" else "RECORDED"
                cardRequestOf(id = id, status = status, requestStatus = "SENT")
            }
            val state = sent()
            assertEquals(0, receipts.getCalls.size)
            advanceTimeBy(POLL + 1)
            assertEquals(CAPTURE_RECEIPT_ID, receipts.getCalls.single())
            assertTrue(state.situationText.orEmpty().startsWith("Aguardando a venda no terminal"))
            assertEquals(0, recorded)
            advanceTimeBy(POLL)
            advanceTimeBy(POLL)
            assertEquals("Pagamento registrado na conta.", state.situationText)
            assertEquals(1, recorded)
            val calls = receipts.getCalls.size
            advanceTimeBy(POLL * 4)
            assertEquals(calls, receipts.getCalls.size, "para no pagamento registrado")
            assertEquals(1, recorded)
        }

    @Test
    fun theFollowStopsWhenTheRequestLeavesAwaitingPaymentAndNeverThrowsOnUnknownStatus() =
        runTest {
            listOf("UNALLOCATED", "ALIEN").forEach { status ->
                receipts.getCalls.clear()
                receipts.get = { id -> cardRequestOf(id = id, status = status) }
                sent()
                advanceTimeBy(POLL * 5)
                assertEquals(1, receipts.getCalls.size, status)
            }
        }

    @Test
    fun aFailedReadOnlyWarnsAndTriesAgain() =
        runTest {
            var n = 0
            receipts.get = { id ->
                if (n++ == 0) throw ApiError.Network(IOException("sem rede"))
                cardRequestOf(id = id, status = "RECORDED")
            }
            val state = sent()
            advanceTimeBy(POLL + 1)
            assertNotNull(state.pollWarning)
            advanceTimeBy(POLL)
            assertNull(state.pollWarning)
            assertEquals(1, recorded)
        }

    @Test
    fun closingStopsTheFollowAndDiscardsALateAnswerAndNeverRepeatsTheWrite() =
        runTest {
            val late = LateAnswer<ReceiptRequest>()
            receipts.get = { late.await() }
            val state = sent()
            advanceTimeBy(POLL + 1)
            assertTrue(late.asked)
            state.close()
            late.answer(cardRequestOf(status = "RECORDED"))
            advanceTimeBy(POLL * 4)
            runCurrent()
            assertEquals(0, recorded)
            assertEquals(1, receipts.getCalls.size)
            state.confirm()
            runCurrent()
            assertEquals(1, source.captureCalls.size)
            assertFalse(state.requested)
        }

    @Test
    fun toStringHidesTerminalBrandAndLast4() =
        runTest {
            val text = sent().toString()
            listOf("RECEPCAO_01", "VISA", "4242").forEach { assertFalse(text.contains(it), it) }
        }
}
