package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.client.FrontdeskApi
import com.zeny.desktop.sdk.model.CheckOutRequest
import com.zeny.desktop.sdk.model.DepositSettlementFolioResponse
import com.zeny.desktop.sdk.model.DepositSettlementRequest
import de.quati.kotlin.util.Option
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.setBody
import io.ktor.client.utils.EmptyContent
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.DateTimeException
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.uuid.Uuid

private const val FOLIO_BALANCE_NOT_ZERO = "FOLIO_BALANCE_NOT_ZERO"
private const val LATE_ALREADY_POSTED = "LATE_CHECK_OUT_ALREADY_POSTED"
private const val SETTLEMENT_IN_PROGRESS = "DEPOSIT_SETTLEMENT_IN_PROGRESS"
private val HOUR_MINUTE: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** O late check-out oferecido pela política vigente: o horário limite em `HH:mm` e o valor, como o servidor cotou. */
data class LateCheckOutQuote(
    val limitTime: String,
    val fee: Money,
)

/** O saldo de uma conta que impede o check-out, como o servidor mandou; o `number` identifica a conta na tela. */
data class FolioDue(
    val folioId: String,
    val number: String,
    val balance: Money,
)

/** A captura do acerto numa conta; `mode` é o texto do servidor (enum extensível). */
data class SettlementCapture(
    val cardAuthorizationRequestId: String,
    val receiptRequestId: String,
    val mode: String,
    val amount: Money,
)

/** A liberação do acerto numa conta; `mode` e `action` são o texto do servidor (enum extensível). */
data class SettlementRelease(
    val cardAuthorizationRequestId: String,
    val mode: String,
    val action: String,
)

/** A devolução que o servidor sugere para um pagamento da conta. */
data class RefundSuggestion(
    val paymentId: String,
    val amount: Money,
)

/** O que o acerto fez numa conta, como o servidor mandou: saldo, capturas, liberações, sugestões e o que resta. */
data class SettlementFolio(
    val folioId: String,
    val number: String,
    val balance: Money,
    val captures: List<SettlementCapture>,
    val releases: List<SettlementRelease>,
    val refundSuggestions: List<RefundSuggestion>,
    val remaining: Money,
)

/** O desfecho do acerto da caução: feito, aguardando pedidos em curso (`409`) ou o late já lançado (`409`). */
sealed interface DepositSettlementResult {
    data class Settled(
        val folios: List<SettlementFolio>,
        val latePosted: Boolean,
    ) : DepositSettlementResult

    data class InProgress(
        val cardAuthorizationRequestIds: List<String>,
        val receiptRequestIds: List<String>,
        val refundRequestIds: List<String>,
    ) : DepositSettlementResult

    data class LateAlreadyPosted(
        val postedFee: Money,
    ) : DepositSettlementResult
}

/** O desfecho do check-out: concluído, o saldo devido por conta e o total, ou o late já lançado. */
sealed interface CheckOutResult {
    data object Done : CheckOutResult

    /** `409 LATE_CHECK_OUT_ALREADY_POSTED`: o late que o servidor já lançou. */
    data class LateAlreadyPosted(
        val postedFee: Money,
    ) : CheckOutResult

    data class BalanceDue(
        val folios: List<FolioDue>,
        val total: Money,
    ) : CheckOutResult
}

/**
 * O check-out da reserva hospedada e a cotação do late check-out. O check-out leva `Idempotency-Key` pela `Intent`; o
 * front não calcula saldo, devido, total nem late. Um `id` que não é UUID lança `IllegalArgumentException` antes de ir
 * à rede, sem o valor na mensagem.
 */
