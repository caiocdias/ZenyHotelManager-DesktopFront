package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationInput
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.Money

const val AUTHORIZATION_ID = "50000000-0000-0000-0000-0000000000b1"
const val CAPTURE_RECEIPT_ID = "50000000-0000-0000-0000-0000000000c1"

/** Uma caução integrada; os campos opcionais que os testes variam têm padrão. */
@Suppress("LongParameterList") // fixture: cada campo que os testes variam, com padrão
fun cardAuthorizationOf(
    id: String = AUTHORIZATION_ID,
    mode: String = "SMART_POS",
    status: String = "AUTHORIZED",
    amount: String = "500.00",
    capturedAmount: String = "0.00",
    releasedAmount: String = "0.00",
    validUntil: String? = "2026-12-10T15:00:00Z",
    brand: String? = "VISA",
    last4: String? = "4242",
    terminal: String? = "RECEPCAO_01",
    requestStatus: String? = null,
    held: Boolean? = null,
    releaseStatus: String? = null,
    captureReceiptRequestId: String? = null,
) = CardAuthorization(
    id = id,
    folioId = FOLIO_ID.toString(),
    mode = mode,
    status = status,
    amount = Money.parse(amount),
    capturedAmount = Money.parse(capturedAmount),
    releasedAmount = Money.parse(releasedAmount),
    validUntil = validUntil,
    reportExpiresAt = "2026-12-03T16:00:00Z",
    brand = brand,
    last4 = last4,
    terminal = terminal,
    requestStatus = requestStatus,
    held = held,
    releaseStatus = releaseStatus,
    captureReceiptRequestId = captureReceiptRequestId,
    requestedAt = "2026-12-03T15:00:00Z",
)

/** Um pedido de caução que chegou à porta: o que foi pedido e a intenção (a chave). */
class CardAuthorizationRequestCall(
    val folioId: String,
    val input: CardAuthorizationInput,
    val intent: Intent,
)

/** Uma captura que chegou à porta: a caução, o valor e a intenção (a chave). */
class CardAuthorizationCaptureCall(
    val id: String,
    val amount: Money,
    val intent: Intent,
)

/** Uma liberação que chegou à porta: a caução e a intenção (a chave). */
class CardAuthorizationReleaseCall(
    val id: String,
    val intent: Intent,
)

class FakeCardAuthorizationSource : CardAuthorizationSource {
    var pageCalls = 0
    val getCalls = mutableListOf<String>()
    val requestCalls = mutableListOf<CardAuthorizationRequestCall>()
    val captureCalls = mutableListOf<CardAuthorizationCaptureCall>()
    val releaseCalls = mutableListOf<CardAuthorizationReleaseCall>()

    var page: suspend (String?) -> CardAuthorizationPage = { CardAuthorizationPage(emptyList(), null) }
    var get: suspend (String) -> CardAuthorization = { cardAuthorizationOf(id = it) }
    var request: suspend (CardAuthorizationInput, Intent) -> CardAuthorization = { input, _ ->
        cardAuthorizationOf(
            status = "PENDING",
            amount = input.amount.toApi(),
            terminal = input.terminal,
            requestStatus = "PENDING",
        )
    }

    var capture: suspend (String, Money, Intent) -> ReceiptRequest = { _, amount, _ ->
        cardRequestOf(id = CAPTURE_RECEIPT_ID, amount = amount.toApi())
    }
    var release: suspend (String, Intent) -> CardAuthorization = { id, _ ->
        cardAuthorizationOf(id = id, releaseStatus = "PENDING")
    }

    override suspend fun page(
        folioId: String,
        cursor: String?,
    ): CardAuthorizationPage {
        pageCalls++
        return page(cursor)
    }

    override suspend fun get(
        folioId: String,
        id: String,
    ): CardAuthorization {
        getCalls += id
        return get(id)
    }

    override suspend fun requestSmartPos(
        folioId: String,
        input: CardAuthorizationInput,
        intent: Intent,
    ): CardAuthorization {
        requestCalls += CardAuthorizationRequestCall(folioId, input, intent)
        return request(input, intent)
    }

    override suspend fun capture(
        folioId: String,
        id: String,
        amount: Money,
        intent: Intent,
    ): ReceiptRequest {
        captureCalls += CardAuthorizationCaptureCall(id, amount, intent)
        return capture(id, amount, intent)
    }

    override suspend fun release(
        folioId: String,
        id: String,
        intent: Intent,
    ): CardAuthorization {
        releaseCalls += CardAuthorizationReleaseCall(id, intent)
        return release(id, intent)
    }
}
