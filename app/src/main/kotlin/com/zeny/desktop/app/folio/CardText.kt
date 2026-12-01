package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestCard
import com.zeny.desktop.core.types.ExtensibleEnumLabels
import com.zeny.desktop.sdk.model.CardResponse
import de.quati.kotlin.util.Option

/** O que o diálogo diz da venda e se oferece "Pedir de novo" (só onde o saldo não mudou e nada ficou retido). */
internal data class CardSituation(
    val text: String,
    val canAskAgain: Boolean,
) {
    // O texto leva o terminal (ADR 0017): o toString não o mostra.
    override fun toString(): String = "CardSituation(canAskAgain=$canAskAgain)"
}

/**
 * Os textos do cartão do servidor (ADR 0017: só o que a tela mostra, nunca em log): o modo, a verificação e a linha
 * da venda dos pagamentos e da captura. Valor desconhecido vira "Outro (VALOR)".
 */
internal object CardText {
    private val modes = ExtensibleEnumLabels(mapOf("SMART_POS" to "Smart POS", "TEF" to "TEF"))
    private val verifications =
        ExtensibleEnumLabels(
            mapOf("PROVIDER_CONFIRMED" to "confirmado pelo provedor", "UNVERIFIED" to "não verificado"),
        )

    fun mode(value: String): String = modes.label(value)

    fun verification(value: String): String = verifications.label(value)

    /** "Smart POS · RECEPCAO_01 · confirmado pelo provedor" (partes nulas omitidas); sem `card`, nulo. */
    fun sale(card: CardResponse?): String? =
        card?.let {
            listOfNotNull(
                mode(it.mode),
                (it.terminalId as? Option.Some)?.value?.takeIf { terminal -> terminal.isNotBlank() },
                (it.verification as? Option.Some)?.value?.let(::verification),
            ).joinToString(" · ")
        }

    /**
     * A situação do pedido de cartão, um texto por combinação do contrato, avaliada nesta ordem (pedido, depois
     * cobrança com `held`, depois o envio). [terminal] é o apelido que o diálogo pediu, usado se o servidor não o
     * devolver. Valor desconhecido nunca lança: a cobrança desconhecida manda conferir a conta, sem pedir de novo.
     */
    fun situation(
        request: ReceiptRequest,
        terminal: String?,
    ): CardSituation {
        val card = request.card
        return when {
            request.status == "RECORDED" -> CardSituation("Pagamento registrado na conta.", false)
            request.status == "UNALLOCATED" -> CardSituation(UNALLOCATED, false)
            card == null -> CardSituation(waiting(terminal), false)
            else -> byCharge(card, terminal)
        }
    }

    private fun byCharge(
        card: ReceiptRequestCard,
        terminal: String?,
    ): CardSituation {
        val held = card.held == true
        return when (card.chargeStatus) {
            "SUCCEEDED" -> {
                succeeded(held)
            }

            "PENDING" -> {
                pending(card, terminal)
            }

            "FAILED", "EXPIRED" -> {
                ended(card.chargeStatus, held)
            }

            else -> {
                CardSituation(
                    "Situação da venda desconhecida (${card.chargeStatus}). Não cobre de novo; confira a conta.",
                    false,
                )
            }
        }
    }

    private fun succeeded(held: Boolean) =
        if (held) {
            CardSituation(SUCCEEDED_HELD, false)
        } else {
            CardSituation("Venda aprovada no terminal; registrando na conta…", false)
        }

    /** Recusada ou vencida: com a venda retida o dinheiro pode ter saído e nunca se oferece pedir de novo. */
    private fun ended(
        chargeStatus: String,
        held: Boolean,
    ) = when {
        held -> CardSituation(LOST_HELD, false)
        chargeStatus == "FAILED" -> CardSituation(REFUSED, true)
        else -> CardSituation(EXPIRED, true)
    }

    private fun pending(
        card: ReceiptRequestCard,
        terminal: String?,
    ) = when {
        card.held == true -> CardSituation(PENDING_HELD, false)
        card.requestStatus == "FAILED" -> CardSituation(NOT_SENT, true)
        card.requestStatus == "PENDING" -> CardSituation(SENDING, false)
        else -> CardSituation(waiting(card.terminalId ?: terminal), false)
    }

    private fun waiting(terminal: String?): String {
        val where = terminal?.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
        return "Aguardando a venda no terminal$where. Passe o cartão no terminal."
    }

    private const val UNALLOCATED =
        "O pagamento chegou e aguarda a alocação em \"Pedidos de recebimento\"."
    private const val SUCCEEDED_HELD =
        "Venda aprovada. O pagamento vale; a conciliação confere depois o que o adquirente mostrou."
    private const val PENDING_HELD = "A venda está em conferência. Não cobre de novo: espere a conciliação."
    private const val LOST_HELD =
        "O dinheiro pode ter saído do cartão. Confira com o adquirente antes de cobrar de novo."
    private const val REFUSED =
        "A venda foi recusada no terminal. O saldo não mudou; peça de novo se o hóspede quiser."
    private const val EXPIRED = "O pedido venceu sem venda no terminal. O saldo não mudou; peça de novo se quiser."
    private const val NOT_SENT = "O pedido não chegou ao terminal. O saldo não mudou; peça de novo."
    private const val SENDING = "Enviando o pedido ao terminal…"

    const val TITLE = "Cartão no terminal"
    const val AMOUNT_RANGE = "O valor deve ficar entre R$ 0,01 e R$ 1.000.000,00."
    const val TERMINAL_REQUIRED = "Escolha o terminal."
    const val TERMINAL_UNKNOWN = "O terminal escolhido não está mais disponível. Escolha outro."
    const val POLL_FAILED = "Não foi possível conferir o pedido agora. A tela tenta de novo em instantes."
    const val UNCONFIRMED =
        "Não foi possível confirmar o pedido no terminal. Peça de novo sem mudar nada; " +
            "se fechar, confira a conta antes de pedir de novo."
    const val SERVER_UNCONFIRMED =
        "O servidor não confirmou o pedido no terminal. Feche e confira a conta antes de pedir de novo."

    /** Os textos do "Cartão TEF" (terminal da estação); o terminal e os dados do cartão nunca vão a log (ADR 0017). */
    const val TEF_TITLE = "Cartão TEF"
    const val TEF_RECORDED = "Venda aprovada e registrada. Confirmada no terminal."
    const val TEF_DECLINED = "A venda foi recusada no terminal. O saldo não mudou."
    const val TEF_REPORTING = "Registrando a venda na conta…"
    const val TEF_NO_TERMINAL = "Esta estação não tem terminal TEF configurado."
    const val TEF_UNEXPECTED = "Não foi possível concluir a venda. Peça ao gerente que confira o terminal e a conta."
    const val TEF_UNCONFIRMED =
        "Não foi possível confirmar o pedido. Peça de novo sem mudar nada; " +
            "se fechar, confira a conta antes de pedir de novo."
    const val TEF_SERVER_UNCONFIRMED =
        "O servidor não confirmou o pedido. Feche e confira a conta antes de pedir de novo."
}
