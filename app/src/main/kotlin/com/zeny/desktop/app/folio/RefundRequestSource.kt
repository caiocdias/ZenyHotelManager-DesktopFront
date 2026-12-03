package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.CardResultInput
import com.zeny.desktop.core.facade.ProviderRefundInput
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.http.Intent

/**
 * O que os pedidos de devolução pelo provedor da conta usam de um servidor: pedir (ação aprovável), listar, ler um
 * pedido, alocar e reportar o estorno TEF. As escritas levam a `Intent` da tela. O motivo vai só no pedido e nunca
 * volta na resposta.
 */
interface RefundRequestSource {
    fun request(
        folioId: String,
        paymentId: String,
        input: ProviderRefundInput,
        intent: Intent,
    ): ApprovableAction<RefundRequest>

    suspend fun list(folioId: String): List<RefundRequest>

    suspend fun get(
        folioId: String,
        refundRequestId: String,
    ): RefundRequest

    suspend fun allocate(
        folioId: String,
        refundRequestId: String,
        intent: Intent,
    ): RefundRequest

    /** O resultado do estorno no terminal TEF (o NSU do estorno); devolve o `outcome` como veio. */
    suspend fun reportCardResult(
        folioId: String,
        refundRequestId: String,
        input: CardResultInput,
        intent: Intent,
    ): String
}
