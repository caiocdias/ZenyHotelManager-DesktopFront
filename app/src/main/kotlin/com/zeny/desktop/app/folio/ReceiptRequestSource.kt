package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.CardReceiptInput
import com.zeny.desktop.core.facade.CardResultInput
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestInput
import com.zeny.desktop.core.facade.ReceiptRequestPage
import com.zeny.desktop.core.facade.ReceiptRequestStatus
import com.zeny.desktop.core.facade.TefReceiptInput
import com.zeny.desktop.core.http.Intent

/**
 * O que os pedidos de recebimento (Pix e cartão) da conta usam de um servidor: os pedidos, os terminais Smart POS,
 * a página (com filtro e cursor), a leitura de um pedido e a alocação. As escritas levam a `Intent` da tela. O
 * pedido traz o copia e cola, que nunca vai a log, `toString` nem disco: quem o recebe não o imprime.
 */
interface ReceiptRequestSource {
    suspend fun request(
        folioId: String,
        input: ReceiptRequestInput,
        intent: Intent,
    ): ReceiptRequest

    /** Os apelidos dos terminais Smart POS, na ordem do servidor; vazia sem provedor de cartão. */
    suspend fun cardTerminals(): List<String>

    suspend fun requestCard(
        folioId: String,
        input: CardReceiptInput,
        intent: Intent,
    ): ReceiptRequest

    /** O pedido de cartão no terminal TEF da estação (sem terminal nem validade). */
    suspend fun requestTef(
        folioId: String,
        input: TefReceiptInput,
        intent: Intent,
    ): ReceiptRequest

    /** Reporta o resultado da venda no terminal TEF; devolve o `outcome` do contrato como veio. */
    suspend fun reportCardResult(
        folioId: String,
        receiptRequestId: String,
        input: CardResultInput,
        intent: Intent,
    ): String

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
