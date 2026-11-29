package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestInput
import com.zeny.desktop.core.facade.ReceiptRequestPage
import com.zeny.desktop.core.facade.ReceiptRequestStatus
import com.zeny.desktop.core.http.Intent

/**
 * O que os pedidos de recebimento (Pix) da conta usam de um servidor: o pedido, a página (com filtro e cursor), a
 * leitura de um pedido e a alocação. As escritas levam a `Intent` da tela. O pedido traz o copia e cola, que nunca
 * vai a log, `toString` nem disco: quem o recebe não o imprime.
 */
interface ReceiptRequestSource {
    suspend fun request(
        folioId: String,
        input: ReceiptRequestInput,
        intent: Intent,
    ): ReceiptRequest

    suspend fun page(
        folioId: String,
        status: ReceiptRequestStatus?,
        cursor: String?,
    ): ReceiptRequestPage

    suspend fun get(
        folioId: String,
        id: String,
    ): ReceiptRequest

    suspend fun allocate(
        folioId: String,
        id: String,
        intent: Intent,
    ): ReceiptRequest
}
