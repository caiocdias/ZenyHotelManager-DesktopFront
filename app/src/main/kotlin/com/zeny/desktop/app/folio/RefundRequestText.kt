package com.zeny.desktop.app.folio

import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.types.ExtensibleEnumLabels

/** Os textos dos pedidos de devolução pelo provedor: a situação, a recusa e os avisos da seção. */
internal object RefundRequestText {
    const val SECTION = "Pedidos de devolução"
    const val LIST_FAILED = "Não foi possível ler os pedidos de devolução."
    const val GENERIC_FAILURE = "O provedor recusou a devolução."
    const val ALLOCATE_UNCONFIRMED =
        "Não foi possível confirmar a alocação. Aloque de novo sem mudar nada; " +
            "se sair, confira a lista antes de alocar de novo."
    const val ALLOCATE_SERVER_UNCONFIRMED =
        "O servidor não confirmou a alocação. Releia a lista e a conta antes de alocar de novo."

    const val BUTTON = "Devolver pelo provedor"
    const val DIALOG_TITLE = "Devolver pelo provedor"
    const val APPROVAL_CANCELLED = "Aprovação cancelada. A devolução não foi pedida."
    const val REQUEST_UNCONFIRMED =
        "Não foi possível confirmar o pedido de devolução. Confira os pedidos de devolução antes de pedir de novo; " +
            "para repetir o mesmo pedido, peça de novo sem mudar nada."
    const val REQUEST_SERVER_UNCONFIRMED =
        "O servidor não confirmou o pedido de devolução. Feche e confira os pedidos de devolução antes de pedir de novo."
    const val AWAITING_RESULT = "Aguardando o provedor confirmar a devolução. A situação é relida a cada 5 segundos."
    const val UNALLOCATED_RESULT =
        "Devolução confirmada, a alocar: alguém com turno aberto aloca em Pedidos de devolução."
    const val RECORDED_RESULT = "Devolução registrada na conta."
    const val POLL_FAILED = "Não foi possível reler a situação do pedido. Tentando de novo."
    const val CLIENT_REPORT_RESULT =
        "Faça o estorno no terminal desta estação antes do prazo. Sem ele, o estorno é recusado e o valor volta ao " +
            "reembolsável."
    const val TEF_UNAVAILABLE =
        "O estorno não pôde ir ao terminal desta estação (sem o terminal TEF da venda ou sem o NSU dela). Sem ele, o " +
            "prazo vence e o valor volta ao reembolsável."
    const val TEF_UNEXPECTED =
        "O estorno no terminal terminou sem resposta conhecida. Peça ao gerente que confira a conta."
    const val MANUAL_REFUND = "Reembolsar manualmente"

    /** O prazo do estorno TEF, já formatado. */
    fun deadline(formatted: String): String = "Prazo do estorno no terminal: $formatted"

    private val statuses =
        ExtensibleEnumLabels(
            mapOf(
                "AWAITING_REFUND" to "Aguardando o provedor",
                "UNALLOCATED" to "A alocar",
                "RECORDED" to "Devolvida",
                "FAILED" to "Recusada pelo provedor",
            ),
        )

    /** A situação do pedido; outra aparece como "Outro (VALOR)". */
    fun status(value: String): String = statuses.label(value)

    /** A recusa em pt-BR: o texto do catálogo, ou o genérico se o código não existe lá; sem código, `null`. */
    fun failure(code: String?): String? {
        if (code == null) return null
        return ErrorCatalog.message(code) ?: GENERIC_FAILURE
    }
}
