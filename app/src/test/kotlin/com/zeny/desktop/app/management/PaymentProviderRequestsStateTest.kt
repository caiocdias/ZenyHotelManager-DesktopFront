package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PaymentProviderRequest
import com.zeny.desktop.core.facade.PaymentRequestStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val MANAGER = setOf(PAYMENTS_INTEGRATION_MANAGE)

/** A aba "Pedidos ao provedor": a lista, o filtro, o cursor e o `retry` e `dismiss` dos que falharam. */
@OptIn(ExperimentalCoroutinesApi::class)
class PaymentProviderRequestsStateTest {
    private fun TestScope.state(
        source: FakePaymentProvidersSource,
        permissions: Set<String> = MANAGER,
    ) = PaymentProviderRequestsState(source, backgroundScope, permissions).also { runCurrent() }

    private fun source(vararg items: PaymentProviderRequest) =
        FakePaymentProvidersSource().apply { requestItems = items.toList() }

    @Test
    fun showsTheRequestInPortuguese() =
        runTest {
            val row = state(source(paymentRequest(1, sentAt = "2026-11-10T14:00:00Z"))).rows.single()
            assertEquals("Cobrança Pix", row.operation)
            assertEquals(PSP, row.provider)
            assertEquals("Falhou", row.status)
            assertEquals("Tentativas: 2", row.attempts)
            assertEquals("Próxima tentativa: 10/11/2026 12:00", row.nextAttempt)
            assertEquals("Enviado em: 10/11/2026 11:00", row.sentAt)
            assertEquals("Última falha: Provedor fora do ar", row.lastFailure)
            assertTrue(row.canAct)
        }

    @Test
    fun notSentYetSaysSo() =
        runTest {
            assertEquals("Enviado em: ainda não enviado", state(source(paymentRequest(1))).rows.single().sentAt)
        }

    @Test
    fun filterReachesTheSource() =
        runTest {
            val source = source(paymentRequest(1), paymentRequest(2, status = "SENT"))
            val state = state(source)
            state.chooseFilter(PaymentRequestStatus.SENT)
            runCurrent()
            assertEquals(
                listOf<Pair<PaymentRequestStatus?, String?>>(null to null, PaymentRequestStatus.SENT to null),
                source.requestReads,
            )
            assertEquals(listOf("Enviado"), state.rows.map { it.status })
        }

    @Test
    fun loadMoreUsesTheCursor() =
        runTest {
            val source = source(paymentRequest(1), paymentRequest(2), paymentRequest(3))
            source.requestPageSize = 2
            val state = state(source)
            assertTrue(state.hasMore)
            state.loadMore()
            runCurrent()
            assertEquals(null to "2", source.requestReads.last())
            assertEquals((1..3).map(::paymentRequestId), state.rows.map { it.id })
            assertFalse(state.hasMore)
        }

    @Test
    fun refreshRereads() =
        runTest {
            val source = source(paymentRequest(1))
            val state = state(source)
            source.requestItems = listOf(paymentRequest(1), paymentRequest(2))
            state.refresh()
            runCurrent()
            assertEquals(2, state.rows.size)
        }

    @Test
    fun unknownStatusOperationAndFailureShowOther() =
        runTest {
            val row =
                state(source(paymentRequest(1, status = "HELD", operation = "CAPTURE", lastFailure = "TIMEOUT")))
                    .rows
                    .single()
            assertEquals("Outro (HELD)", row.status)
            assertEquals("Outro (CAPTURE)", row.operation)
            assertEquals("Última falha: Outro (TIMEOUT)", row.lastFailure)
            assertFalse(row.canAct)
        }

    @Test
    fun inFlightIsExplained() =
        runTest {
            val rows = state(source(paymentRequest(1, inFlight = true), paymentRequest(2))).rows
            assertEquals(
                "Escrita em curso: o próximo envio consulta o provedor antes de repetir.",
                rows[0].inFlightNote,
            )
            assertNull(rows[1].inFlightNote)
        }

    @Test
    fun noFailureShowsNoFailureLine() =
        runTest {
            assertNull(state(source(paymentRequest(1, status = "SENT", lastFailure = null))).rows.single().lastFailure)
        }

    @Test
    fun withoutThePermissionNothingIsReadOrDone() =
        runTest {
            val source = source(paymentRequest(1))
            val state = state(source, setOf(PAYMENTS_SETTINGS_MANAGE))
            state.retry(paymentRequestId(1))
            runCurrent()
            assertTrue(source.requestReads.isEmpty())
            assertTrue(source.retries.isEmpty())
        }

    @Test
    fun retryFailedReturnsToPending() =
        runTest {
            val source = source(paymentRequest(1))
            val state = state(source)
            state.retry(paymentRequestId(1))
            runCurrent()
            assertEquals(listOf(paymentRequestId(1)), source.retries)
            assertEquals("Pendente", state.rows.single().status)
            assertFalse(state.rows.single().canAct)
            assertEquals(2, source.requestReads.size, "o sucesso relê a lista")
        }

