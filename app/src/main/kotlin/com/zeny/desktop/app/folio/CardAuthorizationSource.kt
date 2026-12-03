package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationInput
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.core.http.Intent

/**
 * O que as cauções por cartão integradas da conta usam de um servidor: a página, a leitura de uma e o pedido
 * Smart POS (uma `Idempotency-Key` por `Intent`). A caução traz bandeira, 4 últimos e terminal (ADR 0017), que nunca
 * vão a log, `toString` nem disco: quem a recebe não os imprime.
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
}
