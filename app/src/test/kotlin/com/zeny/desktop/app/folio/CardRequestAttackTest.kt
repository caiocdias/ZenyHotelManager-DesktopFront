package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.types.Money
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val POLL_MS = 5_000L
private val SECRETS = listOf("RECEPCAO_01", "ADQUIRENTE_X", "BANDEIRA_Y", "4242")

/** Ataques da etapa E02: concorrência do pedido de cartão, tabela da situação (combinações) e dados do cartão. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions")
class CardRequestAttackTest {
    private var recorded = 0
    private var listChanged = 0
    private val terminalsRead = mutableListOf<List<String>>()

    private fun TestScope.newState(source: FakeReceiptRequestSource) =
        CardRequestState(
            source,
            backgroundScope,
            FOLIO_ID.toString(),
            listOf("RECEPCAO_01", "RECEPCAO_02"),
            null,
            { recorded++ },
            {},
            { listChanged++ },
            { terminalsRead += it },
        )

    private fun TestScope.requested(source: FakeReceiptRequestSource): CardRequestState =
        newState(source).also {
            it.amount = "150,00"
            it.terminal = "RECEPCAO_01"
            it.confirm()
            runCurrent()
        }

    private fun situation(request: ReceiptRequest): Pair<String?, Boolean> {
        var result: Pair<String?, Boolean> = null to false
        runTest {
            val state = requested(FakeReceiptRequestSource().apply { requestCard = { _, _ -> request } })
            result = state.situationText to state.canAskAgain
        }
        return result
    }

    @Test
    fun staleReadOfTheOldRequestAfterAskAgainAndANewRequestIsDiscarded() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            var requests = 0
            source.requestCard = { _, _ ->
                if (requests++ == 0) {
                    cardRequestOf(id = "old", chargeStatus = "PENDING", requestStatus = "FAILED")
                } else {
                    cardRequestOf(id = "new", chargeStatus = "PENDING", requestStatus = "SENT")
                }
            }
            source.get = { late.await() }
            val state = requested(source)
            advanceTimeBy(POLL_MS + 1)
            assertTrue(late.asked)
            state.askAgain()
            state.confirm()
            runCurrent()
            assertEquals(2, source.cardCalls.size)
            val before = state.situationText

            late.answer(cardRequestOf(id = "old", status = "RECORDED", chargeStatus = "SUCCEEDED"))
            runCurrent()

            assertEquals(0, recorded, "a leitura velha não registra o pedido novo")
            assertEquals(before, state.situationText)
            assertTrue(state.requested)
        }

    @Test
    fun requestAnswerArrivingAfterCloseIsDiscardedAndNeverPolls() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            source.requestCard = { _, _ -> late.await() }
            val state = newState(source)
            state.amount = "10,00"
            state.terminal = "RECEPCAO_01"
            state.confirm()
            runCurrent()
            state.close()

            late.answer(cardRequestOf(status = "RECORDED"))
            advanceTimeBy(POLL_MS * 3)
            runCurrent()

            assertEquals(0, recorded)
            assertEquals(0, listChanged)
            assertTrue(source.getCalls.isEmpty())
            assertFalse(state.requested)
        }

    @Test
    fun terminalListArrivingAfterCloseIsDiscarded() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<List<String>>()
            source.requestCard = { _, _ -> throw ApiError.Problem(400, "CARD_TERMINAL_UNKNOWN", null, emptyList()) }
            source.terminals = { late.await() }
            val state = requested(source)
            assertTrue(late.asked)
            state.close()

            late.answer(listOf("RECEPCAO_09"))
            runCurrent()

            assertTrue(terminalsRead.isEmpty(), "a lista tardia não chega ao painel")
            assertEquals(listOf("RECEPCAO_01", "RECEPCAO_02"), state.terminals)
        }

    @Test
    fun unknownTerminalWithFailingListReadKeepsTheListClearsTheChoiceAndDoesNotRepeat() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.requestCard = { _, _ -> throw ApiError.Problem(400, "CARD_TERMINAL_UNKNOWN", null, emptyList()) }
            source.terminals = { throw ApiError.Network(IOException("sem rede")) }
            val state = requested(source)
            advanceTimeBy(POLL_MS * 3)
            runCurrent()

            assertEquals(listOf("RECEPCAO_01", "RECEPCAO_02"), state.terminals)
            assertNull(state.terminal)
            assertTrue(terminalsRead.isEmpty())
            assertEquals(1, source.cardCalls.size)
            assertEquals(1, source.cardTerminalCalls)
        }

    @Test
    fun afterUnknownTerminalChoosingAnotherSendsWithANewKey() =
        runTest {
            val source = FakeReceiptRequestSource()
            var first = true
            source.requestCard = { _, _ ->
                if (first) {
                    first = false
                    throw ApiError.Problem(400, "CARD_TERMINAL_UNKNOWN", null, emptyList())
                }
                cardRequestOf(terminalId = "RECEPCAO_02")
            }
            source.terminals = { listOf("RECEPCAO_02", "RECEPCAO_03") }
            val state = requested(source)
            state.terminal = "RECEPCAO_02"
            state.confirm()
            runCurrent()

            assertEquals(2, source.cardCalls.size)
            assertEquals("RECEPCAO_02", source.cardCalls[1].input.terminal)
            assertNotEquals(source.cardCalls[0].intent.key, source.cardCalls[1].intent.key)
            assertTrue(state.requested)
        }

    @Test
    fun askAgainIsRefusedWhileTheResultIsUnknown() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.requestCard = { _, _ -> throw ApiError.Network(IOException("sem rede")) }
            val state = requested(source)
            assertTrue(state.unconfirmed)

            assertFalse(state.canAskAgain)
            state.askAgain()
            state.amount = "999,00"
            assertEquals("150,00", state.amount, "as entradas seguem travadas")
            state.confirm()
            runCurrent()
            assertEquals(source.cardCalls[0].intent.key, source.cardCalls[1].intent.key)
        }

    @Test
    fun askAgainOnAHeldFailureChangesNothing() =
        runTest {
            val state =
                requested(
                    FakeReceiptRequestSource().apply {
                        requestCard =
                            { _, _ -> cardRequestOf(chargeStatus = "FAILED", held = true) }
                    },
                )
            val text = state.situationText
            state.askAgain()
            assertTrue(state.requested)
            assertEquals(text, state.situationText)
            assertTrue(state.locked)
        }

    @Test
    fun doubleClickAfterAskAgainCreatesOneMoreRequest() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            var n = 0
            source.requestCard = { _, _ -> if (n++ == 0) cardRequestOf(chargeStatus = "EXPIRED") else late.await() }
            val state = requested(source)
            state.askAgain()
            state.confirm()
            state.confirm()
            runCurrent()
            assertEquals(2, source.cardCalls.size)
        }

    @Test
    fun pollFailureArrivingAfterCloseLeavesNoWarning() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequest>()
            source.get = { late.await() }
            val state = requested(source)
            advanceTimeBy(POLL_MS + 1)
            state.close()
            late.fail(ApiError.Network(IOException("sem rede")))
            runCurrent()
            assertNull(state.pollWarning)
        }

    @Test
    fun situationCombinationsOutsideTheMainTableNeverOfferAskAgainWhereMoneyMayHaveMoved() {
        val noAsk =
            listOf(
                cardRequestOf(chargeStatus = "PENDING", requestStatus = "FAILED", held = true),
                cardRequestOf(status = "RECORDED", chargeStatus = "FAILED", held = true),
                cardRequestOf(status = "UNALLOCATED", chargeStatus = "EXPIRED", held = false),
                cardRequestOf(status = "RECORDED", chargeStatus = "FAILED"),
                cardRequestOf(chargeStatus = "SUCCEEDED", requestStatus = "FAILED"),
                cardRequestOf(chargeStatus = "succeeded"),
                cardRequestOf(chargeStatus = ""),
            )
        noAsk.forEach { assertFalse(situation(it).second, "pede de novo em ${it.status} ${it.card}") }
        assertEquals("Pagamento registrado na conta.", situation(noAsk[1]).first)
        assertEquals(
            "O pagamento chegou e aguarda a alocação em \"Pedidos de recebimento\".",
            situation(noAsk[2]).first,
        )
    }

    @Test
    fun cardDataStaysOutOfToStringOfTheRowsRequestsAndCard() {
        val request = cardRequestOf(terminalId = "RECEPCAO_01", acquirer = "ADQUIRENTE_X", verification = "UNVERIFIED")
        val row =
            ReceiptRequestRow(
                "id",
                "R$ 150,00",
                false,
                "AWAITING_PAYMENT",
                "Aguardando",
                "Crédito",
                "RECEPCAO_01",
                "Pendente",
                "a",
                null,
            )
        val payment =
            PaymentRow(
                "id",
                "01/12",
                "RECEIPT",
                "Cartão de crédito",
                null,
                "BANDEIRA_Y final 4242",
                "Smart POS · RECEPCAO_01",
                "R$ 1,00",
                null,
                null,
                false,
            )
        val texts = listOf(row, payment, request, request.card, Money.parse("1.00")).joinToString(" ")
        SECRETS.forEach { assertFalse(it in texts, "$it em toString") }
    }
}
