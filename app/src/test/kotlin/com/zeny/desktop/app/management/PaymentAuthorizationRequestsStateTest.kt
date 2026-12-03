package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PaymentProviderRequest
import com.zeny.desktop.core.facade.PaymentRequestStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val MANAGER = setOf(PAYMENTS_INTEGRATION_MANAGE)

private fun authorizationRequest(
    n: Int,
    status: String = "FAILED",
    operation: String = "START_TERMINAL_AUTHORIZATION",
) = paymentRequest(n, status = status, operation = operation, lastFailure = "VALIDATION")

/**
 * A aba "Pré-autorizações" (M8 E15): a mesma lista dos pedidos ao provedor, sobre a fila das pré-autorizações. A fila
 * dos pedidos das intenções não é tocada.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PaymentAuthorizationRequestsStateTest {
    private fun TestScope.state(
        source: FakePaymentProvidersSource,
        permissions: Set<String> = MANAGER,
    ) = PaymentProviderRequestsState(source, backgroundScope, permissions, ProviderRequestQueue.CARD_AUTHORIZATIONS)
        .also { runCurrent() }

    private fun source(vararg items: PaymentProviderRequest) =
        FakePaymentProvidersSource().apply {
            authorizationItems = items.toList()
            requestItems = listOf(paymentRequest(99))
        }

    @Test
    fun showsTheOperationsInPortugueseAndToleratesAnUnknownOne() =
        runTest {
            val rows =
                state(
                    source(
                        authorizationRequest(1),
                        authorizationRequest(2, operation = "CANCEL_TERMINAL_AUTHORIZATION"),
                        authorizationRequest(3, status = "PAUSED", operation = "NEW_OPERATION"),
                    ),
                ).rows
            assertEquals("Pré-autorização no terminal", rows[0].operation)
            assertEquals("Cancelamento da pré-autorização", rows[1].operation)
            assertEquals("Outro (NEW_OPERATION)", rows[2].operation)
            assertEquals("Falhou", rows[0].status)
            assertEquals("Outro (PAUSED)", rows[2].status)
            assertEquals("Última falha: Recusado pelo provedor (dados inválidos)", rows[0].lastFailure)
        }

    @Test
    fun readsOnlyTheAuthorizationQueue() =
        runTest {
            val source = source(authorizationRequest(1))
            val state = state(source)
            assertEquals(listOf(paymentRequestId(1)), state.rows.map { it.id })
            assertEquals(listOf<Pair<PaymentRequestStatus?, String?>>(null to null), source.authorizationReads)
            assertTrue(source.requestReads.isEmpty(), "a fila das intenções não é lida")
        }

    @Test
    fun filterIsSentToTheAuthorizationQueue() =
        runTest {
            val source = source(authorizationRequest(1), authorizationRequest(2, status = "SENT"))
            val state = state(source)
            state.chooseFilter(PaymentRequestStatus.FAILED)
            runCurrent()
            assertEquals(PaymentRequestStatus.FAILED to null, source.authorizationReads.last())
            assertEquals(listOf(paymentRequestId(1)), state.rows.map { it.id })
        }

    @Test
    fun loadMoreReadsEveryPageByTheCursor() =
        runTest {
            val source = source(*(1..5).map { authorizationRequest(it) }.toTypedArray()).apply { requestPageSize = 2 }
            val state = state(source)
            assertTrue(state.hasMore)
            state.loadMore()
            runCurrent()
            state.loadMore()
            runCurrent()
            assertFalse(state.hasMore)
            assertEquals((1..5).map { paymentRequestId(it) }, state.rows.map { it.id })
            assertEquals(listOf(null, "2", "4"), source.authorizationReads.map { it.second })
        }

    @Test
    fun retryAndDismissOnlyOnFailedAndOnTheAuthorizationQueue() =
        runTest {
            val source =
                source(
                    authorizationRequest(1),
                    authorizationRequest(2),
                    authorizationRequest(3, status = "PENDING"),
                    authorizationRequest(4, status = "SENT"),
                    authorizationRequest(5, status = "DISMISSED"),
                )
            val state = state(source)
            assertEquals(listOf(true, true, false, false, false), state.rows.map { it.canAct })
            state.retry(paymentRequestId(3))
            state.requestDismiss(paymentRequestId(4))
            runCurrent()
            assertTrue(source.authorizationRetries.isEmpty())
            assertEquals(null, state.pendingDismissal)

            state.retry(paymentRequestId(1))
            runCurrent()
            state.requestDismiss(paymentRequestId(2))
            state.confirmDismissal()
            runCurrent()
            assertEquals(listOf(paymentRequestId(1)), source.authorizationRetries)
            assertEquals(listOf(paymentRequestId(2)), source.authorizationDismissals)
            assertTrue(source.retries.isEmpty() && source.dismissals.isEmpty(), "a fila das intenções não muda")
            assertEquals(listOf("Pendente", "Encerrado"), state.rows.take(2).map { it.status })
        }

    @Test
    fun invalidTransitionAndNotFoundAppearInPortugueseAndReread() =
        runTest {
            val source = source(authorizationRequest(1))
            val state = state(source)
            source.actionFailure = ApiError.Problem(409, "PAYMENT_REQUEST_INVALID_TRANSITION", null, emptyList())
            state.retry(paymentRequestId(1))
            runCurrent()
            assertEquals(PaymentProvidersText.REQUEST_INVALID_TRANSITION, state.notice)
            assertEquals(2, source.authorizationReads.size)

            source.actionFailure = ApiError.Problem(404, "PAYMENT_REQUEST_NOT_FOUND", null, emptyList())
            state.retry(paymentRequestId(1))
            runCurrent()
            assertEquals(PaymentProvidersText.REQUEST_NOT_FOUND, state.notice)
        }

    @Test
    fun withoutIntegrationManageNothingIsReadNorActionable() =
        runTest {
            val source = source(authorizationRequest(1))
            val state = state(source, setOf(PAYMENTS_SETTINGS_MANAGE))
            assertTrue(state.rows.isEmpty())
            assertTrue(source.authorizationReads.isEmpty())
        }
}
