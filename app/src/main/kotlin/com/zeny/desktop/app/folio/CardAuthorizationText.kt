package com.zeny.desktop.app.folio

import com.zeny.desktop.app.tef.TefOperationKind
import com.zeny.desktop.core.facade.CardAuthorization

/**
 * Os textos pt-BR das cauções integradas: a situação e o "o que fazer" de cada linha (ADR 0017: só o que a tela
 * mostra). Valor desconhecido de qualquer enum do servidor tem texto próprio e nunca lança.
 */
internal object CardAuthorizationText {
    const val TITLE = "Cauções integradas"
    const val REQUEST = "Caução no terminal"
    const val REQUEST_TEF = "Caução TEF"
    const val NO_NSU = "Não foi possível ler os dados da pré-autorização. Peça ao gerente que confira a caução."
    const val CHANGED = "A caução mudou de situação; confira a seção."
    const val UNEXPECTED = "Não foi possível concluir a operação. Peça ao gerente que confira o terminal e a conta."
    const val TEF_ROW_NOTE =
        "A captura e a liberação desta caução são feitas no terminal TEF de uma estação configurada."
    const val TEF_CAPTURE_PENDING =
        "Captura no terminal TEF sem confirmação. Se ela não for concluída, o pedido vence sozinho e a caução " +
            "volta a aceitar captura ou liberação."
    const val EMPTY = "Nenhuma caução integrada nesta conta."
    const val READ_FAILED = "Não foi possível ler as cauções integradas."

    private const val TEF = "TEF"
    private val RETRYABLE_CHARGES = setOf("FAILED", "EXPIRED")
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
            TEF -> "TEF"
            else -> "Outro terminal"
        }

    fun situation(item: CardAuthorization): String = situations[item.status] ?: UNKNOWN_SITUATION

    /** O texto de "Operação registrada" de cada operação TEF da caução. */
    fun recorded(kind: TefOperationKind): String =
        when (kind) {
            TefOperationKind.PRE_AUTHORIZATION -> "Caução aprovada e registrada. Confirmada no terminal."
            TefOperationKind.CAPTURE -> "Captura aprovada e registrada. Confirmada no terminal."
            TefOperationKind.RELEASE -> "Liberação registrada. Confirmada no terminal."
            TefOperationKind.SALE -> "Venda aprovada e registrada. Confirmada no terminal."
            TefOperationKind.REFUND -> "Estorno aprovado e registrado. Confirmado no terminal."
        }

    /** O texto de "registrando na conta" de cada operação TEF da caução. */
    fun reporting(kind: TefOperationKind): String =
        when (kind) {
            TefOperationKind.PRE_AUTHORIZATION -> "Registrando a caução na conta…"
            TefOperationKind.CAPTURE -> "Registrando a captura na conta…"
            TefOperationKind.RELEASE -> "Registrando a liberação na conta…"
            TefOperationKind.SALE -> "Registrando a venda na conta…"
            TefOperationKind.REFUND -> "Registrando o estorno na conta…"
        }

    /** O nome da operação no simulador do terminal. */
    fun prompt(kind: TefOperationKind): String =
        when (kind) {
            TefOperationKind.PRE_AUTHORIZATION -> "Caução"
            TefOperationKind.CAPTURE -> "Captura da caução"
            TefOperationKind.RELEASE -> "Liberação da caução"
            TefOperationKind.SALE -> "Venda"
            TefOperationKind.REFUND -> "Estorno da venda"
        }

    /**
     * O que fazer e o que se passa com o terminal, nesta ordem: o texto do `status`; o do `requestStatus` (só com o
     * `status` `PENDING`); o de `held` (só `true`); o do `releaseStatus` (só com o `status` `AUTHORIZED`). Na linha
     * TEF com captura pedida, [tefCharge] é o `chargeStatus` do pedido de recebimento dela (`null` se não foi lido).
     */
    fun guidance(
        item: CardAuthorization,
        tefCharge: String? = null,
    ): List<String> =
        listOfNotNull(
            captureText(item, tefCharge) ?: when {
                item.status in situations -> statusGuidance[item.status]
                else -> UNKNOWN_GUIDANCE
            },
            item.requestStatus?.takeIf { item.status == PENDING }?.let { requestGuidance[it] ?: UNKNOWN_REQUEST },
            HELD.takeIf { item.held == true },
            item.releaseStatus?.takeIf { item.status == AUTHORIZED }?.let { releaseGuidance[it] ?: UNKNOWN_RELEASE },
        )

    /** A caução ainda muda sozinha: aguarda o terminal, ou está autorizada com a liberação ou a captura a caminho. */
    fun isMoving(
        item: CardAuthorization,
        tefCharge: String? = null,
    ): Boolean =
        item.status == PENDING ||
            (
                item.status == AUTHORIZED &&
                    (item.releaseStatus in setOf(PENDING, SENT) || captureInFlight(item, tefCharge))
            )

    /**
     * A captura foi pedida e ainda não acabou: a caução segue `AUTHORIZED` com o pedido dela. Na linha TEF o id nunca é
     * limpo: o `chargeStatus` `FAILED` ou `EXPIRED` do pedido diz que a captura não valeu e a caução volta a aceitar
     * captura e liberação; `PENDING`, valor desconhecido ou leitura que falhou (`null`) seguem como em andamento.
     */
    fun captureInFlight(
        item: CardAuthorization,
        tefCharge: String? = null,
    ): Boolean = captureText(item, tefCharge) != null

    /** O `chargeStatus` do pedido de captura diz que ela não valeu (recusada ou vencida). */
    fun captureFailed(charge: String?): Boolean = charge in RETRYABLE_CHARGES

    /** A linha TEF `AUTHORIZED` com captura pedida cujo `chargeStatus` pede leitura do pedido de recebimento. */
    fun needsChargeRead(item: CardAuthorization): Boolean =
        item.mode == TEF && item.status == AUTHORIZED && item.captureReceiptRequestId != null &&
            item.releaseStatus == null

    private fun captureText(
        item: CardAuthorization,
        tefCharge: String?,
    ): String? =
        when {
            item.status != AUTHORIZED || item.captureReceiptRequestId == null -> null
            item.mode != TEF -> CAPTURE_IN_FLIGHT
            captureFailed(tefCharge) -> null
            tefCharge == PENDING -> TEF_CAPTURE_PENDING
            else -> CAPTURE_IN_FLIGHT
        }
}
