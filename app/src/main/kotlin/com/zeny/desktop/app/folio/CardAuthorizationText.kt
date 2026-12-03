package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.CardAuthorization

/**
 * Os textos pt-BR das cauções integradas: a situação e o "o que fazer" de cada linha (ADR 0017: só o que a tela
 * mostra). Valor desconhecido de qualquer enum do servidor tem texto próprio e nunca lança.
 */
internal object CardAuthorizationText {
    const val TITLE = "Cauções integradas"
    const val REQUEST = "Caução no terminal"
    const val EMPTY = "Nenhuma caução integrada nesta conta."
    const val READ_FAILED = "Não foi possível ler as cauções integradas."

    private const val PENDING = "PENDING"
    private const val SENT = "SENT"
    private const val AUTHORIZED = "AUTHORIZED"

    private val situations =
        mapOf(
            PENDING to "Aguardando o terminal",
            AUTHORIZED to "Autorizada",
            "DECLINED" to "Recusada",
            "EXPIRED" to "Vencida",
            "CAPTURED" to "Capturada",
            "RELEASED" to "Liberada",
        )
    private val statusGuidance =
        mapOf(
            AUTHORIZED to "Valor retido no cartão até a validade; capture ou libere.",
            "DECLINED" to "O cartão recusou a caução; peça outra se quiser.",
            "EXPIRED" to "A caução venceu sem captura.",
            "CAPTURED" to "O valor capturado entrou na conta; a sobra foi liberada.",
            "RELEASED" to "Nada foi cobrado.",
        )
    private const val UNKNOWN_SITUATION = "Situação não reconhecida"
    private const val UNKNOWN_GUIDANCE = "Leia a conta de novo; se continuar, avise o suporte."
    private const val HELD = "Segura à espera da conciliação: não peça outra caução neste cartão."

    private val requestGuidance =
        mapOf(
            PENDING to "Enviando ao terminal; o servidor repete o envio.",
            SENT to "Conclua no terminal.",
            "FAILED" to "O envio ao terminal falhou; peça outra caução.",
            "DISMISSED" to "O envio ao terminal falhou; peça outra caução.",
        )
    private const val UNKNOWN_REQUEST = "Envio ao terminal em situação não reconhecida."

    private val releaseGuidance =
        mapOf(
            PENDING to "Liberação sendo enviada ao terminal.",
            SENT to "Liberação enviada; aguardando a confirmação do provedor.",
            "FAILED" to
                "A liberação não foi enviada: o valor continua retido até o reenvio em Gestão › Pedidos ao provedor.",
            "DISMISSED" to
                "A liberação não foi enviada: o valor continua retido até o reenvio em Gestão › Pedidos ao provedor.",
        )
    private const val CAPTURE_IN_FLIGHT = "Captura enviada; aguardando a confirmação do provedor."
    private const val UNKNOWN_RELEASE = "Liberação em situação não reconhecida."

    fun mode(value: String): String =
        when (value) {
            "SMART_POS" -> "Smart POS"
            "TEF" -> "TEF"
            else -> "Outro terminal"
        }

    fun situation(item: CardAuthorization): String = situations[item.status] ?: UNKNOWN_SITUATION

    /**
     * O que fazer e o que se passa com o terminal, nesta ordem: o texto do `status`; o do `requestStatus` (só com o
     * `status` `PENDING`); o de `held` (só `true`); o do `releaseStatus` (só com o `status` `AUTHORIZED`).
     */
    fun guidance(item: CardAuthorization): List<String> =
        listOfNotNull(
            when {
                captureInFlight(item) -> CAPTURE_IN_FLIGHT
                item.status in situations -> statusGuidance[item.status]
                else -> UNKNOWN_GUIDANCE
            },
            item.requestStatus?.takeIf { item.status == PENDING }?.let { requestGuidance[it] ?: UNKNOWN_REQUEST },
            HELD.takeIf { item.held == true },
            item.releaseStatus?.takeIf { item.status == AUTHORIZED }?.let { releaseGuidance[it] ?: UNKNOWN_RELEASE },
        )

    /** A caução ainda muda sozinha: aguarda o terminal, ou está autorizada com a liberação a caminho. */
    fun isMoving(item: CardAuthorization): Boolean =
        item.status == PENDING ||
            (item.status == AUTHORIZED && (item.releaseStatus in setOf(PENDING, SENT) || captureInFlight(item)))

    /** A captura foi pedida e o provedor ainda não confirmou: a caução segue `AUTHORIZED` com o pedido dela. */
    fun captureInFlight(item: CardAuthorization): Boolean =
        item.status == AUTHORIZED && item.captureReceiptRequestId != null
}
