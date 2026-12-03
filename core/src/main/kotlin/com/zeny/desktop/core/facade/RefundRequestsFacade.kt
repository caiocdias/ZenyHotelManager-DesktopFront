package com.zeny.desktop.core.facade

import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.core.types.toApi
import com.zeny.desktop.sdk.client.BillingApi
import com.zeny.desktop.sdk.model.RefundRequestProviderResponse
import com.zeny.desktop.sdk.model.RefundRequestResponse
import com.zeny.desktop.sdk.model.RequestRefundRequest
import de.quati.kotlin.util.Option
import java.math.BigDecimal
import kotlin.uuid.Uuid

private const val ALL_PAGES_SIZE = 200
private const val MAX_REASON_LENGTH = 200
private val MIN_REFUND = BigDecimal("0.01")

/** As situações do pedido de devolução no contrato, para a tela comparar sem texto solto. */
object RefundRequestStatuses {
    const val AWAITING_REFUND = "AWAITING_REFUND"
    const val UNALLOCATED = "UNALLOCATED"
    const val RECORDED = "RECORDED"
    const val FAILED = "FAILED"
}

/** O pedido de devolução pelo provedor: o valor e o motivo. O `toString()` não mostra o motivo. */
data class ProviderRefundInput(
    val amount: Money,
    val reason: String,
) {
    override fun toString(): String = "ProviderRefundInput(amount=$amount)"
}

/** O que o pedido de devolução tem de errado; a tela escolhe o texto. */
enum class ProviderRefundProblem { AMOUNT, REASON }

/** Valor positivo e motivo de 1 a 200 caracteres depois do `trim`: as regras da fachada, para a tela avisar antes. */
fun ProviderRefundInput.problems(): Set<ProviderRefundProblem> =
    buildSet {
        if (amount.amount < MIN_REFUND) add(ProviderRefundProblem.AMOUNT)
        if (reason.trim().length !in 1..MAX_REASON_LENGTH) add(ProviderRefundProblem.REASON)
    }

/** O envio do estorno TEF: o terminal estorna e o cliente reporta o resultado antes do prazo. */
const val REFUND_SENDING_CLIENT_REPORT = "CLIENT_REPORT"

/**
 * A situação da devolução no provedor e do envio; texto do contrato (enum extensível). [expiresAt] é o prazo do
 * reporte do estorno TEF (só em `CLIENT_REPORT`), como o servidor o devolveu.
 */
data class RefundRequestProvider(
    val refundStatus: String,
    val sending: String,
    val expiresAt: String? = null,
)

/** Um pedido de devolução; os enums são o texto do contrato. A resposta não traz o motivo. */
@Suppress("LongParameterList") // espelha o `RefundRequestResponse` do contrato
data class RefundRequest(
    val id: String,
    val folioId: String,
    val paymentId: String,
    val amount: Money,
    val deposit: Boolean,
    val method: String,
    val status: String,
    val provider: RefundRequestProvider?,
    val failureCode: String?,
    val refundPaymentId: String?,
    val requestedAt: String,
    val requestedBy: String,
    val settledAt: String?,
    val approvedBy: String?,
)

/**
 * Os pedidos de devolução pelo provedor de uma conta: pedir (ação aprovável), listar, ler e alocar. O pedido nunca
 * muda o saldo: o reembolso só nasce quando o servidor registra o pedido. Id que não é UUID, valor não positivo e
 * motivo fora de 1 a 200 caracteres lançam [LocalValidationException] antes da rede, sem o valor nem o motivo na
 * mensagem.
 */
