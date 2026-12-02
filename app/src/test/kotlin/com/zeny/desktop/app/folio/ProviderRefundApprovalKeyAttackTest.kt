package com.zeny.desktop.app.folio

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.PreferencesSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.http.ApiResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.fail

private const val APPROVAL_TOKEN = "token-de-aprovacao-ataque-3317"
private const val ATTACK_WAIT_MILLIS = 10_000L
private const val ATTACK_STEP_MILLIS = 10L
private const val CREATED =
    """{"amount":"50.00","approvalId":null,"approvedBy":null,"deposit":false,"failureCode":null,""" +
        """"folioId":"60000000-0000-0000-0000-000000000001","id":"60000000-0000-0000-0000-0000000000b1",""" +
        """"method":"PIX","paymentId":"70000000-0000-0000-0000-0000000000c1",""" +
        """"provider":{"refundStatus":"PENDING","sending":"SENT"},"refundPaymentId":null,""" +
        """"requestedAt":"2026-11-30T15:00:00Z","requestedBy":"80000000-0000-0000-0000-000000000001",""" +
        """"settledAt":null,"status":"RECORDED"}"""
private const val APPROVAL_PROBLEM =
    """{"type":"about:blank","title":"Approval required","status":403,"code":"APPROVAL_REQUIRED",""" +
        """"detail":"d","action":"billing.refund-requests.create","permission":"p","resourceRef":"r"}"""

/**
 * O caminho de ponta a ponta da aprovação da devolução pelo provedor: o `ProviderRefundState` sobre a porta real do
 * `core` (`CoreConnection`) contra um servidor HTTP local. Confere os headers que de fato saem: a repetição aprovada
 * leva o `X-Approval-Token` e outra `Idempotency-Key`; o reenvio depois de erro de rede leva a mesma chave; a
 * aprovação cancelada não manda mais nada.
 */
class ProviderRefundApprovalKeyAttackTest {
    /** Uma resposta do servidor falso: `null` é a falha de gateway, de resultado desconhecido como a de rede. */
    private class Reply(
        val status: Int,
        val body: String,
    )

    private class Sent(
        val key: String?,
        val token: String?,
    )

