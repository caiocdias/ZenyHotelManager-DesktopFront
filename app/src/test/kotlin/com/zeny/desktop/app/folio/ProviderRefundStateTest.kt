package com.zeny.desktop.app.folio

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.PaymentMethod
import com.zeny.desktop.core.facade.PaymentProblem
import com.zeny.desktop.core.facade.ProviderRefundProblem
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.http.ApiResponse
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

private const val REASON = "Hóspede cancelou o consumo"

internal fun pixRow(refundable: String = "80.00") =
    PaymentRow(
        id = REFUND_PAYMENT_ID,
        date = "18/11/2026",
        type = "Recebimento",
        method = "Pix",
        methodCode = PaymentMethod.PIX,
        card = null,
        amount = "R$ 100,00",
        refunded = null,
        refundable = Money.parse(refundable),
        deposit = false,
    )

/** Imita o coordenador: roda sem token, e com `ApprovalRequired` roda de novo com o token (ou cancela). */
private class ProviderApprover {
    var cancel = false
    val received = mutableListOf<ApprovableAction<RefundRequest>>()

    suspend fun approve(action: ApprovableAction<RefundRequest>): ApiResponse<RefundRequest>? {
        received += action
        return try {
            action.run(null)
        } catch (_: ApiError.ApprovalRequired) {
            if (cancel) null else action.run("tok")
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um teste por regra do brief
class ProviderRefundStateTest {
    private val approver = ProviderApprover()
    private var changes = 0
    private var listChanges = 0
    private var closedCalls = 0

    private fun approval() =
        ApiError.ApprovalRequired("PAYMENT_REFUND", "billing.payments.refund", "payment", null, null)

    private fun refusal(code: String) = ApiError.Problem(422, code, null, emptyList())

    private fun TestScope.state(
        source: FakeRefundRequestSource,
        openShift: (() -> Unit)? = null,
    ) = ProviderRefundState(
        source,
        backgroundScope,
        FOLIO_ID.toString(),
        pixRow(),
        approver::approve,
        openShift,
        { changes++ },
        { closedCalls++ },
        { listChanges++ },
    )

    private fun ProviderRefundState.send() {
        reason = REASON
        confirm()
    }

    @Test
    fun suggestsTheRefundableAndSendsWithTheReasonTrimmed() =
        runTest {
            val source = FakeRefundRequestSource()
            val state = state(source)
            assertEquals("R$ 80,00", state.amount)
            state.reason = "  $REASON  "
            state.confirm()
            runCurrent()

            val call = source.requestCalls.single()
            assertEquals(REFUND_PAYMENT_ID, call.paymentId)
            assertEquals(Money.parse("80.00"), call.input.amount)
            assertEquals(REASON, call.input.reason)
            assertEquals(1, listChanges)
            assertEquals(0, changes, "AWAITING_REFUND não mexe no saldo")
            assertEquals("Aguardando o provedor", state.statusText)
        }

    @Test
    fun invalidInputNeverReachesTheNetwork() =
        runTest {
            val source = FakeRefundRequestSource()
            val state = state(source)
            state.amount = "0,00"
            state.confirm()
            runCurrent()
            assertTrue(source.requestCalls.isEmpty())
            assertEquals(FolioText.problem(PaymentProblem.AMOUNT), state.errors[ProviderRefundProblem.AMOUNT])
            assertEquals(FolioText.problem(PaymentProblem.REASON), state.errors[ProviderRefundProblem.REASON])
        }

    @Test
    fun approvalRunsTheActionAgainWithTheToken() =
        runTest {
            val source =
                FakeRefundRequestSource().apply {
                    request = { _, token -> if (token == null) throw approval() else refundRequestOf() }
                }
            val state = state(source)
            state.send()
            runCurrent()

            assertEquals(listOf(null, "tok"), source.approvalTokens)
            assertEquals(1, approver.received.size)
            assertTrue(state.requested)
        }

    @Test
    fun cancelledApprovalUnlocksWithTheText() =
        runTest {
            approver.cancel = true
            val source = FakeRefundRequestSource().apply { request = { _, _ -> throw approval() } }
            val state = state(source)
            state.send()
            runCurrent()

            assertEquals("Aprovação cancelada. A devolução não foi pedida.", state.message)
            assertFalse(state.busy)
            assertFalse(state.locked)
            assertTrue(state.canConfirm)
            assertFalse(state.requested)
        }

    @Test
    fun networkErrorKeepsTheKeyAndDefinitiveAnswerRenewsIt() =
        runTest {
            val source = FakeRefundRequestSource()
            var attempt = 0
            source.request = { _, _ ->
                when (attempt++) {
                    0 -> throw ApiError.Network(IOException("sem rede"))
                    1 -> throw refusal("REFUND_EXCEEDS_REFUNDABLE")
                    else -> refundRequestOf()
                }
            }
            val state = state(source)
            state.send()
            runCurrent()
            assertTrue(state.unconfirmed)
            assertTrue(state.locked)
            state.amount = "1,00"
            assertEquals("R$ 80,00", state.amount, "as entradas travam")

            state.confirm()
            runCurrent()
            val (first, second) = source.requestCalls
            assertEquals(first.intent.key, second.intent.key, "a mesma chave no reenvio")
            assertFalse(state.unconfirmed)
            assertEquals("R$ 80,00", state.amount, "o valor digitado fica na recusa")

            state.confirm()
            runCurrent()
            assertNotEquals(
                second.intent.key,
                source.requestCalls
                    .last()
                    .intent.key,
                "resposta definitiva: outra chave",
            )
        }

    @Test
    fun approvedRetryFailingByNetworkIsUnknownAndNotResentAlone() =
        runTest {
            val source =
                FakeRefundRequestSource().apply {
                    request = { _, token ->
                        if (token == null) throw approval() else throw ApiError.Network(IOException("sem rede"))
                    }
                }
            val state = state(source)
            state.send()
            runCurrent()
            advanceTimeBy(60_000)
            runCurrent()

            assertEquals(listOf(null, "tok"), source.approvalTokens, "nada é reenviado sozinho")
            assertTrue(state.unconfirmed)
            assertTrue(state.message.orEmpty().contains("Confira os pedidos de devolução"))
            assertFalse(state.requested)
        }

    @Test
    fun awaitingKeepsPollingUntilRecordedThenReportsOnceAndStops() =
        runTest {
            val source = FakeRefundRequestSource()
            val state = state(source)
            state.send()
            runCurrent()
            assertEquals(0, changes)

            advanceTimeBy(PIX_POLL_MILLIS + 1)
            runCurrent()
            assertEquals(1, source.getCalls.size)
            assertEquals(0, changes, "AWAITING_REFUND relido não chama onChanged")

            source.get = { refundRequestOf(status = "RECORDED") }
            advanceTimeBy(PIX_POLL_MILLIS)
            runCurrent()
            assertEquals(1, changes)
            assertEquals("Devolvida", state.statusText)

            val reads = source.getCalls.size
            advanceTimeBy(PIX_POLL_MILLIS * 4)
            runCurrent()
            assertEquals(reads, source.getCalls.size, "para de reler")
            assertEquals(1, changes)
        }

    @Test
    fun unallocatedExplainsAndDoesNotRereadTheFolio() =
        runTest {
            val source = FakeRefundRequestSource().apply { get = { refundRequestOf(status = "UNALLOCATED") } }
            val state = state(source)
            state.send()
            runCurrent()
            advanceTimeBy(PIX_POLL_MILLIS + 1)
            runCurrent()

            assertEquals(
                "Devolução confirmada, a alocar: alguém com turno aberto aloca em Pedidos de devolução.",
                state.result,
            )
            assertEquals(0, changes)
            assertEquals(2, listChanges, "a lista é relida ao criar e ao chegar a UNALLOCATED")
            val reads = source.getCalls.size
            advanceTimeBy(PIX_POLL_MILLIS * 3)
            runCurrent()
            assertEquals(reads, source.getCalls.size)
        }

    @Test
    fun failedShowsThePortugueseRefusalAndRereadsTheFolio() =
        runTest {
            val source =
                FakeRefundRequestSource().apply {
                    get = { refundRequestOf(status = "FAILED", failureCode = "PAYMENT_REFUND_PROVIDER_NOT_CONFIGURED") }
                }
            val state = state(source)
            state.send()
            runCurrent()
            advanceTimeBy(PIX_POLL_MILLIS + 1)
            runCurrent()

            assertEquals(
                "O provedor de pagamento não está configurado para devolver este pagamento.",
                state.result,
            )
            assertEquals(1, changes)
            assertFalse(state.result.orEmpty().contains("PAYMENT_REFUND"))
        }

    @Test
    fun failedWithUnknownCodeShowsTheGenericText() =
        runTest {
            val source =
                FakeRefundRequestSource().apply {
                    request = { _, _ -> refundRequestOf(status = "FAILED", failureCode = "CODIGO_NOVO") }
                }
            val state = state(source)
            state.send()
            runCurrent()

            assertEquals("O provedor recusou a devolução.", state.result)
            assertEquals(1, changes)
        }

    @Test
    fun lateReadAfterCloseIsDiscarded() =
        runTest {
            val gate = kotlinx.coroutines.CompletableDeferred<RefundRequest>()
            val source = FakeRefundRequestSource().apply { get = { gate.await() } }
            val state = state(source)
            state.send()
            runCurrent()
            advanceTimeBy(PIX_POLL_MILLIS + 1)
            runCurrent()
            state.close()
            gate.complete(refundRequestOf(status = "RECORDED"))
            runCurrent()

            assertEquals(0, changes)
            assertNull(state.statusText)
        }

    @Test
    fun refusalsShowTheCatalogText() =
        runTest {
            listOf(
                "REFUND_REQUEST_NOT_INTEGRATED",
                "PAYMENT_NOT_REFUNDABLE",
                "REFUND_EXCEEDS_REFUNDABLE",
                "PAYMENT_REFUND_PROVIDER_NOT_CONFIGURED",
                "UNKNOWN_PAYMENT",
            ).forEach { code ->
                val source = FakeRefundRequestSource().apply { request = { _, _ -> throw refusal(code) } }
                val state = state(source)
                state.amount = "50,00"
                state.send()
                runCurrent()
                val expected =
                    com.zeny.desktop.core.error.ErrorCatalog
                        .message(code)
                assertEquals(expected, state.message, code)
                assertFalse(state.message.orEmpty().contains(code))
                advanceTimeBy(60_000)
                runCurrent()
                assertEquals("50,00", state.amount, "o valor digitado fica: $code")
                assertEquals(REASON, state.reason)
                assertEquals(1, source.requestCalls.size, "nada é reenviado: $code")
            }
        }

    @Test
    fun shiftRequiredOffersOpenShiftAndFolioClosedNotifies() =
        runTest {
            var opened = 0
            val source =
                FakeRefundRequestSource().apply {
                    request = {
                        _,
                        _,
                        ->
                        throw refusal("CASHIER_SHIFT_REQUIRED")
                    }
                }
            val state = state(source) { opened++ }
            state.send()
            runCurrent()
            assertTrue(state.offersOpenShift)
            state.openShiftAndClose()
            assertEquals(1, opened)

            val closed = FakeRefundRequestSource().apply { request = { _, _ -> throw refusal("FOLIO_CLOSED") } }
            state(closed).send()
            runCurrent()
            assertEquals(1, closedCalls)
        }

    @Test
    fun toStringHidesReasonAndAmount() =
        runTest {
            val state = state(FakeRefundRequestSource())
            state.send()
            assertFalse(state.toString().contains(REASON))
            assertFalse(state.toString().contains("80"))
        }
}
