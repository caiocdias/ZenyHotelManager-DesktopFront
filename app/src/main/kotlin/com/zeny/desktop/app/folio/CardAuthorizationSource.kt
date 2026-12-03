package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationInput
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.Money

/**
 * O que as cauções por cartão integradas da conta usam de um servidor: a página, a leitura de uma, o pedido
 * Smart POS, a captura (devolve o pedido de recebimento dela) e a liberação (uma `Idempotency-Key` por `Intent`).
 * A caução traz bandeira, 4 últimos e terminal (ADR 0017), que nunca vão a log, `toString` nem disco: quem a recebe
 * não os imprime.
 */
interface CardAuthorizationSource {
    suspend fun page(
        folioId: String,
        cursor: String?,
    ): CardAuthorizationPage

    suspend fun get(
        folioId: String,
        id: String,
    ): CardAuthorization

    suspend fun requestSmartPos(
        folioId: String,
        input: CardAuthorizationInput,
        intent: Intent,
    ): CardAuthorization

    suspend fun capture(
        folioId: String,
        id: String,
        amount: Money,
        intent: Intent,
    ): ReceiptRequest

    suspend fun release(
        folioId: String,
        id: String,
        intent: Intent,
    ): CardAuthorization
}