    @Test
    fun actionsOnlyOnFailedRequests() =
        runTest {
            val source = source(paymentRequest(1, status = "SENT"))
            val state = state(source)
            state.retry(paymentRequestId(1))
            state.requestDismiss(paymentRequestId(1))
            runCurrent()
            assertTrue(source.retries.isEmpty())
            assertNull(state.pendingDismissal)
        }

    @Test
    fun dismissAsksConfirmationAndCancelSendsNothing() =
        runTest {
            val source = source(paymentRequest(1))
            val state = state(source)
            state.requestDismiss(paymentRequestId(1))
            runCurrent()
            assertEquals(paymentRequestId(1), state.pendingDismissal)
            assertTrue(source.dismissals.isEmpty())
            state.cancelDismissal()
            runCurrent()
            assertNull(state.pendingDismissal)
            assertTrue(source.dismissals.isEmpty())
            state.requestDismiss(paymentRequestId(1))
            state.confirmDismissal()
            runCurrent()
            assertEquals(listOf(paymentRequestId(1)), source.dismissals)
            assertEquals("Encerrado", state.rows.single().status)
        }

    @Test
    fun invalidTransitionShowsPortugueseAndRereads() =
        runTest {
            val source = source(paymentRequest(1))
            val state = state(source)
            source.actionFailure = ApiError.Problem(409, "PAYMENT_REQUEST_INVALID_TRANSITION", null, emptyList())
            source.requestItems = listOf(paymentRequest(1, status = "SENT"))
            state.retry(paymentRequestId(1))
            runCurrent()
            assertEquals("Só um pedido que falhou pode ser reenviado ou encerrado.", state.notice)
            assertEquals("Enviado", state.rows.single().status)
            assertEquals(2, source.requestReads.size)
        }

    @Test
    fun notFoundShowsPortugueseAndRereads() =
        runTest {
            val source = source(paymentRequest(1))
            val state = state(source)
            source.actionFailure = ApiError.Problem(404, "PAYMENT_REQUEST_NOT_FOUND", null, emptyList())
            source.requestItems = emptyList()
            state.dismiss(paymentRequestId(1))
            runCurrent()
            assertEquals("O pedido ao provedor não foi encontrado.", state.notice)
            assertTrue(state.rows.isEmpty())
            assertEquals(2, source.requestReads.size)
        }

    @Test
    fun networkFailureDoesNotRetryAndRereads() =
        runTest {
            val source = source(paymentRequest(1))
            val state = state(source)
            source.actionFailure = ApiError.Network(IOException("caiu"))
            state.retry(paymentRequestId(1))
            runCurrent()
            assertEquals(1, source.retries.size, "não repete sozinho")
            assertEquals(2, source.requestReads.size, "relê para ver o que valeu")
            assertEquals(PaymentProvidersText.REQUEST_UNCONFIRMED, state.notice)
        }

    @Test
    fun definitiveRefusalShowsTheCatalogMessageWithoutRereading() =
        runTest {
            val source = source(paymentRequest(1))
            val state = state(source)
            val denied = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            source.actionFailure = denied
            state.retry(paymentRequestId(1))
            runCurrent()
            assertEquals(denied.userMessage, state.notice)
            assertEquals(1, source.requestReads.size)
        }

    @Test
    fun doubleClickRetriesOnce() =
        runTest {
            val source = source(paymentRequest(1))
            source.actionGate = CompletableDeferred()
            val state = state(source)
            state.retry(paymentRequestId(1))
            state.retry(paymentRequestId(1))
            state.dismiss(paymentRequestId(1))
            runCurrent()
            source.actionGate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.retries.size)
            assertEquals(0, source.dismissals.size)
        }

    @Test
    fun doubleClickDismissesOnce() =
        runTest {
            val source = source(paymentRequest(1))
            source.actionGate = CompletableDeferred()
            val state = state(source)
            state.dismiss(paymentRequestId(1))
            state.dismiss(paymentRequestId(1))
            state.retry(paymentRequestId(1))
            runCurrent()
            source.actionGate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.dismissals.size)
            assertEquals(0, source.retries.size)
        }

    @Test
    fun readFailureShowsTheMessage() =
        runTest {
            val denied = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val state = state(FakePaymentProvidersSource().also { it.requestsFailure = denied })
            assertEquals(denied.userMessage, state.error)
        }

    @Test
    fun failedFilterReadDoesNotKeepTheOldFiltersRows() =
        runTest {
            val source = source(paymentRequest(1), paymentRequest(2))
            val state = state(source)
            assertEquals(2, state.rows.size)
            source.requestsFailure = ApiError.Network(IOException("caiu"))
            state.chooseFilter(PaymentRequestStatus.SENT)
            runCurrent()
            assertTrue(state.rows.isEmpty(), "as linhas do filtro anterior não ficam sob o filtro novo")
            assertFalse(state.hasMore)
        }
}
