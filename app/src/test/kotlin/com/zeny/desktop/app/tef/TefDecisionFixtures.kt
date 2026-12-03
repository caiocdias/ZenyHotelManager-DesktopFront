package com.zeny.desktop.app.tef

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.LocalValidationException
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

fun apiProblem(
    status: Int,
    code: String?,
) = ApiError.Problem(status, code, null, emptyList())

/** A ação e a escala esperadas; o texto nunca vazio e sem `code` cru. */
fun assertTefDecision(
    expected: TefAction,
    escalate: Boolean,
    actual: TefDecisionResult,
    rawCode: String? = null,
) {
    assertEquals(expected, actual.action, actual.toString())
    assertEquals(escalate, actual.escalate, actual.toString())
    assertTrue(actual.text.isNotBlank())
    rawCode?.let { assertFalse(it in actual.text, actual.text) }
}

/** `5xx` (como `Problem` e como `Unexpected`), rede e tempo esgotado: chave nova, sem escala. */
val serverAndNetworkErrors: List<Throwable> =
    listOf(
        apiProblem(500, "INTERNAL_ERROR"),
        apiProblem(503, null),
        ApiError.Unexpected(502),
        ApiError.Network(IOException("conexão recusada")),
        ApiError.Network(java.net.SocketTimeoutException("tempo esgotado")),
    )

/** `403`, com e sem código, e a aprovação exigida. */
val forbiddenErrors: List<Throwable> =
    listOf(
        apiProblem(403, "FORBIDDEN"),
        apiProblem(403, null),
        ApiError.Unexpected(403),
        ApiError.ApprovalRequired("billing.payments.receive", "billing.payments.receive", "folio", null, null),
    )

/** Erros fora de qualquer linha das tabelas: nunca confirmam. */
val unlistedErrors: List<Throwable> =
    listOf(
        ApiError.SessionEnded("SESSION_REVOKED"),
        ApiError.IncompatibleResponse(IllegalStateException("json")),
        ApiError.PreconditionFailed(null),
        ApiError.PasswordChangeRequired,
        apiProblem(422, "IDEMPOTENCY_KEY_REUSED"),
        apiProblem(409, "SOMETHING_NEW"),
        apiProblem(400, "CARD_AMOUNT_MISMATCH"),
        apiProblem(422, "VALIDATION_FAILED"),
        apiProblem(429, "TOO_MANY_REQUESTS"),
        ApiError.Unexpected(418),
        IllegalStateException("qualquer"),
    )

/** Todas as respostas conhecidas de um reporte, para conferir o que nunca acontece com o terminal recusando. */
val everyReportError: List<Throwable> =
    listOf(
        apiProblem(422, "CARD_AMOUNT_MISMATCH"),
        apiProblem(400, "VALIDATION_FAILED"),
        apiProblem(400, "CARD_NUMBER_NOT_ACCEPTED"),
        apiProblem(400, "PAYMENT_INTENT_INVALID"),
        apiProblem(404, "CARD_AUTHORIZATION_REQUEST_NOT_FOUND"),
        apiProblem(404, "RECEIPT_REQUEST_NOT_FOUND"),
        apiProblem(404, null),
        apiProblem(409, "CARD_REPORT_CONFLICT"),
        apiProblem(409, "CONCURRENT_UPDATE"),
        apiProblem(409, "CARD_AUTHORIZATION_REQUEST_NOT_TEF"),
        apiProblem(503, null),
        ApiError.Network(IOException("x")),
        apiProblem(403, null),
        LocalValidationException("x"),
        ApiError.SessionEnded(null),
    )

val everyOutcome = listOf("RECORDED", "DISCREPANCY", "DECLINED", "SOMETHING_NEW", "", "recorded")