class CheckOutFacade internal constructor(
    private val frontdesk: FrontdeskApi,
    private val executor: ApiExecutor,
) {
    /**
     * O late check-out da cotação, ou `null` quando não é oferecido ou vem sem valor ou sem horário. Valor ou horário
     * ilegível é resposta incompatível; a causa leva só o tipo da falha.
     */
    suspend fun lateCheckOutQuote(reservationId: String): LateCheckOutQuote? {
        val id = idOf(reservationId)
        val late = executor.execute { frontdesk.getEarlyLateQuote(id, it.headers) }.value.lateCheckOut
        val fee = (late.fee as? Option.Some)?.value
        val limitTime = (late.limitTime as? Option.Some)?.value
        if (!late.offered || fee == null || limitTime == null) return null
        return try {
            LateCheckOutQuote(LocalTime.parse(limitTime).format(HOUR_MINUTE), Money.parse(fee))
        } catch (e: DateTimeException) {
            throw ApiError.IncompatibleResponse(ResponseFormatException(e))
        } catch (e: IllegalArgumentException) {
            throw ApiError.IncompatibleResponse(ResponseFormatException(e))
        }
    }

    /**
     * Faz o check-out; sem [lateFee], vai sem corpo. `409 FOLIO_BALANCE_NOT_ZERO` com `folios` e `total` legíveis vira
     * [CheckOutResult.BalanceDue] (resposta definitiva); ilegíveis, a `ApiError.Problem` original sobe, com o texto do
     * catálogo. As outras falhas sobem como `ApiError`.
     */
    suspend fun checkOut(
        reservationId: String,
        lateFee: Money?,
        intent: Intent,
    ): CheckOutResult {
        val id = idOf(reservationId)
        val request = lateFee?.let { CheckOutRequest(lateCheckOutFee = Option.Some(it.toApi())) }
        return try {
            executor.execute(intent) {
                val block = if (request == null) withoutBody(it.headers) else it.headers
                frontdesk.checkOutReservation(id, it.requireIdempotencyKey(), request, block)
            }
            CheckOutResult.Done
        } catch (e: ApiError.Problem) {
            when (e.code) {
                FOLIO_BALANCE_NOT_ZERO -> balanceDueOf(e.extensions)
                LATE_ALREADY_POSTED -> e.extensions.money("postedFee")?.let(CheckOutResult::LateAlreadyPosted)
                else -> null
            } ?: throw e
        }
    }

    /**
     * O acerto da caução antes do check-out; sem [lateFee], vai sem corpo. `409 DEPOSIT_SETTLEMENT_IN_PROGRESS` e
     * `409 LATE_CHECK_OUT_ALREADY_POSTED` legíveis viram resultado; ilegíveis, a `ApiError.Problem` original sobe. Um
     * valor ilegível na resposta é `ApiError.IncompatibleResponse`.
     */
    suspend fun settleDeposit(
        reservationId: String,
        lateFee: Money?,
        intent: Intent,
    ): DepositSettlementResult {
        val id = idOf(reservationId)
        val request = lateFee?.let { DepositSettlementRequest(lateCheckOutFee = Option.Some(it.toApi())) }
        return try {
            val response =
                executor
                    .execute(intent) {
                        val block = if (request == null) withoutBody(it.headers) else it.headers
                        frontdesk.settleStayDeposit(id, it.requireIdempotencyKey(), request, block)
                    }.value
            try {
                DepositSettlementResult.Settled(
                    response.folios.map(::settlementFolioOf),
                    (response.latePostingId as? Option.Some)?.value != null,
                )
            } catch (e: IllegalArgumentException) {
                throw ApiError.IncompatibleResponse(ResponseFormatException(e))
            }
        } catch (e: ApiError.Problem) {
            when (e.code) {
                SETTLEMENT_IN_PROGRESS -> inProgressOf(e.extensions)
                LATE_ALREADY_POSTED -> e.extensions.money("postedFee")?.let(DepositSettlementResult::LateAlreadyPosted)
                else -> null
            } ?: throw e
        }
    }

    /** Ausente é lista vazia; item que não é UUID, ou lista que não é lista, invalida o aguardando inteiro. */
    private fun inProgressOf(extensions: JsonObject): DepositSettlementResult.InProgress? {
        val card = extensions.ids("cardAuthorizationRequestIds")
        val receipts = extensions.ids("receiptRequestIds")
        val refunds = extensions.ids("refundRequestIds")
        return if (card == null || receipts == null || refunds == null) {
            null
        } else {
            DepositSettlementResult.InProgress(card, receipts, refunds)
        }
    }

    /** Qualquer parte ausente ou ilegível invalida o devido inteiro: nenhum valor é inventado nem omitido. */
    private fun balanceDueOf(extensions: JsonObject): CheckOutResult.BalanceDue? {
        val folios = (extensions["folios"] as? JsonArray)?.map { (it as? JsonObject)?.let(::folioDueOf) }
        val total = extensions.money("total")
        return if (total == null || folios.isNullOrEmpty() || null in folios) {
            null
        } else {
            CheckOutResult.BalanceDue(folios.filterNotNull(), total)
        }
    }

    private fun folioDueOf(item: JsonObject): FolioDue? {
        val folioId = item.string("folioId")?.takeIf { Uuid.parseOrNull(it) != null }
        val number = item.string("number")?.takeIf { it.isNotBlank() }
        val balance = item.money("balance")
        return if (folioId != null && number != null && balance != null) FolioDue(folioId, number, balance) else null
    }

    private fun idOf(id: String): Uuid =
        Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id de reserva inválido")
}

private fun settlementFolioOf(folio: DepositSettlementFolioResponse) =
    SettlementFolio(
        folioId = folio.folioId.toString(),
        number = folio.number,
        balance = Money.parse(folio.balance),
        captures =
            folio.captures.map {
                SettlementCapture(
                    it.cardAuthorizationRequestId.toString(),
                    it.receiptRequestId.toString(),
                    it.mode,
                    Money.parse(it.amount),
                )
            },
        releases =
            folio.releases.map { SettlementRelease(it.cardAuthorizationRequestId.toString(), it.mode, it.action) },
        refundSuggestions =
            folio.refundSuggestions.map { RefundSuggestion(it.paymentId.toString(), Money.parse(it.amount)) },
        remaining = Money.parse(folio.remaining),
    )

private fun JsonObject.ids(key: String): List<String>? {
    val element = this[key] ?: return emptyList()
    val items = (element as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
    return if (items == null || items.any { it == null || Uuid.parseOrNull(it) == null }) {
        null
    } else {
        items.filterNotNull()
    }
}

/** O `sdk` manda o `null` como JSON; o corpo é opcional, então a chamada sem late vai sem corpo e sem tipo. */
private fun withoutBody(headers: HttpRequestBuilder.() -> Unit): HttpRequestBuilder.() -> Unit =
    {
        headers()
        setBody(EmptyContent)
        this.headers.remove(HttpHeaders.ContentType)
    }

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.money(key: String): Money? =
    string(key)?.let {
        try {
            Money.parse(it)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
