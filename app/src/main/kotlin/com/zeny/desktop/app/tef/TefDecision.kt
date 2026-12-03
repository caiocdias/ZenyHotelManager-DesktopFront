package com.zeny.desktop.app.tef

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.LocalValidationException

/** O que fazer com a operação no terminal depois do reporte. */
enum class TefAction { CONFIRM, UNDO, HOLD, RETRY_SAME_KEY, RETRY_NEW_KEY }

/** A ação, se a operação fica para conferência do gerente ([escalate]) e o texto pt-BR para a tela (sem `code` cru). */
data class TefDecisionResult(
    val action: TefAction,
    val escalate: Boolean,
    val text: String,
)

/** A tabela de decisão de um endpoint de reporte: pelo `outcome` da resposta ou pelo erro. */
interface TefDecisionTable {
    fun of(
        outcome: String,
        approved: Boolean,
    ): TefDecisionResult

    fun of(
        error: Throwable,
        approved: Boolean,
    ): TefDecisionResult
}

/**
 * A tabela do endpoint que recebe o reporte de cada operação (ADR 0019, item 1): a venda e a captura no `card-result`
 * do pedido de recebimento, a pré-autorização no `card-result` da caução, a liberação no `release-result` e o estorno
 * no `card-result` do pedido de devolução.
 */
fun tefDecisionFor(kind: TefOperationKind): TefDecisionTable =
    when (kind) {
        TefOperationKind.SALE -> TefDecision
        TefOperationKind.CAPTURE -> captureDecision
        TefOperationKind.PRE_AUTHORIZATION -> TefAuthorizationDecision
        TefOperationKind.RELEASE -> TefReleaseDecision
        TefOperationKind.REFUND -> TefRefundDecision
    }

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
private const val RETRYING = "Não foi possível falar com o servidor. Tentando de novo…"

private const val CARD_REPORT_CONFLICT = "CARD_REPORT_CONFLICT"
private const val AUTHORIZATION_NOT_FOUND = "CARD_AUTHORIZATION_REQUEST_NOT_FOUND"
private val SAME_KEY_CODES = setOf("CONCURRENT_UPDATE", "IDEMPOTENCY_KEY_IN_USE")

/** Os textos da tabela do `card-result` do pedido de recebimento, um por linha. */
@Suppress("LongParameterList") // um texto por linha da tabela
private class CardResultTexts(
    val confirm: String,
    val discrepancy: String,
    val declinedButApproved: String,
    val declined: String,
    val unknownOutcome: String,
    val recordedButDeclined: String,
    val notRecorded: String,
    val localValidation: String,
    val conflict: String,
    val retrySameKey: String,
    val forbidden: String,
    val notTefRequest: String,
    val other: String,
)

/**
 * A tabela de decisão do `card-result` do pedido de recebimento, linha a linha do texto de `reportCardResult` no
 * contrato; vale para a venda e para a captura da caução (só os textos mudam). Com a operação recusada no terminal
 * (`approved = false`) não há o que desfazer nem confirmar: `UNDO` vira `HOLD` sem escala, e `RECORDED` (incoerente
 * com a recusa) fica para conferência.
 */
