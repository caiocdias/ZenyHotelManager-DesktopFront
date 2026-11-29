package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestProblem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"
private const val NOT_CONFIGURED_TEXT = "O Pix não está configurado para este hotel."
private const val SHIFT_TEXT = "É preciso um turno de caixa aberto."
private const val PENDING_TEXT =
    "O provedor ainda não devolveu o copia e cola. A tela confere de novo em instantes."
private const val HELD_TEXT = "O pagamento está em conferência: o valor já chegou e aguarda a conciliação."
private const val COPIED_TEXT = "O copia e cola foi para a área de transferência."
private const val CONFIRMED_TEXT = "Pagamento confirmado pelo provedor; registrando na conta…"
private const val POLL = 5_000L

private fun problem(code: String) = ApiError.Problem(422, code, null, emptyList())

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um teste por regra do brief
class PixRequestStateTest {
    private var recorded = 0
    private var folioClosed = 0

    private fun TestScope.newState(
        source: FakeReceiptRequestSource,
        openShift: (() -> Unit)? = null,
    ) = PixRequestState(
        source,
        backgroundScope,
        FOLIO_ID.toString(),
        openShift,
        { ZoneId.of("America/Sao_Paulo") },
        { recorded++ },
        { folioClosed++ },
    )

    /** O pedido feito com o valor digitado, já respondido pelo falso. */
    private fun TestScope.requested(
        source: FakeReceiptRequestSource,
        amount: String = "150,00",
    ): PixRequestState =
        newState(source).also {
            it.amount = amount
            it.confirm()
            runCurrent()
        }

