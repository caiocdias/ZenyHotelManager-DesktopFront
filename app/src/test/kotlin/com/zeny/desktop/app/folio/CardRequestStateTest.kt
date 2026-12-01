package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.facade.CardReceiptProblem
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val POLL = 5_000L
private const val ASK_AGAIN = true
private const val REFUSED_TEXT =
    "A venda foi recusada no terminal. O saldo não mudou; peça de novo se o hóspede quiser."
private const val EXPIRED_TEXT = "O pedido venceu sem venda no terminal. O saldo não mudou; peça de novo se quiser."
private const val HELD_LOST_TEXT =
    "O dinheiro pode ter saído do cartão. Confira com o adquirente antes de cobrar de novo."
private const val NOT_SENT_TEXT = "O pedido não chegou ao terminal. O saldo não mudou; peça de novo."

private fun problem(
    code: String,
    status: Int = 422,
) = ApiError.Problem(status, code, null, emptyList())

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um teste por regra do brief
class CardRequestStateTest {
    private var recorded = 0
    private var folioClosed = 0
    private var listChanged = 0
    private val terminalsRead = mutableListOf<List<String>>()

    private fun TestScope.newState(
        source: FakeReceiptRequestSource,
        terminals: List<String> = listOf("RECEPCAO_01", "RECEPCAO_02"),
        openShift: (() -> Unit)? = null,
    ) = CardRequestState(
        source,
        backgroundScope,
        FOLIO_ID.toString(),
        terminals,
        openShift,
        { recorded++ },
        { folioClosed++ },
        { listChanged++ },
        { terminalsRead += it },
    )

    /** O pedido feito com o valor e o primeiro terminal, já respondido pelo falso. */
    private fun TestScope.requested(
        source: FakeReceiptRequestSource,
        amount: String = "150,00",
    ): CardRequestState =
        newState(source).also {
            it.amount = amount
            it.terminal = "RECEPCAO_01"
            it.confirm()
            runCurrent()
        }

    private fun situationOf(request: ReceiptRequest): Pair<String?, Boolean> {
        var result: Pair<String?, Boolean> = null to false
        runTest {
            val source = FakeReceiptRequestSource().apply { requestCard = { _, _ -> request } }
            val state = requested(source)
            result = state.situationText to state.canAskAgain
        }
        return result
    }

    @Test
    fun defaultsAreCreditNoDepositAndNoTerminalChosenAmongSeveral() =
        runTest {
            val state = newState(FakeReceiptRequestSource())
            assertEquals(CardMethod.CREDIT, state.method)
            assertFalse(state.deposit)
            assertNull(state.terminal)
            assertEquals(listOf("RECEPCAO_01", "RECEPCAO_02"), state.terminals)
        }

    @Test
    fun aSingleTerminalIsAlreadyChosen() =
        runTest {
            val state = newState(FakeReceiptRequestSource(), listOf("RECEPCAO_01"))
            assertEquals("RECEPCAO_01", state.terminal)
        }

    @Test
    fun requestSendsAmountMethodTerminalAndDeposit() =
        runTest {
            val source = FakeReceiptRequestSource()
            val state = newState(source)
            state.amount = "150,00"
            state.method = CardMethod.DEBIT
            state.terminal = "RECEPCAO_02"
            state.deposit = true
            state.confirm()
            runCurrent()

            val call = source.cardCalls.single()
            assertEquals("150.00", call.input.amount.toApi())
            assertEquals(CardMethod.DEBIT, call.input.method)
            assertEquals("RECEPCAO_02", call.input.terminal)
            assertTrue(call.input.deposit)
            assertTrue(state.requested)
            assertEquals(1, listChanged)
        }

    @Test
    fun invalidAmountOrMissingTerminalIsRefusedBeforeNetwork() =
        runTest {
            val source = FakeReceiptRequestSource()
            val state = newState(source)
            state.amount = "0,00"
            state.terminal = "RECEPCAO_01"
            state.confirm()
            runCurrent()
            assertNotNull(state.errors[CardReceiptProblem.AMOUNT])
            state.amount = "10,00"
            state.terminal = null
            state.confirm()
            runCurrent()
            assertNotNull(state.errors[CardReceiptProblem.TERMINAL])
            assertTrue(source.cardCalls.isEmpty())
        }