private class CardResultTable(
    texts: CardResultTexts,
    private val notTef: Set<String> = setOf("RECEIPT_REQUEST_NOT_CARD", "RECEIPT_REQUEST_NOT_TEF"),
) : TefDecisionTable {
    private val nothingRecorded =
        setOf(
            HTTP_UNPROCESSABLE to "CARD_AMOUNT_MISMATCH",
            HTTP_BAD_REQUEST to "VALIDATION_FAILED",
            HTTP_BAD_REQUEST to "PAYMENT_INTENT_INVALID",
            HTTP_BAD_REQUEST to "CARD_NUMBER_NOT_ACCEPTED",
        )

    private val confirm = TefDecisionResult(TefAction.CONFIRM, false, texts.confirm)
    private val discrepancy = TefDecisionResult(TefAction.UNDO, true, texts.discrepancy)
    private val declinedButApproved = TefDecisionResult(TefAction.UNDO, true, texts.declinedButApproved)
    private val declined = TefDecisionResult(TefAction.HOLD, false, texts.declined)
    private val unknownOutcome = TefDecisionResult(TefAction.HOLD, true, texts.unknownOutcome)
    private val recordedButDeclined = TefDecisionResult(TefAction.HOLD, true, texts.recordedButDeclined)
    private val notRecorded = TefDecisionResult(TefAction.UNDO, false, texts.notRecorded)
    private val localValidation = TefDecisionResult(TefAction.UNDO, false, texts.localValidation)
    private val conflict = TefDecisionResult(TefAction.HOLD, true, texts.conflict)
    private val retrySameKey = TefDecisionResult(TefAction.RETRY_SAME_KEY, false, texts.retrySameKey)
    private val retryNewKey = TefDecisionResult(TefAction.RETRY_NEW_KEY, false, RETRYING)
    private val forbidden = TefDecisionResult(TefAction.HOLD, true, texts.forbidden)
    private val notTefRequest = TefDecisionResult(TefAction.HOLD, true, texts.notTefRequest)
    private val other = TefDecisionResult(TefAction.HOLD, true, texts.other)

    override fun of(
        outcome: String,
        approved: Boolean,
    ): TefDecisionResult =
        when (outcome) {
            "RECORDED" -> if (approved) confirm else recordedButDeclined
            "DISCREPANCY" -> discrepancy
            "DECLINED" -> if (approved) declinedButApproved else declined
            else -> unknownOutcome
        }.forTerminal(approved)

    override fun of(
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
            status == HTTP_CONFLICT && code == CARD_REPORT_CONFLICT -> conflict
            status == HTTP_CONFLICT && code in SAME_KEY_CODES -> retrySameKey
            status == HTTP_CONFLICT && code in notTef -> notTefRequest
            else -> other
        }

    /** Sem operação aprovada no terminal, nada a desfazer: `UNDO` vira `HOLD` sem escala. */
    private fun TefDecisionResult.forTerminal(approved: Boolean): TefDecisionResult =
        if (!approved && action == TefAction.UNDO) declined else this
}

/** A tabela da venda (E03), com os textos da venda. */
object TefDecision : TefDecisionTable by CardResultTable(
    CardResultTexts(
        confirm = "Venda no cartão aprovada e registrada na conta.",
        discrepancy =
            "A cobrança já estava vencida ou encerrada: a venda foi desfeita no terminal e ficou para conferência. " +
                CHECK_ACCOUNT,
        declinedButApproved =
            "O servidor registrou a venda como recusada: ela foi desfeita no terminal. $CHECK_ACCOUNT",
        declined = DECLINED_TEXT,
        unknownOutcome = "O servidor deu uma resposta que esta versão do app não reconhece. $NOT_CONFIRMED_NOR_UNDONE",
        recordedButDeclined = "O servidor registrou um pagamento para uma venda recusada no terminal. $CHECK_ACCOUNT",
        notRecorded = "O servidor não registrou a venda: ela foi desfeita no terminal. Nada foi cobrado.",
        localValidation =
            "Os dados da venda não passaram na conferência do app: ela foi desfeita no terminal. Nada foi cobrado.",
        conflict = "O servidor já tem esta venda gravada com outros dados. Ela não foi desfeita: $ASK_MANAGER",
        retrySameKey = "O servidor ainda está registrando a venda. Tentando de novo…",
        forbidden = "Sem permissão para registrar a venda. $NOT_CONFIRMED_NOR_UNDONE",
        notTefRequest = "Este pedido não é de cartão no terminal da estação. $NOT_CONFIRMED_NOR_UNDONE",
        other = "Não foi possível registrar a venda. $NOT_CONFIRMED_NOR_UNDONE",
    ),
)

