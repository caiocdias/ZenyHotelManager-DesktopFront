package com.zeny.desktop.core.facade

import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.client.BillingApi
import com.zeny.desktop.sdk.model.CaptureCardAuthorizationRequest
import com.zeny.desktop.sdk.model.CardAuthorizationRequestResponse
import com.zeny.desktop.sdk.model.CardRequest
import com.zeny.desktop.sdk.model.RequestCardAuthorizationRequest
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

/**
 * Uma caução por cartão integrada na conta; [mode], [status], [requestStatus] e [releaseStatus] são o texto do
 * contrato (enum extensível). O NSU e o código de autorização não são mapeados. [brand], [last4] e [terminal] são
 * dados da tela (ADR 0017): o `toString()` não os mostra.
 */
@Suppress("LongParameterList") // espelha o `CardAuthorizationRequestResponse` do contrato
data class CardAuthorization(
    val id: String,
    val folioId: String,
    val mode: String,
    val status: String,
    val amount: Money,
    val capturedAmount: Money,
    val releasedAmount: Money,
    val validUntil: String?,
    val reportExpiresAt: String,
    val brand: String?,
    val last4: String?,
    val terminal: String?,
    val requestStatus: String?,
    val held: Boolean?,
    val releaseStatus: String?,
    val captureReceiptRequestId: String?,
    val requestedAt: String,
) {
    override fun toString(): String =
        "CardAuthorization(id=$id, mode=$mode, status=$status, amount=$amount, capturedAmount=$capturedAmount, " +
            "releasedAmount=$releasedAmount, requestStatus=$requestStatus, held=$held, releaseStatus=$releaseStatus)"
}

/** Uma página de cauções integradas; [nextCursor] nulo é a última. */
data class CardAuthorizationPage(
    val items: List<CardAuthorization>,
    val nextCursor: String?,
)

/** O pedido de caução no terminal Smart POS: valor e apelido do [terminal] (da lista do servidor). */
data class CardAuthorizationInput(
    val amount: Money,
    val terminal: String,
) {
    // O terminal é dado da tela (ADR 0017): o toString não o mostra.
    override fun toString(): String = "CardAuthorizationInput(amount=$amount)"
}

/** Valor de 0,01 a 1.000.000,00 e terminal `^[A-Z0-9_-]{1,32}$`: as regras da fachada, para a tela avisar antes. */
fun CardAuthorizationInput.problems(): Set<CardReceiptProblem> =
    buildSet {
        if (amount.amount < MIN_AMOUNT || amount.amount > MAX_AMOUNT) add(CardReceiptProblem.AMOUNT)
        if (!TERMINAL_PATTERN.matches(terminal)) add(CardReceiptProblem.TERMINAL)
    }

/** O pedido da caução no terminal TEF da estação: só o valor; sem terminal (é o do reporte). */
data class TefCardAuthorizationInput(
    val amount: Money,
)

/** Valor de 0,01 a 1.000.000,00: a regra da fachada, para a tela avisar antes. */
fun TefCardAuthorizationInput.problems(): Set<CardReceiptProblem> =
    buildSet { if (amount.amount < MIN_AMOUNT || amount.amount > MAX_AMOUNT) add(CardReceiptProblem.AMOUNT) }

private const val PAGE_SIZE = 200

/**
 * As cauções por cartão integradas de uma conta (`card-authorization-requests`): a página (até 200 por vez, com
 * cursor) e a leitura de uma. `id` que não é UUID lança [LocalValidationException] antes da rede.
 */
