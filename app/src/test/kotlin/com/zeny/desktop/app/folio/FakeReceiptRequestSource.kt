package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.facade.CardReceiptInput
import com.zeny.desktop.core.facade.CardResultInput
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestCard
import com.zeny.desktop.core.facade.ReceiptRequestInput
import com.zeny.desktop.core.facade.ReceiptRequestPage
import com.zeny.desktop.core.facade.ReceiptRequestPix
import com.zeny.desktop.core.facade.ReceiptRequestStatus
import com.zeny.desktop.core.facade.TefReceiptInput
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.Money

const val PIX_COPY_AND_PASTE = "00020126580014br.gov.bcb.pix-segredo-do-copia-e-cola-7741"
const val PIX_REQUEST_ID = "50000000-0000-0000-0000-0000000000a1"

@Suppress("LongParameterList") // fixture: cada campo que os testes variam, com padrão
fun receiptRequestOf(
    id: String = PIX_REQUEST_ID,
    amount: String = "150.00",
    status: String = "AWAITING_PAYMENT",
    copyAndPaste: String? = PIX_COPY_AND_PASTE,
    chargeStatus: String = "PENDING",
    requestStatus: String = "PENDING",
    held: Boolean = false,
    expiresAt: String = "2026-11-29T15:30:00Z",
) = ReceiptRequest(
    id = id,
    folioId = FOLIO_ID.toString(),
    amount = Money.parse(amount),
    deposit = false,
    method = "PIX",
    status = status,
    requestedAt = "2026-11-29T15:00:00Z",
    requestedBy = USER_ID.toString(),
    confirmedAt = null,
    paymentId = null,
    pix = ReceiptRequestPix("TX123", copyAndPaste, expiresAt, chargeStatus, requestStatus, held),
)

/** Um pedido de cartão no terminal (`CREDIT_CARD`; `card` no lugar do Pix), com o terminal do cartão programável. */
@Suppress("LongParameterList") // fixture: cada campo que os testes variam, com padrão
fun cardRequestOf(
    id: String = PIX_REQUEST_ID,
    amount: String = "150.00",
    status: String = "AWAITING_PAYMENT",
    method: String = "CREDIT_CARD",
    mode: String = "SMART_POS",
    chargeStatus: String = "PENDING",
    terminalId: String? = "RECEPCAO_01",
    acquirer: String? = "ADQUIRENTE_X",
    verification: String? = null,
    held: Boolean? = false,
    requestStatus: String? = "PENDING",
) = receiptRequestOf(id = id, amount = amount, status = status).copy(
    method = method,
    pix = null,
    card = ReceiptRequestCard(mode, chargeStatus, held, requestStatus, terminalId, acquirer, verification),
)

/** Um pedido de cartão feito ao falso: a conta, a entrada e a `Intent` da tela. */
data class CardRequestCall(
    val folioId: String,
    val input: CardReceiptInput,
    val intent: Intent,
)

/** Um pedido TEF feito ao falso: a conta, a entrada e a `Intent` da tela. */
data class TefRequestCall(
    val folioId: String,
    val input: TefReceiptInput,
    val intent: Intent,
)

/** Um reporte de resultado TEF feito ao falso: a conta, o pedido, o corpo e a `Intent` da tela. */
data class CardResultCall(
    val folioId: String,
    val receiptRequestId: String,
    val input: CardResultInput,
    val intent: Intent,
)

/** Uma escrita pedida ao falso: a conta, a entrada e a `Intent` da tela. */
data class RequestCall(
    val folioId: String,
    val input: ReceiptRequestInput,
    val intent: Intent,
)

class FakeReceiptRequestSource : ReceiptRequestSource {
    val requestCalls = mutableListOf<RequestCall>()
    val getCalls = mutableListOf<String>()
    var pageCalls = 0
    val allocateCalls = mutableListOf<Pair<String, Intent>>()
    var inFlightReads = 0
    var maxInFlightReads = 0

    val cardCalls = mutableListOf<CardRequestCall>()
    val cardCallsByKey = mutableMapOf<String, Int>()
    var cardTerminalCalls = 0

    val tefCalls = mutableListOf<TefRequestCall>()
    val reportCalls = mutableListOf<CardResultCall>()

    /** O pedido TEF: devolve o pedido ou lança o `ApiError` programado. */
    var requestTef: suspend (TefReceiptInput, Intent) -> ReceiptRequest = { input, _ ->
        cardRequestOf(
            method = if (input.method == CardMethod.CREDIT) "CREDIT_CARD" else "DEBIT_CARD",
            mode = "TEF",
            terminalId = null,
            acquirer = null,
        )
    }

    /** O reporte: devolve o `outcome` ou lança o `ApiError` programado. */
    var reportCardResult: suspend (CardResultCall) -> String = { "RECORDED" }

    var terminals: suspend () -> List<String> = { emptyList() }
    var requestCard: suspend (CardReceiptInput, Intent) -> ReceiptRequest = { input, _ ->
        cardRequestOf(method = if (input.method == CardMethod.CREDIT) "CREDIT_CARD" else "DEBIT_CARD")
    }

    var request: suspend (ReceiptRequestInput, Intent) -> ReceiptRequest = { _, _ -> receiptRequestOf() }
    var get: suspend (String) -> ReceiptRequest = { receiptRequestOf() }
    var page: suspend (
        ReceiptRequestStatus?,
        String?,
    ) -> ReceiptRequestPage = { _, _ -> ReceiptRequestPage(emptyList(), null) }
    var allocate: suspend (String, Intent) -> ReceiptRequest = { _, _ -> receiptRequestOf(status = "RECORDED") }

    override suspend fun request(
        folioId: String,
        input: ReceiptRequestInput,
        intent: Intent,
    ): ReceiptRequest {
        requestCalls += RequestCall(folioId, input, intent)
        return request(input, intent)
    }

    override suspend fun cardTerminals(): List<String> {
        cardTerminalCalls++
        return terminals()
    }

    override suspend fun requestCard(
        folioId: String,
        input: CardReceiptInput,
        intent: Intent,
    ): ReceiptRequest {
        cardCalls += CardRequestCall(folioId, input, intent)
        cardCallsByKey.merge(intent.key, 1, Int::plus)
        return requestCard(input, intent)
    }

    override suspend fun requestTef(
        folioId: String,
        input: TefReceiptInput,
        intent: Intent,
    ): ReceiptRequest {
        tefCalls += TefRequestCall(folioId, input, intent)
        return requestTef(input, intent)
    }

    override suspend fun reportCardResult(
        folioId: String,
        receiptRequestId: String,
        input: CardResultInput,
        intent: Intent,
    ): String {
        val call = CardResultCall(folioId, receiptRequestId, input, intent)
        reportCalls += call
        return reportCardResult(call)
    }

    override suspend fun page(
        folioId: String,
        status: ReceiptRequestStatus?,
        cursor: String?,
    ): ReceiptRequestPage {
        pageCalls++
        return page(status, cursor)
    }

    override suspend fun get(
        folioId: String,
        id: String,
    ): ReceiptRequest {
        getCalls += id
        inFlightReads++
        maxInFlightReads = maxOf(maxInFlightReads, inFlightReads)
        try {
            return get(id)
        } finally {
            inFlightReads--
        }
    }

    override suspend fun allocate(
        folioId: String,
        id: String,
        intent: Intent,
    ): ReceiptRequest {
        allocateCalls += id to intent
        return allocate(id, intent)
    }
}
