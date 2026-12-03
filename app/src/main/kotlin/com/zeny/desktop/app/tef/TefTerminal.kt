package com.zeny.desktop.app.tef

import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.types.Money

/**
 * A porta do terminal TEF da estação (ADR 0017, decisão 2, e ADR 0019, item 1): passar a venda, pré-autorizar a
 * caução, capturá-la e liberá-la pelo NSU da pré-autorização, estornar a venda pelo NSU dela, e confirmar ou desfazer
 * qualquer dessas operações pelo id dela. Vive no `app`, nunca no `core`; hoje a única implementação é o
 * [TefSimulator]. Em todas, uma exceção é resultado incerto (a operação pode ter sido aprovada). O NSU da
 * pré-autorização e o da venda são dados do cartão: só em memória, nunca em log nem `toString()`.
 */
interface TefTerminal {
    suspend fun sell(sale: TefSale): TefSaleResult

    suspend fun preAuthorize(op: TefOperation): TefSaleResult

    suspend fun capture(
        op: TefOperation,
        authorizationNsu: String,
    ): TefSaleResult

    suspend fun release(
        op: TefOperation,
        authorizationNsu: String,
    ): TefSaleResult

    /**
     * Estorna a venda de NSU [saleNsu] no terminal dela ([TefOperation.terminalId], que quem chama garante ser o da
     * venda); o NSU aprovado é o do estorno, nunca o da venda.
     */
    suspend fun refund(
        op: TefOperation,
        saleNsu: String,
    ): TefSaleResult

    /** Confirma a operação [saleId] (o id de qualquer operação). */
    suspend fun confirm(saleId: String)

    /** Desfaz a operação [saleId] (o id de qualquer operação). */
    suspend fun undo(saleId: String)
}

/**
 * As operações do terminal: a venda (E03), as da caução por cartão (pré-autorização, captura e liberação) e o estorno
 * da venda (E14).
 */
enum class TefOperationKind { SALE, PRE_AUTHORIZATION, CAPTURE, RELEASE, REFUND }

/** Uma operação da caução ou um estorno pedidos ao terminal; o terminal da estação fica fora do `toString()`. */
data class TefOperation(
    val operationId: String,
    val kind: TefOperationKind,
    val amount: Money,
    val terminalId: String,
) {
    override fun toString(): String = "TefOperation(operationId=$operationId, kind=$kind, amount=$amount)"
}

/** A venda pedida ao terminal; o terminal da estação é dado da tela (ADR 0017) e não entra no `toString()`. */
data class TefSale(
    val saleId: String,
    val amount: Money,
    val method: CardMethod,
    val terminalId: String,
) {
    override fun toString(): String = "TefSale(saleId=$saleId, amount=$amount, method=$method)"
}

/** O resultado da operação no terminal; os dados do cartão nunca entram no `toString()` (ADR 0017). */
sealed interface TefSaleResult {
    data class Approved(
        val nsu: String,
        val authorizationCode: String,
        val brand: String,
        val last4: String,
        val acquirer: String?,
    ) : TefSaleResult {
        override fun toString(): String = "Approved"
    }

    data class Declined(
        val declineCode: String?,
    ) : TefSaleResult {
        override fun toString(): String = "Declined"
    }

    /** O operador desistiu antes de escolher (fechou o diálogo do simulador). */
    data object Cancelled : TefSaleResult

    /** O terminal não passou a operação. */
    data class Failed(
        val reason: String,
    ) : TefSaleResult
}
