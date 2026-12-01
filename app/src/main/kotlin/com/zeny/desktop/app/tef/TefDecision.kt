package com.zeny.desktop.app.tef

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.LocalValidationException

/** O que fazer com a venda no terminal depois do reporte. */
enum class TefAction { CONFIRM, UNDO, HOLD, RETRY_SAME_KEY, RETRY_NEW_KEY }

/** A ação, se a venda fica para conferência do gerente ([escalate]) e o texto pt-BR para a tela (sem `code` cru). */
data class TefDecisionResult(
    val action: TefAction,
    val escalate: Boolean,
    val text: String,
)

/** O texto da venda recusada no terminal (nada a confirmar nem a desfazer). */
internal const val DECLINED_TEXT = "A venda foi recusada no terminal. O saldo não mudou."

private const val HTTP_BAD_REQUEST = 400
private const val HTTP_FORBIDDEN = 403
private const val HTTP_NOT_FOUND = 404
private const val HTTP_CONFLICT = 409
private const val HTTP_UNPROCESSABLE = 422
private const val HTTP_SERVER_ERROR = 500

private const val ASK_MANAGER = "peça ao gerente que confira a conta."
private const val CHECK_ACCOUNT = "Peça ao gerente que confira a conta."
private const val NOT_CONFIRMED_NOR_UNDONE = "Ela não foi confirmada nem desfeita: $ASK_MANAGER"

/**
 * A tabela de decisão do `card-result`, num lugar só, linha a linha do texto de `reportCardResult` no contrato. Com a
 * venda recusada no terminal (`approved = false`) não há venda a desfazer nem a confirmar: `UNDO` vira `HOLD` sem
 * escala, e `RECORDED` (incoerente com a recusa) fica para conferência.
 */
object TefDecision {
    private val nothingRecorded =
        setOf(
            HTTP_UNPROCESSABLE to "CARD_AMOUNT_MISMATCH",
            HTTP_BAD_REQUEST to "VALIDATION_FAILED",
            HTTP_BAD_REQUEST to "PAYMENT_INTENT_INVALID",
            HTTP_BAD_REQUEST to "CARD_NUMBER_NOT_ACCEPTED",
        )
    private val sameKey = setOf("CONCURRENT_UPDATE", "IDEMPOTENCY_KEY_IN_USE")
    private val notTef = setOf("RECEIPT_REQUEST_NOT_CARD", "RECEIPT_REQUEST_NOT_TEF")

    private val confirm = TefDecisionResult(TefAction.CONFIRM, false, "Venda no cartão aprovada e registrada na conta.")
    private val discrepancy =
        TefDecisionResult(
            TefAction.UNDO,
            true,
            "A cobrança já estava vencida ou encerrada: a venda foi desfeita no terminal e ficou para conferência. " +
                "Peça ao gerente que confira a conta.",
        )
    private val declinedButApproved =
        TefDecisionResult(
            TefAction.UNDO,
            true,
            "O servidor registrou a venda como recusada: ela foi desfeita no terminal. $CHECK_ACCOUNT",
        )
    private val declined = TefDecisionResult(TefAction.HOLD, false, DECLINED_TEXT)
    private val unknownOutcome =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "O servidor deu uma resposta que esta versão do app não reconhece. $NOT_CONFIRMED_NOR_UNDONE",
        )
    private val recordedButDeclined =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "O servidor registrou um pagamento para uma venda recusada no terminal. $CHECK_ACCOUNT",
        )
    private val notRecorded =
        TefDecisionResult(
            TefAction.UNDO,
            false,
            "O servidor não registrou a venda: ela foi desfeita no terminal. Nada foi cobrado.",
        )
    private val localValidation =
        TefDecisionResult(
            TefAction.UNDO,
            false,
            "Os dados da venda não passaram na conferência do app: ela foi desfeita no terminal. Nada foi cobrado.",
        )
    private val conflict =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "O servidor já tem esta venda gravada com outros dados. Ela não foi desfeita: $ASK_MANAGER",
        )
    private val retrySameKey =
        TefDecisionResult(
            TefAction.RETRY_SAME_KEY,
            false,
            "O servidor ainda está registrando a venda. Tentando de novo…",
        )
    private val retryNewKey =
        TefDecisionResult(TefAction.RETRY_NEW_KEY, false, "Não foi possível falar com o servidor. Tentando de novo…")
    private val forbidden =
        TefDecisionResult(TefAction.HOLD, true, "Sem permissão para registrar a venda. $NOT_CONFIRMED_NOR_UNDONE")
    private val notTefRequest =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "Este pedido não é de cartão no terminal da estação. $NOT_CONFIRMED_NOR_UNDONE",
        )
    private val other =
        TefDecisionResult(TefAction.HOLD, true, "Não foi possível registrar a venda. $NOT_CONFIRMED_NOR_UNDONE")

    fun of(
        outcome: String,
        approved: Boolean,
    ): TefDecisionResult =
        when (outcome) {
            "RECORDED" -> if (approved) confirm else recordedButDeclined
            "DISCREPANCY" -> discrepancy
            "DECLINED" -> if (approved) declinedButApproved else declined
            else -> unknownOutcome
        }.forTerminal(approved)

    fun of(
        error: Throwable,
        approved: Boolean,
    ): TefDecisionResult =
        when (error) {
            is LocalValidationException -> localValidation
            is ApiError.ApprovalRequired -> forbidden
            is ApiError.Problem -> ofProblem(error.status, error.code)
            is ApiError.Unexpected -> ofProblem(error.status, null)
            is ApiError.Network -> retryNewKey
            else -> other
        }.forTerminal(approved)

    private fun ofProblem(
        status: Int,
        code: String?,
    ): TefDecisionResult =
        when {
            status >= HTTP_SERVER_ERROR -> retryNewKey
            status == HTTP_FORBIDDEN -> forbidden
            status == HTTP_NOT_FOUND -> notRecorded
            (status to code) in nothingRecorded -> notRecorded
            status == HTTP_CONFLICT && code == "CARD_REPORT_CONFLICT" -> conflict
            status == HTTP_CONFLICT && code in sameKey -> retrySameKey
            status == HTTP_CONFLICT && code in notTef -> notTefRequest
            else -> other
        }

    /** Sem venda aprovada no terminal, nada a desfazer: `UNDO` vira `HOLD` sem escala. */
    private fun TefDecisionResult.forTerminal(approved: Boolean): TefDecisionResult =
        if (!approved && action == TefAction.UNDO) declined else this
}