class RefundRequestsFacade internal constructor(
    private val billing: BillingApi,
    private val executor: ApiExecutor,
) {
    /** Pede a devolução de parte ou de todo o [paymentId]; a repetição aprovada leva o token e uma chave nova. */
    fun request(
        folioId: String,
        paymentId: String,
        input: ProviderRefundInput,
        intent: Intent,
    ): ApprovableAction<RefundRequest> {
        val folio = idOf(folioId, "conta")
        val payment = idOf(paymentId, "pagamento")
        val problems = input.problems()
        if (problems.isNotEmpty()) throw LocalValidationException("pedido de devolução inválido: $problems")
        val body =
            RequestRefundRequest(amount = input.amount.toApi(), paymentId = payment, reason = input.reason.trim())
        val action =
            executor.approvable(intent) {
                billing.requestRefund(folio, it.requireIdempotencyKey(), it.approvalToken, body, it.headers)
            }
        return ApprovableAction { token ->
            val response = action.run(token)
            ApiResponse(response.value.toDomain(), response.etag, response.status)
        }
    }

    /** Todos os pedidos da conta, todas as páginas, na ordem do servidor. */
    suspend fun list(folioId: String): List<RefundRequest> {
        val folio = idOf(folioId, "conta")
        val pager =
            CursorPager(ALL_PAGES_SIZE) { cursor, limit ->
                val page = executor.execute { billing.listRefundRequests(folio, null, cursor, limit, it.headers) }.value
                val next = (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }
                Page(page.items.map { it.toDomain() }, next)
            }
        val all = mutableListOf<RefundRequest>()
        while (pager.hasMore) all += pager.next()
        return all
    }

    suspend fun get(
        folioId: String,
        refundRequestId: String,
    ): RefundRequest {
        val folio = idOf(folioId, "conta")
        val request = idOf(refundRequestId, "pedido")
        return executor.execute { billing.getRefundRequest(folio, request, it.headers) }.value.toDomain()
    }

    /** Registra o pedido `UNALLOCATED` na conta, no turno aberto de quem aloca; sem corpo. */
    suspend fun allocate(
        folioId: String,
        refundRequestId: String,
        intent: Intent,
    ): RefundRequest {
        val folio = idOf(folioId, "conta")
        val request = idOf(refundRequestId, "pedido")
        return executor
            .execute(intent) {
                billing.allocateRefundRequest(folio, request, it.requireIdempotencyKey(), it.headers)
            }.value
            .toDomain()
    }

    /**
     * Reporta o resultado do estorno no terminal TEF (o NSU é o **do estorno**, nunca o da venda) e devolve o
     * `outcome` do contrato como veio (valor desconhecido passa). As falhas são o `ApiError` do executor, sem
     * reclassificar; entrada fora do formato lança [LocalValidationException] antes da rede.
     */
    suspend fun reportCardResult(
        folioId: String,
        refundRequestId: String,
        input: CardResultInput,
        intent: Intent,
    ): String {
        val folio = idOf(folioId, "conta")
        val request = idOf(refundRequestId, "pedido")
        if (!input.isValid()) throw LocalValidationException("resultado de cartão inválido")
        val body = input.toRequest()
        return executor
            .execute(intent) {
                billing.reportRefundCardResult(folio, request, it.requireIdempotencyKey(), body, it.headers)
            }.value
            .outcome
    }

    private fun idOf(
        id: String,
        what: String,
    ): Uuid = Uuid.parseOrNull(id) ?: throw LocalValidationException("id de $what inválido")
}

private fun <T> Option<T?>.value(): T? = (this as? Option.Some)?.value

private fun RefundRequestProviderResponse.toDomain() = RefundRequestProvider(refundStatus, sending, expiresAt.value())

private fun RefundRequestResponse.toDomain() =
    RefundRequest(
        id = id.toString(),
        folioId = folioId.toString(),
        paymentId = paymentId.toString(),
        amount = Money.parse(amount),
        deposit = deposit,
        method = method,
        status = status,
        provider = provider.value()?.toDomain(),
        failureCode = failureCode.value(),
        refundPaymentId = refundPaymentId.value()?.toString(),
        requestedAt = requestedAt,
        requestedBy = requestedBy.toString(),
        settledAt = settledAt.value(),
        approvedBy = approvedBy.value()?.toString(),
    )