/** A tabela da captura da caução: a da venda (ADR 0019, item 1, e `captureCardAuthorization`), com os textos dela. */
private val captureDecision: TefDecisionTable =
    CardResultTable(
        CardResultTexts(
            confirm = "Captura da caução aprovada e registrada na conta.",
            discrepancy =
                "A cobrança já estava vencida ou encerrada: a captura da caução foi desfeita no terminal e ficou " +
                    "para conferência. $CHECK_ACCOUNT",
            declinedButApproved =
                "O servidor registrou a captura da caução como recusada: ela foi desfeita no terminal. $CHECK_ACCOUNT",
            declined = "A captura da caução foi recusada no terminal. O saldo não mudou.",
            unknownOutcome =
                "O servidor deu uma resposta à captura da caução que esta versão do app não reconhece. " +
                    NOT_CONFIRMED_NOR_UNDONE,
            recordedButDeclined =
                "O servidor registrou um pagamento para uma captura recusada no terminal. $CHECK_ACCOUNT",
            notRecorded =
                "O servidor não registrou a captura da caução: ela foi desfeita no terminal. Nada foi cobrado.",
            localValidation =
                "Os dados da captura da caução não passaram na conferência do app: ela foi desfeita no terminal. " +
                    "Nada foi cobrado.",
            conflict = "O servidor já tem esta captura gravada com outros dados. Ela não foi desfeita: $ASK_MANAGER",
            retrySameKey = "O servidor ainda está registrando a captura da caução. Tentando de novo…",
            forbidden = "Sem permissão para registrar a captura da caução. $NOT_CONFIRMED_NOR_UNDONE",
            notTefRequest = "Este pedido de captura não é de cartão no terminal da estação. $NOT_CONFIRMED_NOR_UNDONE",
            other = "Não foi possível registrar a captura da caução. $NOT_CONFIRMED_NOR_UNDONE",
        ),
    )

private const val REFUND_NOT_CONFIRMED_NOR_UNDONE = "O estorno não foi confirmado nem desfeito: $ASK_MANAGER"

/**
 * A tabela do `card-result` do pedido de devolução, linha a linha do texto de `reportRefundCardResult` no contrato: a
 * da venda (o contrato a cita), com qualquer `404` desfazendo e `409 REFUND_REQUEST_NOT_TEF` escalando, e os textos
 * do estorno. Com o estorno recusado no terminal, o servidor marca o pedido `FAILED` e o valor volta ao reembolsável.
 */
object TefRefundDecision : TefDecisionTable by CardResultTable(
    CardResultTexts(
        confirm = "Estorno aprovado no terminal e registrado. O reembolso entra na conta.",
        discrepancy =
            "O estorno já estava vencido ou encerrado: ele foi desfeito no terminal e ficou para conferência. " +
                CHECK_ACCOUNT,
        declinedButApproved =
            "O servidor registrou o estorno como recusado: ele foi desfeito no terminal. $CHECK_ACCOUNT",
        declined = "O terminal recusou o estorno. Nada foi devolvido, e o valor voltou ao reembolsável.",
        unknownOutcome =
            "O servidor deu uma resposta ao estorno que esta versão do app não reconhece. " +
                REFUND_NOT_CONFIRMED_NOR_UNDONE,
        recordedButDeclined = "O servidor registrou um estorno que o terminal recusou. $CHECK_ACCOUNT",
        notRecorded = "O servidor não registrou o estorno: ele foi desfeito no terminal. Nada foi devolvido.",
        localValidation =
            "Os dados do estorno não passaram na conferência do app: ele foi desfeito no terminal. Nada foi devolvido.",
        conflict = "O servidor já tem este estorno gravado com outros dados. Ele não foi desfeito: $ASK_MANAGER",
        retrySameKey = "O servidor ainda está registrando o estorno. Tentando de novo…",
        forbidden = "Sem permissão para registrar o estorno. $REFUND_NOT_CONFIRMED_NOR_UNDONE",
        notTefRequest = "Este pedido de devolução não é do terminal da estação. $REFUND_NOT_CONFIRMED_NOR_UNDONE",
        other = "Não foi possível registrar o estorno. $REFUND_NOT_CONFIRMED_NOR_UNDONE",
    ),
    notTef = setOf("REFUND_REQUEST_NOT_TEF"),
)

private const val PRE_AUTHORIZATION_NOT_CONFIRMED_NOR_UNDONE =
    "A pré-autorização não foi confirmada nem desfeita: $ASK_MANAGER"

/**
 * A tabela de decisão do `card-result` da caução, linha a linha do texto de `reportCardAuthorizationResult` no
 * contrato. Só o `404 CARD_AUTHORIZATION_REQUEST_NOT_FOUND` desfaz (o texto cita o código); outro `404` escala. Com a
 * pré-autorização recusada no terminal, `UNDO` vira `HOLD` sem escala, e `RECORDED` fica para conferência.
 */
