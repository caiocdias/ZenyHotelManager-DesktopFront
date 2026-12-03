package com.zeny.desktop.app.reception

import com.zeny.desktop.core.types.ExtensibleEnumLabels
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.MoneyInput

/** Os textos do acerto da caução no assistente de check-out. Os valores vêm do servidor e só são formatados em BRL. */
object DepositSettlementText {
    const val TITLE = "Acerto da caução"
    const val WARNING =
        "O acerto lança as diárias da noite da chegada e o late check-out marcado. Eles ficam lançados mesmo que o " +
            "hóspede desista da saída."
    const val SETTLE = "Acertar a caução"
    const val SETTLE_AGAIN = "Acertar de novo"
    const val RETRY = "Tentar de novo"
    const val ASK_RECEIVER = "Peça a quem recebe pagamentos para acertar a caução."
    const val SETTLE_FIRST = "Acerte a caução antes de concluir."
    const val WAIT_CONFIRMATION = "Aguarde a confirmação das capturas e das liberações antes de concluir."
    const val CHECK_SECTION = "Confira na seção Cauções integradas da conta."
    const val UNCONFIRMED =
        "Não foi possível confirmar o acerto. Acerte de novo sem mudar nada; " +
            "se fechar, confira a reserva antes de tentar de novo."
    const val SERVER_UNCONFIRMED =
        "O servidor não confirmou o acerto. Feche e confira a reserva antes de tentar de novo."

    const val CAPTURE_SENT = "captura enviada; aguardando a confirmação."
    const val CAPTURE_TERMINAL = "a captura é feita no terminal TEF de uma estação configurada."
    const val CAPTURE_RECORDED = "capturada e registrada na conta."
    const val CAPTURE_FAILED = "a captura foi recusada ou venceu; acerte de novo."
    const val RELEASE_SENT = "liberação pedida; aguardando a confirmação."
    const val TEF_ONLY = "A captura (ou liberação) é feita no terminal TEF de uma estação configurada."
    const val PAYMENT_NOT_FOUND = "Recebimento não encontrado; confira a conta."

    /** A sugestão cuja devolução já foi pedida e aguarda o provedor. */
    const val REFUND_AWAITING = "A devolução já foi pedida e aguarda o provedor."
    const val CAPTURE_ON_TERMINAL = "Capturar no terminal"
    const val RELEASE_ON_TERMINAL = "Liberar no terminal"
    const val REFUND_BY_PROVIDER = "Devolver pelo provedor"
    const val RELEASE_TERMINAL = "a liberação é feita no terminal TEF de uma estação configurada."

    private val modes = ExtensibleEnumLabels(mapOf("SMART_POS" to "Smart POS", "TEF" to "TEF"))
    private val actions =
        ExtensibleEnumLabels(mapOf("SERVER_RELEASE" to "Liberação", "TERMINAL_RELEASE" to "Liberação no terminal"))

    /** O modo do cartão; desconhecido, "Outro (VALOR)". */
    fun mode(value: String): String = modes.label(value)

    /** A ação da liberação; desconhecida, "Outro (VALOR)". */
    fun action(value: String): String = actions.label(value)

    /** O rótulo de uma captura: o modo e o valor. */
    fun captureLabel(
        mode: String,
        amount: Money,
    ): String = "Captura ${mode(mode)} de ${MoneyInput.format(amount)}"

    /** O rótulo de uma liberação: a ação e o modo. */
    fun releaseLabel(
        mode: String,
        action: String,
    ): String = "${action(action)} ${mode(mode)}"

    /** A linha de um item: o rótulo e a situação. */
    fun line(
        label: String,
        situation: String,
    ): String = "$label: $situation"

    /** A linha com modo ou ação desconhecidos: o que veio, e onde conferir. */
    fun unknown(label: String): String = "$label. $CHECK_SECTION"

    /** A devolução que o servidor sugere. */
    fun suggestion(amount: Money): String = "Devolução sugerida: ${MoneyInput.format(amount)}"

    /** O que as cauções e as sugestões não cobrem, como o saldo de hoje. */
    fun remaining(amount: Money): String = "Resta: ${CheckOutText.balance(amount)}"

    /** Uma linha do "aguardando" por tipo de pedido citado no `DEPOSIT_SETTLEMENT_IN_PROGRESS`. */
    fun waiting(
        cards: Int,
        receipts: Int,
        refunds: Int,
    ): List<String> =
        listOfNotNull(
            count(cards, "caução no terminal aguardando", "cauções no terminal aguardando"),
            count(receipts, "pedido de recebimento aguardando", "pedidos de recebimento aguardando"),
            count(refunds, "devolução aguardando", "devoluções aguardando"),
        )

    private fun count(
        value: Int,
        one: String,
        many: String,
    ): String? =
        when (value) {
            0 -> null
            1 -> "1 $one"
            else -> "$value $many"
        }
}