    @Test
    fun doubleClickCreatesOneRequest() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            source.requestCard = { _, _ -> late.await() }
            val state = newState(source)
            state.amount = "10,00"
            state.terminal = "RECEPCAO_01"
            state.confirm()
            state.confirm()
            runCurrent()
            late.answer(cardRequestOf())
            runCurrent()
            state.confirm()
            runCurrent()
            assertEquals(1, source.cardCalls.size)
        }

    @Test
    fun repetitionAfterNetworkErrorReusesTheKeyAndAskAgainUsesAnother() =
        runTest {
            val source = FakeReceiptRequestSource()
            var failures = 1
            source.requestCard = { _, _ ->
                if (failures-- > 0) throw ApiError.Network(IOException("sem rede"))
                cardRequestOf(chargeStatus = "FAILED")
            }
            val state = newState(source)
            state.amount = "10,00"
            state.terminal = "RECEPCAO_01"
            state.confirm()
            runCurrent()
            assertTrue(state.unconfirmed)
            assertTrue(state.locked, "resultado desconhecido trava as entradas")
            state.confirm()
            runCurrent()
            assertEquals(2, source.cardCalls.size)
            assertEquals(source.cardCalls[0].intent.key, source.cardCalls[1].intent.key)
            assertTrue(state.canAskAgain)

            state.askAgain()
            assertFalse(state.requested)
            assertFalse(state.locked)
            assertEquals("10,00", state.amount)
            state.confirm()
            runCurrent()
            assertEquals(3, source.cardCalls.size)
            assertNotEquals(source.cardCalls[1].intent.key, source.cardCalls[2].intent.key)
        }

    @Test
    fun situationTableHasOneTextPerCase() {
        val cases =
            listOf(
                cardRequestOf(status = "RECORDED", chargeStatus = "SUCCEEDED") to
                    ("Pagamento registrado na conta." to false),
                cardRequestOf(status = "UNALLOCATED", chargeStatus = "SUCCEEDED") to
                    ("O pagamento chegou e aguarda a alocação em \"Pedidos de recebimento\"." to false),
                cardRequestOf(chargeStatus = "SUCCEEDED", held = true) to
                    (
                        "Venda aprovada. O pagamento vale; a conciliação confere depois o que o adquirente mostrou." to
                            false
                    ),
                cardRequestOf(chargeStatus = "SUCCEEDED") to
                    ("Venda aprovada no terminal; registrando na conta…" to false),
                cardRequestOf(chargeStatus = "PENDING", held = true) to
                    ("A venda está em conferência. Não cobre de novo: espere a conciliação." to false),
                cardRequestOf(chargeStatus = "FAILED", held = true) to (HELD_LOST_TEXT to false),
                cardRequestOf(chargeStatus = "EXPIRED", held = true) to (HELD_LOST_TEXT to false),
                cardRequestOf(chargeStatus = "FAILED") to (REFUSED_TEXT to ASK_AGAIN),
                cardRequestOf(chargeStatus = "EXPIRED") to (EXPIRED_TEXT to ASK_AGAIN),
                cardRequestOf(chargeStatus = "PENDING", requestStatus = "FAILED") to (NOT_SENT_TEXT to ASK_AGAIN),
                cardRequestOf(chargeStatus = "PENDING", requestStatus = "PENDING") to
                    ("Enviando o pedido ao terminal…" to false),
                cardRequestOf(chargeStatus = "PENDING", requestStatus = "SENT") to
                    ("Aguardando a venda no terminal RECEPCAO_01. Passe o cartão no terminal." to false),
                cardRequestOf(chargeStatus = "PENDING", requestStatus = "DISMISSED") to
                    ("Aguardando a venda no terminal RECEPCAO_01. Passe o cartão no terminal." to false),
                cardRequestOf(chargeStatus = "PENDING", requestStatus = "NOVO") to
                    ("Aguardando a venda no terminal RECEPCAO_01. Passe o cartão no terminal." to false),
                cardRequestOf(chargeStatus = "PENDING", requestStatus = null, held = null) to
                    ("Aguardando a venda no terminal RECEPCAO_01. Passe o cartão no terminal." to false),
                cardRequestOf(chargeStatus = "REVERSED") to
                    ("Situação da venda desconhecida (REVERSED). Não cobre de novo; confira a conta." to false),
            )
        cases.forEach { (request, expected) ->
            assertEquals(expected, situationOf(request), "chargeStatus=${request.card?.chargeStatus} ${request.card}")
        }
    }

    @Test
    fun unknownValuesNeverThrow() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.requestCard = { _, _ ->
                cardRequestOf(
                    status = "WHATEVER",
                    mode = "NFC",
                    chargeStatus = "ALIEN",
                    verification = "MAYBE",
                    requestStatus = "ODD",
                    method = "CRYPTO",
                )
            }
            val state = requested(source)
            assertTrue(state.requested)
            assertEquals("Outro (MAYBE)", state.verificationText)
            assertNotNull(state.situationText)
            assertFalse(state.canAskAgain)
        }

    @Test
    fun verificationLabelShowsWhenPresent() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.requestCard = { _, _ -> cardRequestOf(verification = "PROVIDER_CONFIRMED") }
            assertEquals("confirmado pelo provedor", requested(source).verificationText)
            val bare = FakeReceiptRequestSource()
            assertNull(requested(bare).verificationText)
        }

    @Test
    fun shiftRequiredOffersOpenShift() =
        runTest {
            var opened = 0
            val source = FakeReceiptRequestSource()
            source.requestCard = { _, _ -> throw problem("CASHIER_SHIFT_REQUIRED") }
            val state = newState(source) { opened++ }
            state.amount = "10,00"
            state.terminal = "RECEPCAO_01"
            state.confirm()
            runCurrent()

            assertEquals("É preciso um turno de caixa aberto.", state.message)
            assertTrue(state.offersOpenShift)
            state.openShiftAndClose()
            assertEquals(1, opened)
        }

    @Test
    fun folioClosedRereadsTheFolio() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.requestCard = { _, _ -> throw problem("FOLIO_CLOSED") }
            val state = requested(source)
            assertEquals(1, folioClosed)
            assertFalse(state.requested)
        }

    @Test
    fun unknownTerminalSaysSoRereadsTheListAndDoesNotRepeat() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.requestCard = { _, _ -> throw problem("CARD_TERMINAL_UNKNOWN", 400) }
            source.terminals = { listOf("RECEPCAO_02", "RECEPCAO_03") }
            val state = requested(source)

            assertEquals("O terminal escolhido não está mais disponível. Escolha outro.", state.message)
            assertFalse(state.message.orEmpty().contains("CARD_TERMINAL_UNKNOWN"))
            assertEquals(1, source.cardTerminalCalls)
            assertEquals(listOf("RECEPCAO_02", "RECEPCAO_03"), state.terminals)
            assertEquals(listOf(listOf("RECEPCAO_02", "RECEPCAO_03")), terminalsRead)
            assertNull(state.terminal, "a escolha antiga some")
            advanceTimeBy(POLL * 4)
            runCurrent()
            assertEquals(1, source.cardCalls.size, "não repete sozinho")
        }

    @Test
    fun aLateTerminalListIsDiscardedAndNeverReplacesTheUsersChoice() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.requestCard = { _, _ -> throw problem("CARD_TERMINAL_UNKNOWN", 400) }
            val late = LateAnswer<List<String>>()
            source.terminals = { late.await() }
            val state = requested(source)
            assertNull(state.terminal)

            state.terminal = "RECEPCAO_02"
            late.answer(listOf("RECEPCAO_03"))
            runCurrent()
            assertEquals("RECEPCAO_02", state.terminal, "a escolha do usuário vale mais que a lista única")

            val second = FakeReceiptRequestSource()
            second.requestCard = { _, _ -> throw problem("CARD_TERMINAL_UNKNOWN", 400) }
            val first = LateAnswer<List<String>>()
            second.terminals = { first.await() }
            val other = requested(second)
            second.terminals = { listOf("RECEPCAO_02") }
            other.terminal = "RECEPCAO_01"
            other.confirm()
            runCurrent()
            first.answer(listOf("VELHO"))
            runCurrent()
            assertEquals(listOf("RECEPCAO_02"), other.terminals, "a leitura mais antiga é descartada")
            assertEquals("RECEPCAO_02", other.terminal)
        }

    @Test
    fun otherErrorsUseTheCatalogWithoutTheRawCode() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.requestCard = { _, _ -> throw problem("PAYMENT_PIX_NOT_CONFIGURED") }
            val state = requested(source)
            assertNotNull(state.message)
            assertFalse(state.message.orEmpty().contains("PAYMENT_PIX_NOT_CONFIGURED"))
        }

    @Test
    fun onlyRecordedRereadsTheFolioAndStopsThePolling() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.get = { cardRequestOf(chargeStatus = "SUCCEEDED") }
            val state = requested(source)
            advanceTimeBy(POLL + 1)
            assertEquals(0, recorded)
            assertEquals("Venda aprovada no terminal; registrando na conta…", state.situationText)

            source.get = { cardRequestOf(chargeStatus = "SUCCEEDED", status = "RECORDED") }
            advanceTimeBy(POLL)
            assertEquals(1, recorded)
            val reads = source.getCalls.size
            advanceTimeBy(POLL * 4)
            assertEquals(reads, source.getCalls.size, "registrado, para")
            assertEquals("Pagamento registrado na conta.", state.situationText)
        }

    @Test
    fun unallocatedRefreshesOnlyTheList() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.get = { cardRequestOf(chargeStatus = "SUCCEEDED", status = "UNALLOCATED") }
            requested(source)
            val before = listChanged
            advanceTimeBy(POLL + 1)
            assertEquals(before + 1, listChanged)
            assertEquals(0, recorded)
        }

    @Test
    fun pollingStopsOnFinalChargesAndNeverOverlaps() =
        runTest {
            listOf("FAILED", "EXPIRED").forEach { final ->
                val source = FakeReceiptRequestSource().apply { get = { cardRequestOf(chargeStatus = final) } }
                requested(source)
                advanceTimeBy(POLL + 1)
                val reads = source.getCalls.size
                assertEquals(1, reads)
                advanceTimeBy(POLL * 4)
                assertEquals(reads, source.getCalls.size, "$final não relê")
            }
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            source.get = { late.await() }
            requested(source)
            advanceTimeBy(POLL * 6)
            assertEquals(1, source.maxInFlightReads)
        }

    @Test
    fun staleReadAfterCloseIsDiscarded() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            source.get = { late.await() }
            val state = requested(source)
            advanceTimeBy(POLL + 1)
            assertTrue(late.asked)

            state.close()
            late.answer(cardRequestOf(status = "RECORDED"))
            runCurrent()

            assertEquals(0, recorded)
            assertFalse(state.requested)
            assertNull(state.situationText)
        }

    @Test
    fun staleReadAfterAskAgainIsDiscarded() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            source.requestCard = { _, _ -> cardRequestOf(requestStatus = "FAILED") }
            source.get = { late.await() }
            val state = requested(source)
            advanceTimeBy(POLL + 1)
            assertTrue(late.asked, "a leitura do pedido que falhou está em voo")
            assertTrue(state.canAskAgain)

            state.askAgain()
            late.answer(cardRequestOf(status = "RECORDED", chargeStatus = "SUCCEEDED"))
            runCurrent()

            assertEquals(0, recorded, "a leitura do pedido velho não registra nada")
            assertFalse(state.requested)
            assertNull(state.situationText)
        }

    @Test
    fun heldFailedNeverOffersAskAgain() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.requestCard = { _, _ -> cardRequestOf(chargeStatus = "PENDING") }
            source.get = { cardRequestOf(chargeStatus = "FAILED", held = true) }
            val state = requested(source)
            assertFalse(state.canAskAgain)
            advanceTimeBy(POLL + 1)
            assertEquals(HELD_LOST_TEXT, state.situationText)
            assertFalse(state.canAskAgain)
            state.askAgain()
            assertTrue(state.requested, "pedir de novo não vale com a venda retida")
        }

    @Test
    fun pollingFailureWarnsAndKeepsTrying() =
        runTest {
            val source = FakeReceiptRequestSource()
            var failures = 1
            source.get = {
                if (failures-- > 0) throw ApiError.Network(IOException("sem rede"))
                cardRequestOf(chargeStatus = "FAILED")
            }
            val state = requested(source)
            advanceTimeBy(POLL + 1)
            assertNotNull(state.pollWarning)
            advanceTimeBy(POLL)
            assertNull(state.pollWarning)
            assertEquals(REFUSED_TEXT, state.situationText)
        }

    @Test
    fun toStringCarriesNoCardData() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.requestCard = { _, _ -> cardRequestOf(verification = "PROVIDER_CONFIRMED") }
            val state = requested(source)
            val text = state.toString()
            listOf("RECEPCAO_01", "ADQUIRENTE_X", "SMART_POS").forEach { assertFalse(it in text, it) }
        }
}
