package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.PaymentProviderRequest
import com.zeny.desktop.core.facade.PaymentRequestStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val FAILED = "FAILED"
private const val INVALID_TRANSITION = "PAYMENT_REQUEST_INVALID_TRANSITION"
private const val REQUEST_NOT_FOUND = "PAYMENT_REQUEST_NOT_FOUND"

/**
 * A fila de pedidos ao provedor que a aba lê: a das intenções de pagamento (`/payment-provider-requests`, M7 E14) ou
 * a das pré-autorizações (`/card-authorization-provider-requests`, M8 E15). As duas têm a mesma forma e as mesmas
 * regras (`retry` e `dismiss` só em `FAILED`).
 */
enum class ProviderRequestQueue { PAYMENTS, CARD_AUTHORIZATIONS }

/** Uma linha da aba "Pedidos ao provedor": o texto já em pt-BR e o que a situação permite. */
data class PaymentRequestRow(
    val id: String,
    val operation: String,
    val provider: String,
    val status: String,
    val attempts: String,
    val nextAttempt: String,
    val sentAt: String,
    val lastFailure: String?,
    val inFlightNote: String?,
    val canAct: Boolean,
)

/**
 * A aba "Pedidos ao provedor": os pedidos por situação, do mais antigo ao mais novo como o servidor devolve, com
 * "Carregar mais" pelo cursor. "Reenviar" e "Encerrar" só existem nos `FAILED` e com `payments.integration.manage`;
 * "Encerrar" pede confirmação. Uma ação por pedido de cada vez (duplo clique manda uma requisição). O sucesso e a
 * recusa de situação ou de pedido releem a lista; o resultado incerto avisa e relê, sem repetir sozinho. A resposta
 * de uma leitura superada é descartada. A lista não depende do provedor escolhido: o contrato não filtra por ele.
 * [queue] escolhe a fila; a aba "Pré-autorizações" usa a mesma tela sobre a das pré-autorizações.
 */
