package com.zeny.desktop.app.tef

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.LocalValidationException
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** A tabela de decisão do `card-result`, linha a linha do texto de `reportCardResult` no contrato. */
class TefDecisionTest {
    private fun problem(
        status: Int,
        code: String?,
    ) = ApiError.Problem(status, code, null, emptyList())

    private fun assertDecision(
        expected: TefAction,
        escalate: Boolean,
        actual: TefDecisionResult,
    ) {
        assertEquals(expected, actual.action, actual.toString())
        assertEquals(escalate, actual.escalate, actual.toString())
        assertTrue(actual.text.isNotBlank())
    }

    @Test
    fun recordedConfirmsWithoutEscalation() {
        assertDecision(TefAction.CONFIRM, false, TefDecision.of("RECORDED", approved = true))
    }

    @Test
    fun discrepancyUndoesAndEscalates() {
        assertDecision(TefAction.UNDO, true, TefDecision.of("DISCREPANCY", approved = true))
    }

    @Test
    fun declinedUndoesAndEscalatesWhenTheTerminalApproved() {
        assertDecision(TefAction.UNDO, true, TefDecision.of("DECLINED", approved = true))
    }

    @Test
    fun declinedHoldsWithoutEscalationWhenTheTerminalDeclined() {
        assertDecision(TefAction.HOLD, false, TefDecision.of("DECLINED", approved = false))
    }

    @Test
    fun unknownOutcomeHoldsAndEscalatesAndNeverConfirms() {
        listOf("SOMETHING_NEW", "", "recorded").forEach {
            assertDecision(TefAction.HOLD, true, TefDecision.of(it, approved = true))
        }
    }

    @Test
    fun nothingRecordedCodesUndoWithoutEscalation() {
        listOf(
            problem(422, "CARD_AMOUNT_MISMATCH"),
            problem(400, "VALIDATION_FAILED"),
            problem(400, "PAYMENT_INTENT_INVALID"),
            problem(400, "CARD_NUMBER_NOT_ACCEPTED"),
            problem(404, "RECEIPT_REQUEST_NOT_FOUND"),
            problem(404, "FOLIO_NOT_FOUND"),
            problem(404, null),
            ApiError.Unexpected(404),
        ).forEach { assertDecision(TefAction.UNDO, false, TefDecision.of(it, approved = true)) }
    }

    @Test
    fun cardReportConflictHoldsAndNeverUndoes() {
        assertDecision(TefAction.HOLD, true, TefDecision.of(problem(409, "CARD_REPORT_CONFLICT"), approved = true))
    }

    @Test
    fun concurrentUpdateAndKeyInUseRetryWithTheSameKey() {
        listOf(problem(409, "CONCURRENT_UPDATE"), problem(409, "IDEMPOTENCY_KEY_IN_USE")).forEach {
            assertDecision(TefAction.RETRY_SAME_KEY, false, TefDecision.of(it, approved = true))
        }
    }

    @Test
    fun serverErrorsNetworkAndTimeoutRetryWithANewKey() {
        listOf(
            problem(500, "INTERNAL_ERROR"),
            problem(503, null),
            ApiError.Unexpected(502),
            ApiError.Network(IOException("conexão recusada")),
            ApiError.Network(java.net.SocketTimeoutException("tempo esgotado")),
        ).forEach { assertDecision(TefAction.RETRY_NEW_KEY, false, TefDecision.of(it, approved = true)) }
    }

    @Test
    fun forbiddenHoldsAndEscalatesWithThePermissionText() {
        val expected =
            "Sem permissão para registrar a venda. Ela não foi confirmada nem desfeita: peça ao gerente que confira a conta."
        listOf(
            problem(403, "FORBIDDEN"),
            problem(403, null),
            ApiError.Unexpected(403),
            ApiError.ApprovalRequired("billing.payments.receive", "billing.payments.receive", "folio", null, null),
        ).forEach {
            val result = TefDecision.of(it, approved = true)
            assertDecision(TefAction.HOLD, true, result)
            assertEquals(expected, result.text)
        }
    }

