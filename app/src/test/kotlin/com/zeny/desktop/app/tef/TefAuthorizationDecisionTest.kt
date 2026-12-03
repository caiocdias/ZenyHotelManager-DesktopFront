package com.zeny.desktop.app.tef

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.LocalValidationException
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A tabela do `card-result` da pré-autorização, linha a linha do texto de `reportCardAuthorizationResult`. */
class TefAuthorizationDecisionTest {
    private val table = TefAuthorizationDecision

    @Test
    fun theKindPicksThisTable() {
        assertSame(TefAuthorizationDecision, tefDecisionFor(TefOperationKind.PRE_AUTHORIZATION))
    }

    @Test
    fun recordedConfirmsWithoutEscalation() {
        val result = table.of("RECORDED", approved = true)
        assertTefDecision(TefAction.CONFIRM, false, result)
        assertTrue(result.text.contains("caução", ignoreCase = true), result.text)
    }

    @Test
    fun recordedForADeclinedPreAuthorizationIsIncoherentAndEscalates() {
        assertTefDecision(TefAction.HOLD, true, table.of("RECORDED", approved = false))
    }

    @Test
    fun discrepancyUndoesAndEscalates() {
        assertTefDecision(TefAction.UNDO, true, table.of("DISCREPANCY", approved = true))
    }

    @Test
    fun declinedUndoesAndEscalatesWhenTheTerminalApproved() {
        assertTefDecision(TefAction.UNDO, true, table.of("DECLINED", approved = true))
    }

    @Test
    fun declinedHoldsWithoutEscalationWhenTheTerminalDeclined() {
        assertTefDecision(TefAction.HOLD, false, table.of("DECLINED", approved = false))
    }

    @Test
    fun unknownOutcomeHoldsAndEscalatesAndNeverConfirms() {
        listOf("SOMETHING_NEW", "", "recorded").forEach {
            assertTefDecision(TefAction.HOLD, true, table.of(it, approved = true), it.ifEmpty { null })
        }
    }

    @Test
    fun nothingRecordedCodesUndoWithoutEscalation() {
        listOf(
            apiProblem(422, "CARD_AMOUNT_MISMATCH"),
            apiProblem(400, "VALIDATION_FAILED"),
            apiProblem(400, "CARD_NUMBER_NOT_ACCEPTED"),
            apiProblem(404, "CARD_AUTHORIZATION_REQUEST_NOT_FOUND"),
        ).forEach { assertTefDecision(TefAction.UNDO, false, table.of(it, approved = true), it.code) }
    }

    @Test
    fun aNotFoundWithAnotherCodeOrWithoutCodeHoldsAndEscalates() {
        listOf(
            apiProblem(404, "FOLIO_NOT_FOUND"),
            apiProblem(404, "RECEIPT_REQUEST_NOT_FOUND"),
            apiProblem(404, null),
            ApiError.Unexpected(404),
        ).forEach { assertTefDecision(TefAction.HOLD, true, table.of(it, approved = true)) }
    }

    @Test
    fun paymentIntentInvalidIsNotInThisTable() {
        assertTefDecision(TefAction.HOLD, true, table.of(apiProblem(400, "PAYMENT_INTENT_INVALID"), approved = true))
    }

    @Test
    fun cardReportConflictHoldsAndNeverUndoes() {
        val conflict = apiProblem(409, "CARD_REPORT_CONFLICT")
        assertTefDecision(TefAction.HOLD, true, table.of(conflict, approved = true), conflict.code)
    }

    @Test
    fun concurrentUpdateAndKeyInUseRetryWithTheSameKey() {
        listOf(apiProblem(409, "CONCURRENT_UPDATE"), apiProblem(409, "IDEMPOTENCY_KEY_IN_USE")).forEach {
            assertTefDecision(TefAction.RETRY_SAME_KEY, false, table.of(it, approved = true), it.code)
        }
    }

    @Test
    fun serverErrorsNetworkAndTimeoutRetryWithANewKey() {
        serverAndNetworkErrors.forEach { assertTefDecision(TefAction.RETRY_NEW_KEY, false, table.of(it, true)) }
    }

    @Test
    fun forbiddenHoldsAndEscalates() {
        forbiddenErrors.forEach {
            val result = table.of(it, approved = true)
            assertTefDecision(TefAction.HOLD, true, result)
            assertTrue("permissão" in result.text, result.text)
        }
    }

    @Test
    fun requestNotTefHoldsAndEscalates() {
        val notTef = apiProblem(409, "CARD_AUTHORIZATION_REQUEST_NOT_TEF")
        assertTefDecision(TefAction.HOLD, true, table.of(notTef, approved = true), notTef.code)
    }

    @Test
    fun localValidationUndoesWithoutEscalation() {
        assertTefDecision(TefAction.UNDO, false, table.of(LocalValidationException("nsu inválido"), approved = true))
    }

    @Test
    fun anyOtherCodeOrErrorHoldsAndEscalates() {
        unlistedErrors.forEach { assertTefDecision(TefAction.HOLD, true, table.of(it, approved = true)) }
    }

    @Test
    fun withThePreAuthorizationDeclinedAtTheTerminalNothingIsUndoneNorConfirmed() {
        val results = everyOutcome.map { table.of(it, false) } + everyReportError.map { table.of(it, false) }
        results.forEach { assertNotEquals(TefAction.UNDO, it.action, it.toString()) }
        results.forEach { assertNotEquals(TefAction.CONFIRM, it.action, it.toString()) }
        listOf(apiProblem(422, "CARD_AMOUNT_MISMATCH"), LocalValidationException("x")).forEach {
            assertTefDecision(TefAction.HOLD, false, table.of(it, approved = false))
        }
    }

    @Test
    fun retriesKeepTheirKeyRuleWhenTheTerminalDeclined() {
        assertTefDecision(TefAction.RETRY_SAME_KEY, false, table.of(apiProblem(409, "CONCURRENT_UPDATE"), false))
        assertTefDecision(TefAction.RETRY_NEW_KEY, false, table.of(apiProblem(500, null), false))
    }
}