object TefAuthorizationDecision : TefDecisionTable {
    private val nothingRecorded =
        setOf(
            HTTP_UNPROCESSABLE to "CARD_AMOUNT_MISMATCH",
            HTTP_BAD_REQUEST to "VALIDATION_FAILED",
            HTTP_BAD_REQUEST to "CARD_NUMBER_NOT_ACCEPTED",
            HTTP_NOT_FOUND to AUTHORIZATION_NOT_FOUND,
        )

    private val confirm =
        TefDecisionResult(TefAction.CONFIRM, false, "Caução aprovada no terminal e registrada na conta.")
    private val recordedButDeclined =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "O servidor registrou uma caução que o terminal recusou. $CHECK_ACCOUNT",
        )
    private val discrepancy =
        TefDecisionResult(
            TefAction.UNDO,
            true,
            "O pedido de caução já estava encerrado ou aprovado por outra transação: a pré-autorização foi desfeita " +
                "no terminal e ficou para conferência. $CHECK_ACCOUNT",
        )
    private val declinedButApproved =
        TefDecisionResult(
            TefAction.UNDO,
            true,
            "O servidor registrou a caução como recusada: a pré-autorização foi desfeita no terminal. $CHECK_ACCOUNT",
        )
    private val declined =
        TefDecisionResult(TefAction.HOLD, false, "A caução foi recusada no terminal. Nada foi bloqueado no cartão.")
    private val unknownOutcome =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "O servidor deu uma resposta à caução que esta versão do app não reconhece. " +
                PRE_AUTHORIZATION_NOT_CONFIRMED_NOR_UNDONE,
        )
    private val notRecorded =
        TefDecisionResult(
            TefAction.UNDO,
            false,
            "O servidor não registrou a caução: a pré-autorização foi desfeita no terminal. Nada foi bloqueado no " +
                "cartão.",
        )
    private val localValidation =
        TefDecisionResult(
            TefAction.UNDO,
            false,
            "Os dados da caução não passaram na conferência do app: a pré-autorização foi desfeita no terminal. " +
                "Nada foi bloqueado no cartão.",
        )
    private val conflict =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "O servidor já tem esta pré-autorização gravada com outros dados. Ela não foi desfeita: $ASK_MANAGER",
        )
    private val retrySameKey =
        TefDecisionResult(
            TefAction.RETRY_SAME_KEY,
            false,
            "O servidor ainda está registrando a caução. Tentando de novo…",
        )
    private val retryNewKey = TefDecisionResult(TefAction.RETRY_NEW_KEY, false, RETRYING)
    private val forbidden =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "Sem permissão para registrar a caução. $PRE_AUTHORIZATION_NOT_CONFIRMED_NOR_UNDONE",
        )
    private val notTefRequest =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "Este pedido de caução não é do terminal da estação. $PRE_AUTHORIZATION_NOT_CONFIRMED_NOR_UNDONE",
        )
    private val other =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "Não foi possível registrar a caução. $PRE_AUTHORIZATION_NOT_CONFIRMED_NOR_UNDONE",
        )

    override fun of(
        outcome: String,
        approved: Boolean,
    ): TefDecisionResult =
        when (outcome) {
            "RECORDED" -> if (approved) confirm else recordedButDeclined
            "DISCREPANCY" -> discrepancy
            "DECLINED" -> if (approved) declinedButApproved else declined
            else -> unknownOutcome
        }.forTerminal(approved)

    override fun of(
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
            (status to code) in nothingRecorded -> notRecorded
            status == HTTP_CONFLICT && code == CARD_REPORT_CONFLICT -> conflict
            status == HTTP_CONFLICT && code in SAME_KEY_CODES -> retrySameKey
            status == HTTP_CONFLICT && code == "CARD_AUTHORIZATION_REQUEST_NOT_TEF" -> notTefRequest
            else -> other
        }

    private fun TefDecisionResult.forTerminal(approved: Boolean): TefDecisionResult =
        if (!approved && action == TefAction.UNDO) declined else this
}

private const val RELEASE_NOT_CONFIRMED_NOR_UNDONE = "A liberação não foi confirmada nem desfeita: $ASK_MANAGER"

/**
 * A tabela de decisão do `release-result`, linha a linha do texto de `reportCardAuthorizationRelease` no contrato.
 * O terminal já liberou: `DISCREPANCY` e `404 CARD_AUTHORIZATION_REQUEST_NOT_FOUND` não têm nada a desfazer e escalam.
 * As recusas de formato ("nada foi gravado, refaça a liberação") desfazem a liberação pendente no terminal (a caução
 * continua) e pedem para liberar de novo. Com a liberação recusada no terminal, `UNDO` vira `HOLD` sem escala.
 */
