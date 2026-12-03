package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationPage

/**
 * O que as cauções por cartão integradas da conta usam de um servidor: a página e a leitura de uma. A caução traz
 * bandeira, 4 últimos e terminal (ADR 0017), que nunca vão a log, `toString` nem disco: quem a recebe não os imprime.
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
}
