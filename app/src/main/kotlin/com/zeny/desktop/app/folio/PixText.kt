package com.zeny.desktop.app.folio

import com.zeny.desktop.core.types.ExtensibleEnumLabels

/** Os textos de "Pedir Pix": os rótulos das três situações (pedido, cobrança e envio) e os avisos do diálogo. */
internal object PixText {
    const val TITLE = "Pedir Pix"
    const val SUBMIT = "Pedir Pix"
    const val AMOUNT_RANGE = "O valor deve ficar entre R$ 0,01 e R$ 1.000.000,00."
    const val EXPIRY_RANGE = "A validade deve ser um número inteiro de 1 a 10080 minutos."
    const val UNCONFIRMED =
        "Não foi possível confirmar o pedido de Pix. Peça de novo sem mudar nada; " +
            "se fechar, confira a conta antes de pedir de novo."
    const val SERVER_UNCONFIRMED =
        "O servidor não confirmou o pedido de Pix. Feche e confira a conta antes de pedir de novo."
    const val PENDING_COPY_AND_PASTE =
        "O provedor ainda não devolveu o copia e cola. A tela confere de novo em instantes."
    const val HELD = "O pagamento está em conferência: o valor já chegou e aguarda a conciliação."
    const val CONFIRMED = "Pagamento confirmado pelo provedor; registrando na conta…"
    const val POLL_FAILED = "Não foi possível conferir o pedido agora. A tela tenta de novo em instantes."
    const val COPIED = "O copia e cola foi para a área de transferência."

    const val LIST_FAILED = "Não foi possível ler os pedidos de recebimento."
    const val ALLOCATE_FOLIO_CLOSED = "A conta está encerrada. Reabra a conta (Reabrir conta) e aloque de novo."
    const val ALLOCATE_UNCONFIRMED =
        "Não foi possível confirmar a alocação. Aloque de novo sem mudar nada; " +
            "se sair, confira a lista antes de alocar de novo."
    const val ALLOCATE_SERVER_UNCONFIRMED =
        "O servidor não confirmou a alocação. Releia a lista e a conta antes de alocar de novo."

    private val requestStatuses =
        ExtensibleEnumLabels(
            mapOf(
                "AWAITING_PAYMENT" to "Aguardando pagamento",
                "UNALLOCATED" to "A alocar",
                "RECORDED" to "Registrado na conta",
            ),
        )
    private val chargeStatuses =
        ExtensibleEnumLabels(
            mapOf(
                "PENDING" to "Pendente",
                "SUCCEEDED" to "Paga",
                "FAILED" to "Recusada",
                "EXPIRED" to "Vencida",
            ),
        )
    private val sendStatuses =
        ExtensibleEnumLabels(
            mapOf(
                "PENDING" to "Enviando ao provedor",
                "SENT" to "Enviado",
                "FAILED" to "Falhou",
                "DISMISSED" to "Encerrado",
            ),
        )

    /** A situação do pedido (`AWAITING_PAYMENT`, `UNALLOCATED`, `RECORDED`); outra aparece como "Outro (VALOR)". */
    fun requestStatus(value: String): String = requestStatuses.label(value)

    /** A situação da cobrança Pix (`PENDING`, `SUCCEEDED`, `FAILED`, `EXPIRED`). */
    fun chargeStatus(value: String): String = chargeStatuses.label(value)

    /** A situação do envio da cobrança ao provedor (`PENDING`, `SENT`, `FAILED`, `DISMISSED`). */
    fun sendStatus(value: String): String = sendStatuses.label(value)

    /** A forma do pedido ("Pix", "Cartão de crédito", "Cartão de débito"); desconhecida, "Outro (VALOR)". */
    fun method(value: String): String = FolioText.paymentMethod(value)
}
