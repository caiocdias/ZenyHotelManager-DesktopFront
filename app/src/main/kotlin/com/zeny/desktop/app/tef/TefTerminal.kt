package com.zeny.desktop.app.tef

import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.types.Money

/**
 * A porta do terminal TEF da estação (ADR 0017, decisão 2): passar a venda, confirmar e desfazer. Vive no `app`, nunca
 * no `core`; hoje a única implementação é o [TefSimulator].
 */
interface TefTerminal {
    /** Passa a venda; uma exceção aqui é resultado incerto (a venda pode ter sido aprovada). */
    suspend fun sell(sale: TefSale): TefSaleResult

    suspend fun confirm(saleId: String)

    suspend fun undo(saleId: String)
}

/** As operações do terminal: a venda (E03) e as da caução por cartão (pré-autorização, captura e liberação). */
enum class TefOperationKind { SALE, PRE_AUTHORIZATION, CAPTURE, RELEASE }

/** Uma operação da caução pedida ao terminal; o terminal da estação é dado da tela e não entra no `toString()`. */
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

/** O resultado da venda no terminal; os dados do cartão nunca entram no `toString()` (ADR 0017). */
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

    /** O terminal não passou a venda. */
    data class Failed(
        val reason: String,
    ) : TefSaleResult
}
