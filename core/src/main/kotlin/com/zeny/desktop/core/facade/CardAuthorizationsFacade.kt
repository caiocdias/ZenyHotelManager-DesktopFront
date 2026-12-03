package com.zeny.desktop.core.facade

import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.client.BillingApi
import com.zeny.desktop.sdk.model.CardAuthorizationRequestResponse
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