    @Test
    fun pixNotConfiguredShowsPortugueseAndLeavesTheFolio() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> throw problem("PAYMENT_PIX_NOT_CONFIGURED") }
            val state = requested(source)

            assertEquals(NOT_CONFIGURED_TEXT, state.message)
            assertFalse(state.requested)
            assertEquals(0, recorded)
            assertEquals(0, folioClosed)
            assertFalse(state.message.orEmpty().contains("PAYMENT_PIX_NOT_CONFIGURED"))
        }

    @Test
    fun requestShowsCopyAndPasteAndExpiry() =
        runTest {
            val source = FakeReceiptRequestSource()
            val state = newState(source)
            state.amount = "150,00"
            state.deposit = true
            state.expiresInMinutes = "45"
            state.confirm()
            runCurrent()

            val call = source.requestCalls.single()
            assertEquals("150.00", call.input.amount.toApi())
            assertTrue(call.input.deposit)
            assertEquals(45, call.input.expiresInMinutes)
            assertTrue(state.requested)
            assertEquals(PIX_COPY_AND_PASTE, state.copyAndPaste)
            assertEquals("29/11/2026 12:30", state.expiresAtText)
            assertEquals("Aguardando pagamento", state.statusText)
            assertEquals("Pendente", state.chargeText)
            assertNull(state.warning)
        }

    @Test
    fun defaultExpiryIsThirtyAndSentExplicitly() =
        runTest {
            val source = FakeReceiptRequestSource()
            val state = requested(source)
            assertEquals("30", state.expiresInMinutes)
            assertEquals(
                30,
                source.requestCalls
                    .single()
                    .input.expiresInMinutes,
            )
        }

    @Test
    fun invalidAmountOrExpiryIsRefusedBeforeNetwork() =
        runTest {
            val source = FakeReceiptRequestSource()
            val state = newState(source)
            state.amount = "0,00"
            state.confirm()
            runCurrent()
            assertNotNull(state.errors[ReceiptRequestProblem.AMOUNT])
            state.amount = "1.000.000,01"
            state.confirm()
            runCurrent()
            assertNotNull(state.errors[ReceiptRequestProblem.AMOUNT])
            state.amount = "10,00"
            state.expiresInMinutes = "0"
            state.confirm()
            runCurrent()
            assertNotNull(state.errors[ReceiptRequestProblem.EXPIRY])
            state.expiresInMinutes = "10081"
            state.confirm()
            runCurrent()
            state.expiresInMinutes = "abc"
            state.confirm()
            runCurrent()
            assertTrue(source.requestCalls.isEmpty())
        }

    @Test
    fun pendingWithoutCopyAndPasteWarnsAndRereads() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> receiptRequestOf(copyAndPaste = null) }
            val state = requested(source)

            assertNull(state.copyAndPaste)
            assertEquals(PENDING_TEXT, state.warning)
            assertTrue(source.getCalls.isEmpty())

            source.get = { receiptRequestOf() }
            advanceTimeBy(POLL + 1)
            runCurrent()

            assertEquals(1, source.getCalls.size)
            assertEquals(PIX_COPY_AND_PASTE, state.copyAndPaste)
            assertNull(state.warning)
        }

    @Test
    fun heldHidesCopyAndPasteAndExplains() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> receiptRequestOf(held = true) }
            val state = requested(source)

            assertTrue(state.requested)
            assertNull(state.copyAndPaste)
            assertEquals(HELD_TEXT, state.warning)
        }

    @Test
    fun shiftRequiredOffersOpenShift() =
        runTest {
            var opened = 0
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> throw problem("CASHIER_SHIFT_REQUIRED") }
            val state = newState(source) { opened++ }
            state.amount = "10,00"
            state.confirm()
            runCurrent()

            assertEquals(SHIFT_TEXT, state.message)
            assertTrue(state.offersOpenShift)
            state.openShiftAndClose()
            assertEquals(1, opened)
        }

    @Test
    fun shiftRequiredWithoutShortcutOffersNothing() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> throw problem("CASHIER_SHIFT_REQUIRED") }
            val state = requested(source)
            assertEquals(SHIFT_TEXT, state.message)
            assertFalse(state.offersOpenShift)
        }

    @Test
    fun folioClosedRereadsTheFolio() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> throw problem("FOLIO_CLOSED") }
            val state = requested(source)

            assertEquals(1, folioClosed)
            assertNotNull(state.message)
            assertFalse(state.requested)
        }

    @Test
    fun paymentInvalidShowsOnTheAmountField() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> throw problem("PAYMENT_INVALID") }
            val state = requested(source)
            assertNotNull(state.errors[ReceiptRequestProblem.AMOUNT])
        }

    @Test
    fun pollingStopsOnCloseAndOnFinalStates() =
        runTest {
            val source = FakeReceiptRequestSource()
            val open = requested(source)
            advanceTimeBy(POLL + 1)
            advanceTimeBy(POLL)
            assertEquals(2, source.getCalls.size)
            open.close()
            advanceTimeBy(POLL * 4)
            assertEquals(2, source.getCalls.size, "fechado, não relê")

            listOf(
                receiptRequestOf(chargeStatus = "FAILED"),
                receiptRequestOf(chargeStatus = "EXPIRED"),
                receiptRequestOf(status = "RECORDED"),
                receiptRequestOf(status = "UNALLOCATED"),
            ).forEach { final ->
                val other = FakeReceiptRequestSource().apply { get = { final } }
                requested(other)
                advanceTimeBy(POLL + 1)
                val reads = other.getCalls.size
                assertEquals(1, reads, "uma leitura chega ao estado final")
                advanceTimeBy(POLL * 4)
                assertEquals(reads, other.getCalls.size, "o estado final não relê")
            }
        }

    @Test
    fun succeededKeepsPollingUntilRecorded() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.get = { receiptRequestOf(chargeStatus = "SUCCEEDED", copyAndPaste = null) }
            val state = requested(source)

            advanceTimeBy(POLL + 1)
            assertEquals(CONFIRMED_TEXT, state.warning)
            advanceTimeBy(POLL * 2)
            assertEquals(3, source.getCalls.size, "cobrança paga com o pedido aguardando continua relendo")
            assertEquals(0, recorded)

            source.get = { receiptRequestOf(chargeStatus = "SUCCEEDED", status = "RECORDED", copyAndPaste = null) }
            advanceTimeBy(POLL)
            assertEquals(4, source.getCalls.size)
            assertEquals(1, recorded)
            advanceTimeBy(POLL * 4)
            assertEquals(4, source.getCalls.size, "registrado, para")
            assertNull(state.warning)
        }

    @Test
    fun finalStateInTheRequestAnswerNeverPolls() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> receiptRequestOf(chargeStatus = "EXPIRED") }
            requested(source)
            advanceTimeBy(POLL * 4)
            assertTrue(source.getCalls.isEmpty())
        }

    @Test
    fun pollingNeverOverlaps() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            source.get = { late.await() }
            requested(source)

            advanceTimeBy(POLL * 6)
            assertEquals(1, source.getCalls.size)
            assertEquals(1, source.maxInFlightReads)

            source.get = { receiptRequestOf() }
            late.answer(receiptRequestOf())
            runCurrent()
            advanceTimeBy(POLL + 1)
            assertEquals(2, source.getCalls.size)
            assertEquals(1, source.maxInFlightReads)
        }

    @Test
    fun staleReadAfterCloseIsDiscarded() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            source.request = { _, _ -> receiptRequestOf(copyAndPaste = null) }
            source.get = { late.await() }
            val state = requested(source)
            advanceTimeBy(POLL + 1)
            assertTrue(late.asked)

            state.close()
            late.answer(receiptRequestOf(status = "RECORDED"))
            runCurrent()

            assertEquals(0, recorded)
            assertNull(state.copyAndPaste)
            assertFalse(state.requested)
        }

    @Test
    fun pollingFailureWarnsAndKeepsTrying() =
        runTest {
            val source = FakeReceiptRequestSource()
            var failures = 1
            source.get = {
                if (failures-- > 0) throw ApiError.Network(IOException("sem rede"))
                receiptRequestOf()
            }
            val state = requested(source)

            advanceTimeBy(POLL + 1)
            assertNotNull(state.pollWarning)
            assertEquals(PIX_COPY_AND_PASTE, state.copyAndPaste, "a falha não apaga o que já se sabe")

            advanceTimeBy(POLL)
            assertEquals(2, source.getCalls.size)
            assertNull(state.pollWarning)
        }

    @Test
    fun requestDoesNotRereadTheFolio() =
        runTest {
            val folios = FakeFolioSource()
            val source = FakeReceiptRequestSource()
            val folio = panel(folios, source)
            val reads = folios.folioCalls.size

            folio.pix!!.amount = "150,00"
            folio.pix!!.confirm()
            runCurrent()

            assertTrue(folio.pix!!.requested)
            assertEquals(reads, folios.folioCalls.size)
        }

    @Test
    fun recordedRereadsTheFolio() =
        runTest {
            val folios = FakeFolioSource()
            val source = FakeReceiptRequestSource()
            val folio = panel(folios, source)
            val reads = folios.folioCalls.size
            folio.pix!!.amount = "150,00"
            folio.pix!!.confirm()
            runCurrent()

            source.get = { receiptRequestOf(status = "RECORDED") }
            advanceTimeBy(POLL + 1)
            runCurrent()

            assertEquals(reads + 1, folios.folioCalls.size)
        }

    @Test
    fun unallocatedDoesNotRereadTheFolio() =
        runTest {
            val folios = FakeFolioSource()
            val source = FakeReceiptRequestSource()
            val folio = panel(folios, source)
            val reads = folios.folioCalls.size
            folio.pix!!.amount = "150,00"
            folio.pix!!.confirm()
            runCurrent()

            source.get = { receiptRequestOf(status = "UNALLOCATED") }
            advanceTimeBy(POLL + 1)
            runCurrent()

            assertEquals(reads, folios.folioCalls.size)
        }

    @Test
    fun copyOnlyOnExplicitClickWithNotice() =
        runTest {
            val source = FakeReceiptRequestSource()
            val state = requested(source)
            val clipboard = mutableListOf<String>()

            advanceTimeBy(POLL + 1)
            assertTrue(clipboard.isEmpty(), "nada vai à área de transferência sem o clique")
            assertNull(state.copyNotice)

            state.copy { clipboard += it }

            assertEquals(listOf(PIX_COPY_AND_PASTE), clipboard)
            assertEquals(COPIED_TEXT, state.copyNotice)
        }

    @Test
    fun copyWithoutCopyAndPasteDoesNothing() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> receiptRequestOf(held = true) }
            val state = requested(source)
            val clipboard = mutableListOf<String>()
            state.copy { clipboard += it }
            assertTrue(clipboard.isEmpty())
            assertNull(state.copyNotice)
        }

    @Test
    fun closeClearsCopyAndPaste() =
        runTest {
            val source = FakeReceiptRequestSource()
            val state = requested(source)
            assertNotNull(state.copyAndPaste)

            state.close()

            assertNull(state.copyAndPaste)
            assertNull(state.expiresAtText)
            val clipboard = mutableListOf<String>()
            state.copy { clipboard += it }
            assertTrue(clipboard.isEmpty())
        }

    @Test
    fun stateToStringHidesCopyAndPaste() =
        runTest {
            val state = requested(FakeReceiptRequestSource())
            assertNotNull(state.copyAndPaste)
            assertFalse(state.toString().contains(PIX_COPY_AND_PASTE))
            assertFalse(state.toString().contains("segredo"))
        }

    @Test
    fun networkFailureRetryReusesTheKey() =
        runTest {
            val source = FakeReceiptRequestSource()
            var failures = 1
            source.request = { _, _ ->
                if (failures-- > 0) throw ApiError.Network(IOException("sem rede"))
                receiptRequestOf()
            }
            val state = newState(source)
            state.amount = "150,00"

            state.confirm()
            runCurrent()
            assertTrue(state.unconfirmed)
            state.amount = "160,00"
            assertEquals("150,00", state.amount, "as entradas ficam travadas sem resultado")
            state.confirm()
            runCurrent()

            assertEquals(2, source.requestCalls.size)
            assertSame(source.requestCalls[0].intent, source.requestCalls[1].intent)
            assertTrue(state.requested)
        }

    @Test
    fun definitiveAnswerRotatesTheKey() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> throw problem("PAYMENT_PIX_NOT_CONFIGURED") }
            val state = newState(source)
            state.amount = "150,00"

            state.confirm()
            runCurrent()
            state.confirm()
            runCurrent()

            assertEquals(2, source.requestCalls.size)
            assertNotSame(source.requestCalls[0].intent, source.requestCalls[1].intent)
        }

    @Test
    fun doubleClickRequestsOnce() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            source.request = { _, _ -> late.await() }
            val state = newState(source)
            state.amount = "150,00"

            state.confirm()
            state.confirm()
            runCurrent()
            state.confirm()
            runCurrent()
            assertEquals(1, source.requestCalls.size)

            late.answer(receiptRequestOf())
            runCurrent()
            state.confirm()
            runCurrent()
            assertEquals(1, source.requestCalls.size, "pedido feito não pede de novo")
        }

    /** A conta aberta com a permissão de receber e o diálogo "Pedir Pix" aberto por ela. */
    private fun TestScope.panel(
        folios: FakeFolioSource,
        receipts: FakeReceiptRequestSource,
    ): FolioState =
        FolioState(
            wiringOf(folios, setOf(READ, RECEIVE), payments = FakePaymentSource(), receipts = receipts),
            backgroundScope,
            FOLIO_ID.toString(),
        ).also {
            it.start()
            runCurrent()
            it.startPix()
            runCurrent()
        }
}