    @Test
    fun requestNotCardOrNotTefHoldsAndEscalates() {
        listOf(problem(409, "RECEIPT_REQUEST_NOT_CARD"), problem(409, "RECEIPT_REQUEST_NOT_TEF")).forEach {
            assertDecision(TefAction.HOLD, true, TefDecision.of(it, approved = true))
        }
    }

    @Test
    fun localValidationUndoesWithoutEscalation() {
        assertDecision(TefAction.UNDO, false, TefDecision.of(LocalValidationException("nsu inválido"), approved = true))
    }

    @Test
    fun anyOtherCodeOrErrorHoldsAndEscalates() {
        listOf(
            ApiError.SessionEnded("SESSION_REVOKED"),
            ApiError.IncompatibleResponse(IllegalStateException("json")),
            ApiError.PreconditionFailed(null),
            ApiError.PasswordChangeRequired,
            problem(422, "IDEMPOTENCY_KEY_REUSED"),
            problem(409, "SOMETHING_NEW"),
            problem(400, "CARD_AMOUNT_MISMATCH"),
            problem(422, "VALIDATION_FAILED"),
            problem(429, "TOO_MANY_REQUESTS"),
            ApiError.Unexpected(418),
            IllegalStateException("qualquer"),
        ).forEach { assertDecision(TefAction.HOLD, true, TefDecision.of(it, approved = true)) }
    }

    @Test
    fun withTheSaleDeclinedAtTheTerminalNothingIsUndone() {
        val outcomes = listOf("RECORDED", "DISCREPANCY", "DECLINED", "SOMETHING_NEW")
        val errors =
            listOf(
                problem(422, "CARD_AMOUNT_MISMATCH"),
                problem(400, "VALIDATION_FAILED"),
                problem(400, "PAYMENT_INTENT_INVALID"),
                problem(400, "CARD_NUMBER_NOT_ACCEPTED"),
                problem(404, null),
                problem(409, "CARD_REPORT_CONFLICT"),
                problem(409, "CONCURRENT_UPDATE"),
                problem(503, null),
                ApiError.Network(IOException("x")),
                problem(403, null),
                LocalValidationException("x"),
                ApiError.SessionEnded(null),
            )
        val results = outcomes.map { TefDecision.of(it, approved = false) } + errors.map { TefDecision.of(it, false) }
        results.forEach { assertNotEquals(TefAction.UNDO, it.action, it.toString()) }
        results.forEach { assertNotEquals(TefAction.CONFIRM, it.action, it.toString()) }
    }

    @Test
    fun undoBecomesHoldWithoutEscalationWhenTheTerminalDeclined() {
        listOf(problem(422, "CARD_AMOUNT_MISMATCH"), problem(404, null), LocalValidationException("x")).forEach {
            assertDecision(TefAction.HOLD, false, TefDecision.of(it, approved = false))
        }
        assertDecision(TefAction.HOLD, false, TefDecision.of("DISCREPANCY", approved = false))
    }

    @Test
    fun recordedForADeclinedSaleIsIncoherentAndEscalates() {
        assertDecision(TefAction.HOLD, true, TefDecision.of("RECORDED", approved = false))
    }

    @Test
    fun retriesKeepTheirKeyRuleWhenTheTerminalDeclined() {
        assertDecision(TefAction.RETRY_SAME_KEY, false, TefDecision.of(problem(409, "CONCURRENT_UPDATE"), false))
        assertDecision(TefAction.RETRY_NEW_KEY, false, TefDecision.of(problem(500, null), false))
    }

    @Test
    fun textsNeverCarryTheRawCode() {
        val codes =
            listOf(
                "CARD_AMOUNT_MISMATCH",
                "CARD_REPORT_CONFLICT",
                "CONCURRENT_UPDATE",
                "RECEIPT_REQUEST_NOT_TEF",
                "IDEMPOTENCY_KEY_REUSED",
                "SOMETHING_NEW",
            )
        codes.forEach { code ->
            val text = TefDecision.of(problem(409, code), approved = true).text
            assertFalse(code in text, text)
        }
        assertFalse("SOMETHING_NEW" in TefDecision.of("SOMETHING_NEW", approved = true).text)
    }
}
