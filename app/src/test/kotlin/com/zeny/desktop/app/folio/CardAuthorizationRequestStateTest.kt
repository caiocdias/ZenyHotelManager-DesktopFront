package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardReceiptProblem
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
    fields: List<FieldError> = emptyList(),
) = ApiError.Problem(status, code, null, fields)

/** O diálogo "Caução no terminal": entradas, intenção, recusas, acompanhamento de 5 s e fechamento. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um teste por regra do brief
class CardAuthorizationRequestStateTest {
    private var created = 0
    private var folioClosed = 0
    private val terminalsRead = mutableListOf<List<String>>()
    private val receipts = FakeReceiptRequestSource()
    private val source = FakeCardAuthorizationSource()

    private fun TestScope.newState(terminals: List<String> = listOf("RECEPCAO_01", "RECEPCAO_02")) =
        CardAuthorizationRequestState(
            source,
            receipts,
            backgroundScope,
            FOLIO_ID.toString(),
            terminals,
            { created++ },
            { folioClosed++ },
            { terminalsRead += it },
        )

    private fun TestScope.requested(amount: String = "500,00"): CardAuthorizationRequestState =
        newState().also {
            it.amount = amount
            it.terminal = "RECEPCAO_01"
            it.confirm()
            runCurrent()
        }

    @Test
    fun noTerminalIsChosenAmongSeveralAndASingleOneIsChosen() =
        runTest {
            assertNull(newState().terminal)
            assertEquals("RECEPCAO_01", newState(listOf("RECEPCAO_01")).terminal)
        }

    @Test
    fun requestSendsAmountAndTerminalAndShowsTheWaitingSituation() =
        runTest {
            val state = requested("1.234,56")
            val call = source.requestCalls.single()
            assertEquals("1234.56", call.input.amount.toApi())
            assertEquals("RECEPCAO_01", call.input.terminal)
            assertEquals(FOLIO_ID.toString(), call.folioId)
            assertTrue(state.requested)
            assertEquals(1, created)
            assertEquals("Aguardando o terminal", state.situationText)
            assertTrue(state.guidance.isNotEmpty())
        }

    @Test
    fun hostileAmountsDisableTheSendAndCallNothing() =
        runTest {
            listOf("0,001", "-5", "0", "0,00", "1000000,01", "   ", "", "abc", "1,2,3").forEach { text ->
                val state = newState()
                state.terminal = "RECEPCAO_01"
                state.amount = text
                assertFalse(state.canConfirm, "[$text] não pode enviar")
                state.confirm()
                runCurrent()
                if (text.isNotBlank()) assertNotNull(state.errors[CardReceiptProblem.AMOUNT], "[$text] erro no campo")
            }
            assertTrue(source.requestCalls.isEmpty())
        }

    @Test
    fun brazilianAndDotDecimalsFollowTheMoneyRule() =
        runTest {
            val state = newState()
            state.terminal = "RECEPCAO_01"
            state.amount = "92,05"
            assertTrue(state.canConfirm)
            state.amount = "92.05"
            assertFalse(state.canConfirm, "o ponto é separador de milhar: 92.05 não é valor válido no MoneyInput")
            state.amount = "1.000,50"
            assertTrue(state.canConfirm)
            state.amount = "0,01"
            assertTrue(state.canConfirm)
            state.amount = "1.000.000,00"
            assertTrue(state.canConfirm)
        }

    @Test
    fun missingTerminalDisablesTheSend() =
        runTest {
            val state = newState()
            state.amount = "10,00"
            assertFalse(state.canConfirm)
            state.confirm()
            runCurrent()
            assertTrue(source.requestCalls.isEmpty())
        }

    @Test
    fun doubleClickCreatesOneRequest() =
        runTest {
            val late = LateAnswer<CardAuthorization>()
            source.request = { _, _ -> late.await() }
            val state = newState()
            state.amount = "10,00"
            state.terminal = "RECEPCAO_01"
            state.confirm()
            state.confirm()
            runCurrent()
            late.answer(cardAuthorizationOf(status = "PENDING"))
            runCurrent()
            state.confirm()
            runCurrent()
            assertEquals(1, source.requestCalls.size)
        }

    @Test
    fun repetitionAfterNetworkErrorReusesTheKeyAndAnEditUsesAnother() =
        runTest {
            var failures = 1
            source.request = { _, _ ->
                if (failures-- > 0) throw ApiError.Network(IOException("sem rede"))
                cardAuthorizationOf(status = "PENDING")
            }
            val state = newState()
            state.amount = "10,00"
            state.terminal = "RECEPCAO_01"
            state.confirm()
            runCurrent()
            assertTrue(state.unconfirmed)
            assertTrue(state.locked, "resultado desconhecido trava as entradas")
            state.amount = "99,00"
            assertEquals("10,00", state.amount, "travado, a edição não entra")
            state.confirm()
            runCurrent()
            assertEquals(2, source.requestCalls.size)
            assertEquals(source.requestCalls[0].intent.key, source.requestCalls[1].intent.key)
            assertTrue(state.requested)
        }

    @Test
    fun changingAmountOrTerminalAfterADefinitiveRefusalUsesANewKey() =
        runTest {
            source.request = { _, _ -> throw problem("PAYMENT_CARD_PROVIDER_NOT_CONFIGURED") }
            val state = newState()
            state.amount = "10,00"
            state.terminal = "RECEPCAO_01"
            state.confirm()
            runCurrent()
            state.amount = "11,00"
            state.confirm()
            runCurrent()
            state.terminal = "RECEPCAO_02"
            state.confirm()
            runCurrent()
            val keys = source.requestCalls.map { it.intent.key }
            assertEquals(3, keys.size)
            assertEquals(3, keys.toSet().size)
        }

    @Test
    fun unknownTerminalRereadsTheListAndMarksTheField() =
        runTest {
            source.request = { _, _ -> throw problem("CARD_TERMINAL_UNKNOWN", 400) }
            receipts.terminals = { listOf("RECEPCAO_02", "RECEPCAO_03") }
            val state = requested()
            assertFalse(state.requested)
            assertEquals(1, receipts.cardTerminalCalls)
            assertEquals(listOf("RECEPCAO_02", "RECEPCAO_03"), state.terminals)
            assertEquals(listOf(listOf("RECEPCAO_02", "RECEPCAO_03")), terminalsRead)
            assertNull(state.terminal)
            assertEquals(
                "A maquininha informada não está configurada para este hotel.",
                state.errors[CardReceiptProblem.TERMINAL],
            )
            assertEquals(1, source.requestCalls.size, "não repete sozinho")
        }

    @Test
    fun providerNotConfiguredKeepsTheDialogWithTheCatalogMessage() =
        runTest {
            source.request = { _, _ -> throw problem("PAYMENT_CARD_PROVIDER_NOT_CONFIGURED") }
            val state = requested()
            assertFalse(state.requested)
            assertEquals(ErrorCatalog.userMessage(422, "PAYMENT_CARD_PROVIDER_NOT_CONFIGURED", null), state.message)
            assertEquals(0, folioClosed)
        }

    @Test
    fun closedFolioShowsTheMessageKeepsTheDialogAndNotifies() =
        runTest {
            source.request = { _, _ -> throw problem("FOLIO_CLOSED", 409) }
            val state = requested()
            assertFalse(state.requested)
            assertNotNull(state.message)
            assertEquals(1, folioClosed)
        }

    @Test
    fun validationFailedWithFieldGoesToTheField() =
        runTest {
            source.request = { _, _ ->
                throw problem("VALIDATION_FAILED", 400, listOf(FieldError("amount", "RANGE", "Valor fora da faixa.")))
            }
            val state = requested()
            assertEquals("Valor fora da faixa.", state.errors[CardReceiptProblem.AMOUNT])
            assertNull(state.message)
            source.request = { _, _ ->
                throw problem("VALIDATION_FAILED", 400, listOf(FieldError("card.terminal", "X", "Terminal inválido.")))
            }
            state.amount = "501,00"
            state.confirm()
            runCurrent()
            assertEquals("Terminal inválido.", state.errors[CardReceiptProblem.TERMINAL])
        }

    @Test
    fun afterCreationItRereadsEvery5SecondsUntilTheStatusLeavesPending() =
        runTest {
            var reads = 0
            source.get = { id ->
                reads++
                cardAuthorizationOf(id = id, status = if (reads < 3) "PENDING" else "AUTHORIZED")
            }
            val state = requested()
            assertEquals(0, source.getCalls.size)
            advanceTimeBy(POLL + 1)
            assertEquals("Aguardando o terminal", state.situationText)
            advanceTimeBy(POLL)
            advanceTimeBy(POLL)
            assertEquals("Autorizada", state.situationText)
            val calls = source.getCalls.size
            advanceTimeBy(POLL * 4)
            assertEquals(calls, source.getCalls.size, "para na situação final")
            assertEquals(AUTHORIZATION_ID, source.getCalls.first())
        }

    @Test
    fun declinedAndUnknownStatusesStopAndNeverThrow() =
        runTest {
            val cases = listOf("DECLINED" to "Recusada", "EXPIRED" to "Vencida", "ALIEN" to "Situação não reconhecida")
            cases.forEach { (status, text) ->
                source.getCalls.clear()
                source.get = { id -> cardAuthorizationOf(id = id, status = status) }
                val state = requested()
                advanceTimeBy(POLL + 1)
                assertEquals(text, state.situationText, status)
                advanceTimeBy(POLL * 4)
                assertEquals(1, source.getCalls.size, status)
                assertTrue(state.requested, "o diálogo fica até o usuário fechar")
            }
        }

    @Test
    fun aFailedRereadOnlyWarnsAndTriesAgain() =
        runTest {
            var n = 0
            source.get = { id ->
                if (n++ == 0) throw ApiError.Network(IOException("sem rede"))
                cardAuthorizationOf(id = id, status = "AUTHORIZED")
            }
            val state = requested()
            advanceTimeBy(POLL + 1)
            assertNotNull(state.pollWarning)
            advanceTimeBy(POLL)
            assertNull(state.pollWarning)
            assertEquals("Autorizada", state.situationText)
        }

    @Test
    fun closingStopsTheRereadAndDiscardsALateAnswer() =
        runTest {
            val late = LateAnswer<CardAuthorization>()
            source.get = { late.await() }
            val state = requested()
            advanceTimeBy(POLL + 1)
            assertTrue(late.asked)
            state.close()
            late.answer(cardAuthorizationOf(status = "AUTHORIZED"))
            advanceTimeBy(POLL * 4)
            runCurrent()
            assertEquals(1, source.getCalls.size)
            assertEquals(1, source.requestCalls.size)
            assertFalse(state.requested)
            assertNull(state.situationText)
        }

    @Test
    fun closingDuringAnUnconfirmedRequestNeverRepeatsTheWrite() =
        runTest {
            source.request = { _, _ -> throw ApiError.Network(IOException("sem rede")) }
            val state = newState()
            state.amount = "10,00"
            state.terminal = "RECEPCAO_01"
            state.confirm()
            runCurrent()
            state.close()
            state.confirm()
            advanceTimeBy(POLL * 4)
            runCurrent()
            assertEquals(1, source.requestCalls.size)
        }

    @Test
    fun toStringHidesTerminalBrandAndLast4() =
        runTest {
            source.request = { _, _ -> cardAuthorizationOf(status = "PENDING", brand = "MASTERCARD", last4 = "9876") }
            val state = requested()
            val text = state.toString()
            listOf("RECEPCAO_01", "MASTERCARD", "9876", "VISA", "4242").forEach { assertFalse(text.contains(it), it) }
        }
}
