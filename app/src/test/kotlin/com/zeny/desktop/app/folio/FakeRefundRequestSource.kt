package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.CardResultInput
import com.zeny.desktop.core.facade.ProviderRefundInput
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.facade.RefundRequestProvider
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.Money

const val REFUND_REQUEST_ID = "60000000-0000-0000-0000-0000000000b1"
const val REFUND_PAYMENT_ID = "70000000-0000-0000-0000-0000000000c1"

@Suppress("LongParameterList") // fixture: cada campo que os testes variam, com padrão
fun refundRequestOf(
    id: String = REFUND_REQUEST_ID,
    paymentId: String = REFUND_PAYMENT_ID,
    amount: String = "40.00",
    status: String = "AWAITING_REFUND",
    method: String = "PIX",
    failureCode: String? = null,
) = RefundRequest(
    id = id,
    folioId = FOLIO_ID.toString(),
    paymentId = paymentId,
    amount = Money.parse(amount),
    deposit = false,
    method = method,
    status = status,
    provider = RefundRequestProvider("PENDING", "SENT"),
    failureCode = failureCode,
    refundPaymentId = null,
    requestedAt = "2026-11-29T15:00:00Z",
    requestedBy = USER_ID.toString(),
    settledAt = null,
    approvedBy = null,
)

/** Um pedido de devolução feito ao falso: a conta, o pagamento, a entrada e a `Intent` da tela. */
data class ProviderRefundCall(
    val folioId: String,
    val paymentId: String,
    val input: ProviderRefundInput,
    val intent: Intent,
)

/** A porta dos pedidos de devolução com respostas programáveis; guarda as chamadas, as chaves e os tokens. */
class FakeRefundRequestSource : RefundRequestSource {
    val requestCalls = mutableListOf<ProviderRefundCall>()
    var listCalls = 0
    val getCalls = mutableListOf<String>()
    val allocateCalls = mutableListOf<Pair<String, Intent>>()

    /** Os tokens de aprovação com que cada ação pedida foi executada (`null`: a primeira tentativa). */
    val approvalTokens = mutableListOf<String?>()

    var request: suspend (ProviderRefundCall, String?) -> RefundRequest = { _, _ -> refundRequestOf() }
    var list: suspend () -> List<RefundRequest> = { emptyList() }
    var get: suspend (String) -> RefundRequest = { refundRequestOf() }
    var allocate: suspend (String, Intent) -> RefundRequest = { id, _ -> refundRequestOf(id = id, status = "RECORDED") }

    /** Os reportes do estorno TEF: o pedido, o corpo e a `Intent` de cada tentativa. */
    val reportCalls = mutableListOf<Triple<String, CardResultInput, Intent>>()
    var report: suspend (CardResultInput, Intent) -> String = { _, _ -> "RECORDED" }

    override fun request(
        folioId: String,
        paymentId: String,
        input: ProviderRefundInput,
        intent: Intent,
    ): ApprovableAction<RefundRequest> {
        val call = ProviderRefundCall(folioId, paymentId, input, intent)
        requestCalls += call
        return ApprovableAction { token ->
            approvalTokens += token
            val value = request(call, token)
            ApiResponse(value, null, 200)
        }
    }

    override suspend fun list(folioId: String): List<RefundRequest> {
        listCalls++
        return list()
    }

    override suspend fun get(
        folioId: String,
        refundRequestId: String,
    ): RefundRequest {
        getCalls += refundRequestId
        return get(refundRequestId)
    }

    override suspend fun allocate(
        folioId: String,
        refundRequestId: String,
        intent: Intent,
    ): RefundRequest {
        allocateCalls += refundRequestId to intent
        return allocate(refundRequestId, intent)
    }

    override suspend fun reportCardResult(
        folioId: String,
        refundRequestId: String,
        input: CardResultInput,
        intent: Intent,
    ): String {
        reportCalls += Triple(refundRequestId, input, intent)
        return report(input, intent)
    }
}
