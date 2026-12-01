package com.zeny.desktop.app.folio

import com.zeny.desktop.core.types.ExtensibleEnumLabels
import com.zeny.desktop.sdk.model.CardResponse
import de.quati.kotlin.util.Option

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
}