class CardAuthorizationsFacade internal constructor(
    private val billing: BillingApi,
    private val executor: ApiExecutor,
) {
    suspend fun page(
        folioId: String,
        cursor: String? = null,
    ): CardAuthorizationPage {
        val folio = idOf(folioId, "conta")
        val page =
            executor.execute { billing.listCardAuthorizationRequests(folio, cursor, PAGE_SIZE, it.headers) }.value
        val next = (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }
        return CardAuthorizationPage(page.items.map { it.toDomain() }, next)
    }

    suspend fun get(
        folioId: String,
        id: String,
    ): CardAuthorization {
        val folio = idOf(folioId, "conta")
        val authorization = idOf(id, "caução")
        return executor
            .execute { billing.getCardAuthorizationRequest(folio, authorization, it.headers) }
            .value
            .toDomain()
    }

    /** O pedido da caução no terminal Smart POS; a validade é a do modo no servidor (sem `expiresInMinutes`). */
    suspend fun requestSmartPos(
        folioId: String,
        input: CardAuthorizationInput,
        intent: Intent,
    ): CardAuthorization {
        val folio = idOf(folioId, "conta")
        val problems = input.problems()
        if (problems.isNotEmpty()) throw LocalValidationException("pedido de caução inválido: $problems")
        val body =
            RequestCardAuthorizationRequest(
                amount = input.amount.toApi(),
                card =
                    CardRequest(
                        mode = CardRequest.Mode.SMART_POS,
                        terminal = Option.Some(input.terminal),
                    ),
            )
        return executor
            .execute(intent) { billing.requestCardAuthorization(folio, it.requireIdempotencyKey(), body, it.headers) }
            .value
            .toDomain()
    }

    /** O pedido da caução no terminal TEF da estação (`card.mode` `TEF`, sem `terminal` nem validade). */
    suspend fun requestTef(
        folioId: String,
        input: TefCardAuthorizationInput,
        intent: Intent,
    ): CardAuthorization {
        val folio = idOf(folioId, "conta")
        val problems = input.problems()
        if (problems.isNotEmpty()) throw LocalValidationException("pedido de caução inválido: $problems")
        val body =
            RequestCardAuthorizationRequest(
                amount = input.amount.toApi(),
                card = CardRequest(mode = CardRequest.Mode.TEF),
            )
        return executor
            .execute(intent) { billing.requestCardAuthorization(folio, it.requireIdempotencyKey(), body, it.headers) }
            .value
            .toDomain()
    }

    /**
     * O NSU da pré-autorização, lido só aqui (nunca no `page()` nem no `get()`); nulo se o servidor não o traz.
     * É dado do cartão (ADR 0017): quem o recebe só o guarda em memória, até a chamada ao terminal.
     */
    suspend fun authorizationNsu(
        folioId: String,
        id: String,
    ): String? {
        val folio = idOf(folioId, "conta")
        val authorization = idOf(id, "caução")
        return executor
            .execute { billing.getCardAuthorizationRequest(folio, authorization, it.headers) }
            .value
            .nsu
            .value()
    }

    /**
     * Reporta o resultado da pré-autorização no terminal TEF e devolve o `outcome` como veio (desconhecido passa).
     * As falhas são o `ApiError` do executor, sem reclassificar.
     */
    suspend fun reportAuthorizationResult(
        folioId: String,
        id: String,
        input: CardResultInput,
        intent: Intent,
    ): String {
        val folio = idOf(folioId, "conta")
        val authorization = idOf(id, "caução")
        if (!input.isValid()) throw LocalValidationException("resultado de cartão inválido")
        val body = input.toRequest()
        return executor
            .execute(intent) {
                billing.reportCardAuthorizationResult(
                    folio,
                    authorization,
                    it.requireIdempotencyKey(),
                    body,
                    it.headers,
                )
            }.value
            .outcome
    }

    /** Reporta o resultado da liberação no terminal TEF; o `outcome` e as falhas como no reporte da pré-autorização. */
    suspend fun reportReleaseResult(
        folioId: String,
        id: String,
        input: CardResultInput,
        intent: Intent,
    ): String {
        val folio = idOf(folioId, "conta")
        val authorization = idOf(id, "caução")
        if (!input.isValid()) throw LocalValidationException("resultado de cartão inválido")
        val body = input.toRequest()
        return executor
            .execute(intent) {
                billing.reportCardAuthorizationRelease(
                    folio,
                    authorization,
                    it.requireIdempotencyKey(),
                    body,
                    it.headers,
                )
            }.value
            .outcome
    }

    /**
     * A captura, total ou parcial, da caução `AUTHORIZED`: devolve o pedido de recebimento dela (`AWAITING_PAYMENT`),
     * que a tela acompanha até o pagamento. Valor fora de 0,01 a 1.000.000,00 lança [LocalValidationException].
     */
    suspend fun capture(
        folioId: String,
        id: String,
        amount: Money,
        intent: Intent,
    ): ReceiptRequest {
        val folio = idOf(folioId, "conta")
        val authorization = idOf(id, "caução")
        if (amount.amount < MIN_AMOUNT || amount.amount > MAX_AMOUNT) {
            throw LocalValidationException("valor da captura inválido")
        }
        val body = CaptureCardAuthorizationRequest(amount = amount.toApi())
        return executor
            .execute(intent) {
                billing.captureCardAuthorization(folio, authorization, it.requireIdempotencyKey(), body, it.headers)
            }.value
            .toDomain()
    }

    /** A liberação (sem corpo) da caução `AUTHORIZED`: devolve a caução, que segue `AUTHORIZED` até a verificação. */
    suspend fun release(
        folioId: String,
        id: String,
        intent: Intent,
    ): CardAuthorization {
        val folio = idOf(folioId, "conta")
        val authorization = idOf(id, "caução")
        return executor
            .execute(intent) {
                billing.releaseCardAuthorization(folio, authorization, it.requireIdempotencyKey(), it.headers)
            }.value
            .toDomain()
    }

    private fun idOf(
        id: String,
        what: String,
    ): Uuid = Uuid.parseOrNull(id) ?: throw LocalValidationException("id de $what inválido")
}

private fun <T> Option<T?>.value(): T? = (this as? Option.Some)?.value

private fun CardAuthorizationRequestResponse.toDomain() =
    CardAuthorization(
        id = id.toString(),
        folioId = folioId.toString(),
        mode = mode,
        status = status,
        amount = Money.parse(amount),
        capturedAmount = Money.parse(capturedAmount),
        releasedAmount = Money.parse(releasedAmount),
        validUntil = validUntil.value(),
        reportExpiresAt = reportExpiresAt,
        brand = brand.value(),
        last4 = last4.value(),
        terminal = terminal.value(),
        requestStatus = requestStatus.value(),
        held = held.value(),
        releaseStatus = releaseStatus.value(),
        captureReceiptRequestId = captureReceiptRequestId.value()?.toString(),
        requestedAt = requestedAt,
    )