@Suppress("TooManyFunctions") // uma função por ação da tela
class PaymentProviderRequestsState(
    private val source: PaymentProvidersSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val queue: ProviderRequestQueue = ProviderRequestQueue.PAYMENTS,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val canManage = PAYMENTS_INTEGRATION_MANAGE in permissions
    private var generation = 0
    private var closed = false
    private var zone: ZoneId? = null
    private var cursor: String? = null
    private val busy = mutableSetOf<String>()

    var filter by mutableStateOf<PaymentRequestStatus?>(null)
        private set
    var rows by mutableStateOf<List<PaymentRequestRow>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** O pedido cujo encerramento espera a confirmação. */
    var pendingDismissal by mutableStateOf<String?>(null)
        private set

    /** O aviso da última ação recusada ou incerta. */
    var notice by mutableStateOf<String?>(null)
        private set

    init {
        refresh()
    }

    /** Relê a primeira página da situação escolhida. */
    fun refresh() {
        if (!canRead()) return
        val mine = ++generation
        loading = true
        error = null
        cursor = null
        hasMore = false
        ownScope.launch { readPage(mine, null, append = false) }
    }

    fun chooseFilter(choice: PaymentRequestStatus?) {
        filter = choice
        rows = emptyList()
        notice = null
        refresh()
    }

    /** A próxima página da mesma situação. */
    fun loadMore() {
        val next = cursor
        if (loading || next == null || !canRead()) return
        val mine = ++generation
        loading = true
        error = null
        ownScope.launch { readPage(mine, next, append = true) }
    }

    /** Devolve o pedido que falhou à fila de envio. */
    fun retry(id: String) =
        act(id) {
            when (queue) {
                ProviderRequestQueue.PAYMENTS -> source.retryRequest(id)
                ProviderRequestQueue.CARD_AUTHORIZATIONS -> source.retryAuthorizationRequest(id)
            }
        }

    /** Pede a confirmação de encerrar: o encerramento é terminal. A tela chama este; [dismiss] age direto. */
    fun requestDismiss(id: String) {
        if (!allowed(id)) return
        notice = null
        pendingDismissal = id
    }

    fun cancelDismissal() {
        pendingDismissal = null
    }

    /** Encerra o pedido que a pessoa confirmou. */
    fun confirmDismissal() {
        val id = pendingDismissal ?: return
        pendingDismissal = null
        dismiss(id)
    }

    /** Encerra o pedido. */
    fun dismiss(id: String) =
        act(id) {
            when (queue) {
                ProviderRequestQueue.PAYMENTS -> source.dismissRequest(id)
                ProviderRequestQueue.CARD_AUTHORIZATIONS -> source.dismissAuthorizationRequest(id)
            }
        }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "PaymentProviderRequestsState(queue=$queue, rows=${rows.size}, loading=$loading)"

    private fun canRead() = canManage && !closed

    private fun allowed(id: String) = canRead() && rows.any { it.id == id && it.canAct }

    private fun act(
        id: String,
        call: suspend () -> PaymentProviderRequest,
    ) {
        if (!allowed(id) || !busy.add(id)) return
        notice = null
        ownScope.launch {
            try {
                call()
                currentCoroutineContext().ensureActive()
                reread()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                failed(e.asApiError())
            } finally {
                busy.remove(id)
            }
        }
    }

    private suspend fun failed(failure: ApiError) {
        val local = localNotice((failure as? ApiError.Problem)?.code)
        when {
            local != null -> {
                notice = local
                reread()
            }

            classifyWriteFailure(failure) == WriteFailure.DEFINITIVE -> {
                notice = failure.userMessage
            }

            else -> {
                notice = PaymentProvidersText.REQUEST_UNCONFIRMED
                reread()
            }
        }
    }

    /** Os textos locais dos dois códigos que o catálogo diz de "cobrança" (a E15 os usa). */
    private fun localNotice(code: String?): String? =
        when (code) {
            INVALID_TRANSITION -> PaymentProvidersText.REQUEST_INVALID_TRANSITION
            REQUEST_NOT_FOUND -> PaymentProvidersText.REQUEST_NOT_FOUND
            else -> null
        }

    private suspend fun reread() {
        val mine = ++generation
        readPage(mine, null, append = false)
    }

    private suspend fun readPage(
        mine: Int,
        from: String?,
        append: Boolean,
    ) {
        try {
            val at = hotelZone()
            val page =
                when (queue) {
                    ProviderRequestQueue.PAYMENTS -> source.requests(filter, from)
                    ProviderRequestQueue.CARD_AUTHORIZATIONS -> source.authorizationRequests(filter, from)
                }
            currentCoroutineContext().ensureActive()
            if (mine != generation) return
            val fresh = page.items.map { rowOf(it, at) }
            rows = if (append) rows + fresh else fresh
            cursor = page.nextCursor
            hasMore = page.nextCursor != null
            loading = false
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            if (mine != generation) return
            error = e.asApiError().userMessage
            loading = false
        }
    }

    private fun rowOf(
        item: PaymentProviderRequest,
        at: ZoneId?,
    ) = PaymentRequestRow(
        id = item.id,
        operation = PaymentProvidersText.operation(item.operation),
        provider = item.provider,
        status = PaymentProvidersText.status(item.status),
        attempts = PaymentProvidersText.attempts(item.attempts),
        nextAttempt = PaymentProvidersText.nextAttempt(item.nextAttemptAt, at),
        sentAt = PaymentProvidersText.sentAt(item.sentAt, at),
        lastFailure = item.lastFailure?.let(PaymentProvidersText::requestFailure),
        inFlightNote = PaymentProvidersText.IN_FLIGHT_NOTE.takeIf { item.inFlight },
        canAct = canManage && item.status == FAILED,
    )

    /** O fuso do hotel, lido uma vez com sucesso; sem ele, o do computador. */
    private suspend fun hotelZone(): ZoneId? {
        zone?.let { return it }
        return readOr(null) { source.hotelZone() }?.also { zone = it } ?: ZoneId.systemDefault()
    }
}