object TefReleaseDecision : TefDecisionTable {
    private val nothingRecorded =
        setOf(
            HTTP_UNPROCESSABLE to "CARD_AMOUNT_MISMATCH",
            HTTP_BAD_REQUEST to "VALIDATION_FAILED",
            HTTP_BAD_REQUEST to "CARD_NUMBER_NOT_ACCEPTED",
        )

    private val confirm =
        TefDecisionResult(TefAction.CONFIRM, false, "Caução liberada no terminal e registrada na conta.")
    private val recordedButDeclined =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "O servidor registrou a liberação de uma caução que o terminal não liberou. $CHECK_ACCOUNT",
        )
    private val discrepancy =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "O terminal liberou a caução, mas a conta não pôde acompanhar (captura pendente ou caução já " +
                "encerrada). $RELEASE_NOT_CONFIRMED_NOR_UNDONE",
        )
    private val declinedButApproved =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "O servidor registrou a liberação como recusada, mas o terminal a aprovou. " +
                RELEASE_NOT_CONFIRMED_NOR_UNDONE,
        )
    private val declined =
        TefDecisionResult(TefAction.HOLD, false, "O terminal recusou a liberação. A caução continua no cartão.")
    private val unknownOutcome =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "O servidor deu uma resposta à liberação da caução que esta versão do app não reconhece. " +
                RELEASE_NOT_CONFIRMED_NOR_UNDONE,
        )
    private val notRecorded =
        TefDecisionResult(
            TefAction.UNDO,
            false,
            "O servidor não registrou a liberação: ela foi desfeita no terminal e a caução continua no cartão. " +
                "Confira o valor e libere de novo.",
        )
    private val notFound =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "O servidor não achou esta caução na conta, mas o terminal já a liberou. Nada a desfazer: $ASK_MANAGER",
        )
    private val localValidation =
        TefDecisionResult(
            TefAction.UNDO,
            false,
            "Os dados da liberação não passaram na conferência do app: ela foi desfeita no terminal e a caução " +
                "continua no cartão. $CHECK_ACCOUNT",
        )
    private val conflict =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "O servidor já tem esta liberação gravada com outros dados. Ela não foi desfeita: $ASK_MANAGER",
        )
    private val retrySameKey =
        TefDecisionResult(
            TefAction.RETRY_SAME_KEY,
            false,
            "O servidor ainda está registrando a liberação da caução. Tentando de novo…",
        )
    private val retryNewKey = TefDecisionResult(TefAction.RETRY_NEW_KEY, false, RETRYING)
    private val forbidden =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "Sem permissão para registrar a liberação da caução. $RELEASE_NOT_CONFIRMED_NOR_UNDONE",
        )
    private val notTefRequest =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "Esta caução não é do terminal da estação. $RELEASE_NOT_CONFIRMED_NOR_UNDONE",
        )
    private val other =
        TefDecisionResult(
            TefAction.HOLD,
            true,
            "Não foi possível registrar a liberação da caução. $RELEASE_NOT_CONFIRMED_NOR_UNDONE",
        )

    override fun of(
        outcome: String,
        approved: Boolean,
    ): TefDecisionResult =
        when (outcome) {
            "RECORDED" -> if (approved) confirm else recordedButDeclined
            "DISCREPANCY" -> discrepancy
            "DECLINED" -> if (approved) declinedButApproved else declined
            else -> unknownOutcome
        }.forTerminal(approved)

    override fun of(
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
            (status to code) in nothingRecorded -> notRecorded
            status == HTTP_NOT_FOUND && code == AUTHORIZATION_NOT_FOUND -> notFound
            status == HTTP_CONFLICT && code == CARD_REPORT_CONFLICT -> conflict
            status == HTTP_CONFLICT && code in SAME_KEY_CODES -> retrySameKey
            status == HTTP_CONFLICT && code == "CARD_AUTHORIZATION_REQUEST_NOT_TEF" -> notTefRequest
            else -> other
        }

    private fun TefDecisionResult.forTerminal(approved: Boolean): TefDecisionResult =
        if (!approved && action == TefAction.UNDO) declined else this
}
