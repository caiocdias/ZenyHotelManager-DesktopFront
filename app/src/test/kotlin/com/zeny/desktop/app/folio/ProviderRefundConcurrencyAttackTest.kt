package com.zeny.desktop.app.folio

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.http.ApiResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ataques de concorrência à devolução pelo provedor: a releitura de 5 s contra o `close()`, o pedido em voo contra o
 * segundo clique, o reenvio de mesma chave contra a chamada anterior e o "Alocar" contra a releitura da lista.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProviderRefundConcurrencyAttackTest {
    private var changes = 0
    private var listChanges = 0

    private suspend fun approve(action: ApprovableAction<RefundRequest>): ApiResponse<RefundRequest>? =
        try {
            action.run(null)
        } catch (
            @Suppress("SwallowedException") e: ApiError.ApprovalRequired,
        ) {
            action.run("tok")
        }

    private fun TestScope.state(source: FakeRefundRequestSource) =
        ProviderRefundState(
            source,
            backgroundScope,
            FOLIO_ID.toString(),
            pixRow(),
            ::approve,
            null,
            { changes++ },
            {},
            { listChanges++ },
        ).also { it.reason = "Hospede desistiu" }

    @Test
    fun aSecondConfirmWhileTheRequestIsInFlightSendsNothing() =
        runTest {
            val gate = CompletableDeferred<RefundRequest>()
            val source = FakeRefundRequestSource().apply { request = { _, _ -> gate.await() } }
            val state = state(source)

            state.confirm()
            runCurrent()
            state.confirm()
            state.confirm()
            runCurrent()
            gate.complete(refundRequestOf(status = "RECORDED"))
            runCurrent()

            assertEquals(1, source.requestCalls.size)
            assertEquals(1, changes)
        }

    @Test
    fun theRetryWaitsForTheFailedCallAndReusesItsKey() =
        runTest {
            val gate = CompletableDeferred<RefundRequest>()
            var attempt = 0
            val source =
                FakeRefundRequestSource().apply {
                    request = { _, _ ->
                        if (attempt++ == 0) {
                            gate.await()
                        } else {
                            refundRequestOf(status = "RECORDED")
                        }
                    }
                }
            val state = state(source)

            state.confirm()
            runCurrent()
            state.confirm()
            runCurrent()
            assertEquals(1, source.requestCalls.size, "a repetição não sai com a primeira ainda em voo")

            gate.completeExceptionally(ApiError.Network(IOException("sem rede")))
            runCurrent()
            assertTrue(state.unconfirmed)
            state.confirm()
            runCurrent()

            val (first, second) = source.requestCalls
            assertEquals(first.intent.key, second.intent.key)
            assertTrue(state.requested)
        }

    @Test
    fun noReadHappensAfterCloseAndAFailedLateReadLeavesNoWarning() =
        runTest {
            val gate = CompletableDeferred<RefundRequest>()
            val source = FakeRefundRequestSource().apply { get = { gate.await() } }
            val state = state(source)
            state.confirm()
            runCurrent()
            advanceTimeBy(PIX_POLL_MILLIS + 1)
            runCurrent()
            assertEquals(1, source.getCalls.size, "a primeira releitura está em voo")

            state.close()
            gate.completeExceptionally(ApiError.Network(IOException("sem rede")))
            runCurrent()
            advanceTimeBy(PIX_POLL_MILLIS * 4)
            runCurrent()

            assertEquals(1, source.getCalls.size, "nenhuma releitura depois de fechar")
            assertNull(state.pollWarning)
            assertNull(state.statusText)
            assertEquals(0, changes)
        }

    @Test
    fun readsNeverOverlapWhenTheProviderIsSlow() =
        runTest {
            var inFlight = 0
            var maxInFlight = 0
            val source =
                FakeRefundRequestSource().apply {
                    get = {
                        inFlight++
                        maxInFlight = maxOf(maxInFlight, inFlight)
                        kotlinx.coroutines.delay(PIX_POLL_MILLIS * 3)
                        inFlight--
                        refundRequestOf()
                    }
                }
            val state = state(source)
            state.confirm()
            runCurrent()
            advanceTimeBy(PIX_POLL_MILLIS * 10)
            runCurrent()
            state.close()

            assertEquals(1, maxInFlight, "uma leitura por vez")
            assertTrue(source.getCalls.size >= 2)
        }

    @Test
    fun allocateClickedAgainAfterAListRereadWhileInFlightStillSendsOnce() =
        runTest {
            val gate = CompletableDeferred<RefundRequest>()
            val source =
                FakeRefundRequestSource().apply {
                    list = { listOf(refundRequestOf(id = "u", status = "UNALLOCATED")) }
                    allocate = { _, _ -> gate.await() }
                }
            var folioRereads = 0
            val section =
                RefundRequestsState(source, backgroundScope, FOLIO_ID.toString(), true, null, { folioRereads++ })
            section.reload()
            runCurrent()

            section.allocate(section.rows.single())
            runCurrent()
            section.reload()
            runCurrent()
            section.allocate(section.rows.single())
            runCurrent()
            assertEquals(1, source.allocateCalls.size, "a linha relida é o mesmo pedido em voo")

            source.list = { listOf(refundRequestOf(id = "u", status = "RECORDED")) }
            gate.complete(refundRequestOf(id = "u", status = "RECORDED"))
            runCurrent()

            assertEquals(1, folioRereads, "a alocação e a releitura que vê RECORDED relêem a conta uma vez só")
        }
}