    private class Fixture(
        replies: List<Reply?>,
    ) {
        val sent = CopyOnWriteArrayList<Sent>()
        private val queue = ConcurrentLinkedQueue(replies.map { listOf(it) })
        val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

        init {
            server.createContext("/api/v1/folios") { exchange -> handle(exchange) }
            server.start()
        }

        private fun handle(exchange: HttpExchange) {
            exchange.requestBody.use { it.readBytes() }
            if (exchange.requestMethod != "POST") {
                reply(exchange, Reply(200, CREATED))
                return
            }
            val headers = exchange.requestHeaders
            sent += Sent(headers.getFirst("Idempotency-Key"), headers.getFirst("X-Approval-Token"))
            val next = queue.poll()
            reply(exchange, if (next == null) Reply(201, CREATED) else next.single())
        }

        private fun reply(
            exchange: HttpExchange,
            reply: Reply?,
        ) {
            // `null`: o proxy na frente do servidor responde 502 sem problem+json; o resultado fica desconhecido.
            val answer = reply ?: Reply(502, "bad gateway")
            val bytes = answer.body.toByteArray()
            val type =
                when {
                    reply == null -> "text/plain"
                    answer.status >= 400 -> "application/problem+json"
                    else -> "application/json"
                }
            exchange.responseHeaders.add("Content-Type", type)
            exchange.sendResponseHeaders(answer.status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }

    /** O mesmo contrato do `ApprovalCoordinator.run`: sem token primeiro; no `APPROVAL_REQUIRED`, o token ou `null`. */
    private class Approver(
        var grant: Boolean = true,
    ) {
        val asked = AtomicInteger()

        suspend fun run(action: ApprovableAction<RefundRequest>): ApiResponse<RefundRequest>? =
            try {
                action.run(null)
            } catch (
                @Suppress("SwallowedException") e: ApiError.ApprovalRequired,
            ) {
                asked.incrementAndGet()
                if (grant) action.run(APPROVAL_TOKEN) else null
            }
    }

    private fun scenario(
        replies: List<Reply?>,
        approver: Approver,
        steps: suspend (ProviderRefundState) -> Unit,
    ): List<Sent> {
        val fixture = Fixture(replies)
        val node = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
        val scope = CoroutineScope(SupervisorJob())
        try {
            val url = checkNotNull(ServerUrl.parse("http://127.0.0.1:${fixture.server.address.port}"))
            val settings = PreferencesSettings(node)
            settings.lastLogin = "admin"
            settings.serverUrl = url.value
            CoreConnection(ZenyCore(url, settings)).use { connection ->
                val source = checkNotNull(connection.refundRequestSource())
                runBlocking {
                    val state =
                        ProviderRefundState(source, scope, FOLIO_ID.toString(), pixRow(), approver::run, null, {}, {})
                    state.reason = "Hospede desistiu"
                    steps(state)
                    state.close()
                }
            }
        } finally {
            scope.cancel()
            fixture.server.stop(0)
            node.removeNode()
        }
        return fixture.sent.toList()
    }

    /** Espera [condition]; no prazo estourado, falha dizendo onde o diálogo parou. */
    private suspend fun ProviderRefundState.until(condition: () -> Boolean) {
        val reached = withTimeoutOrNull(ATTACK_WAIT_MILLIS) { while (!condition()) delay(ATTACK_STEP_MILLIS) }
        if (reached == null) fail("o diálogo não chegou lá: $this, message=$message")
    }

    @Test
    fun unknownResultRetryKeepsTheKeyAndTheApprovedRetryCarriesTheTokenWithAnotherKey() {
        val approver = Approver()
        val sent =
            scenario(listOf(null, Reply(403, APPROVAL_PROBLEM), Reply(201, CREATED)), approver) { state ->
                state.confirm()
                state.until { state.unconfirmed && !state.busy }
                state.confirm()
                state.until { state.requested }
            }

        assertEquals(3, sent.size, "a falha de gateway, o reenvio sem token e a repetição aprovada")
        assertEquals(sent[0].key, sent[1].key, "o reenvio depois do resultado desconhecido leva a mesma chave")
        assertEquals(listOf(null, null, APPROVAL_TOKEN), sent.map { it.token })
        assertNotEquals(sent[1].key, sent[2].key, "a repetição aprovada leva outra Idempotency-Key")
        assertTrue(sent.all { !it.key.isNullOrBlank() })
        assertEquals(1, approver.asked.get())
    }

    @Test
    fun approvedRetryWithUnknownResultIsResentWithTheApprovedKeyAndTokenWithoutAskingAgain() {
        val approver = Approver()
        val sent =
            scenario(listOf(Reply(403, APPROVAL_PROBLEM), null, Reply(201, CREATED)), approver) { state ->
                state.confirm()
                state.until { state.unconfirmed && !state.busy }
                state.confirm()
                state.until { state.requested }
            }

        assertEquals(3, sent.size)
        assertNotEquals(sent[0].key, sent[1].key, "a repetição aprovada leva outra chave")
        assertEquals(
            sent[1].key,
            sent[2].key,
            "o reenvio da repetição aprovada que caiu leva a chave dela: outra chave pediria a devolução duas vezes",
        )
        assertEquals(APPROVAL_TOKEN, sent[2].token, "e o mesmo token")
        assertEquals(1, approver.asked.get(), "sem pedir a aprovação de novo")
    }

    @Test
    fun cancelledApprovalSendsNothingElseAndTheNextTryReusesTheIntent() {
        val approver = Approver(grant = false)
        val sent =
            scenario(
                listOf(Reply(403, APPROVAL_PROBLEM), Reply(403, APPROVAL_PROBLEM), Reply(201, CREATED)),
                approver,
            ) { state ->
                state.confirm()
                state.until { state.message != null && !state.busy }
                assertEquals("Aprovação cancelada. A devolução não foi pedida.", state.message)
                delay(ATTACK_WAIT_MILLIS / 20)
                assertEquals(1, approver.asked.get())
                approver.grant = true
                state.confirm()
                state.until { state.requested }
            }

        assertEquals(3, sent.size, "o cancelamento não reenviou nada")
        assertEquals(sent[0].key, sent[1].key, "o cancelamento destrava com a mesma intenção")
        assertEquals(listOf(null, null, APPROVAL_TOKEN), sent.map { it.token })
        assertNotEquals(sent[1].key, sent[2].key)
    }
}
