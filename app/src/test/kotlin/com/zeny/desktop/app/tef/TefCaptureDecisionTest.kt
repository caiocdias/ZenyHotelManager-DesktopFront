package com.zeny.desktop.app.tef

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.LocalValidationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A captura usa a tabela da venda (`reportCardResult`), com os textos da captura da caução. */
class TefCaptureDecisionTest {
    private val table = tefDecisionFor(TefOperationKind.CAPTURE)

    @Test
    fun theSaleKeepsItsOwnTable() {
        assertSame(TefDecision, tefDecisionFor(TefOperationKind.SALE))
    }

    @Test
    fun recordedConfirmsWithoutEscalationAndNamesTheCapture() {
        val result = table.of("RECORDED", approved = true)
        assertTefDecision(TefAction.CONFIRM, false, result)
        assertTrue(result.text.contains("captura", ignoreCase = true), result.text)
    }

    @Test
    fun recordedForADeclinedCaptureIsIncoherentAndEscalates() {
        assertTefDecision(TefAction.HOLD, true, table.of("RECORDED", approved = false))
    }

    @Test
    fun discrepancyUndoesAndEscalates() {
        assertTefDecision(TefAction.UNDO, true, table.of("DISCREPANCY", approved = true))
    }

    @Test
    fun declinedUndoesOnlyWhenTheTerminalApproved() {
        assertTefDecision(TefAction.UNDO, true, table.of("DECLINED", approved = true))
        assertTefDecision(TefAction.HOLD, false, table.of("DECLINED", approved = false))
    }

    @Test
    fun unknownOutcomeHoldsAndEscalatesAndNeverConfirms() {
        listOf("SOMETHING_NEW", "", "recorded").forEach {
            assertTefDecision(TefAction.HOLD, true, table.of(it, approved = true), it.ifEmpty { null })
        }
    }

    @Test
    fun nothingRecordedCodesAndAnyNotFoundUndoWithoutEscalation() {
        listOf(
            apiProblem(422, "CARD_AMOUNT_MISMATCH"),
            apiProblem(400, "VALIDATION_FAILED"),
            apiProblem(400, "PAYMENT_INTENT_INVALID"),
            apiProblem(400, "CARD_NUMBER_NOT_ACCEPTED"),
            apiProblem(404, "RECEIPT_REQUEST_NOT_FOUND"),
            apiProblem(404, "FOLIO_NOT_FOUND"),
            apiProblem(404, null),
            ApiError.Unexpected(404),
        ).forEach { assertTefDecision(TefAction.UNDO, false, table.of(it, approved = true)) }
    }

    @Test
    fun cardReportConflictHoldsAndNeverUndoes() {
        assertTefDecision(TefAction.HOLD, true, table.of(apiProblem(409, "CARD_REPORT_CONFLICT"), approved = true))
    }

    @Test
    fun concurrentUpdateAndKeyInUseRetryWithTheSameKey() {
        listOf(apiProblem(409, "CONCURRENT_UPDATE"), apiProblem(409, "IDEMPOTENCY_KEY_IN_USE")).forEach {
            assertTefDecision(TefAction.RETRY_SAME_KEY, false, table.of(it, approved = true))
        }
    }

    @Test
    fun serverErrorsNetworkAndTimeoutRetryWithANewKey() {
        serverAndNetworkErrors.forEach { assertTefDecision(TefAction.RETRY_NEW_KEY, false, table.of(it, true)) }
    }

    @Test
    fun forbiddenHoldsAndEscalatesAndNamesTheCapture() {
        forbiddenErrors.forEach {
            val result = table.of(it, approved = true)
            assertTefDecision(TefAction.HOLD, true, result)
            assertTrue("permissão" in result.text && "captura" in result.text, result.text)
        }
    }

    @Test
    fun requestNotCardOrNotTefHoldsAndEscalates() {
        listOf(apiProblem(409, "RECEIPT_REQUEST_NOT_CARD"), apiProblem(409, "RECEIPT_REQUEST_NOT_TEF")).forEach {
            assertTefDecision(TefAction.HOLD, true, table.of(it, approved = true), it.code)
        }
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
    fun withTheCaptureDeclinedAtTheTerminalNothingIsUndoneNorConfirmed() {
        val results = everyOutcome.map { table.of(it, false) } + everyReportError.map { table.of(it, false) }
        results.forEach { assertNotEquals(TefAction.UNDO, it.action, it.toString()) }
        results.forEach { assertNotEquals(TefAction.CONFIRM, it.action, it.toString()) }
    }

    @Test
    fun theRulesAreTheSaleRulesWithOtherTexts() {
        val answers: List<Any> = everyOutcome + everyReportError + unlistedErrors
        listOf(true, false).forEach { approved ->
            answers.forEach { answer ->
                val (sale, capture) =
                    when (answer) {
                        is String -> TefDecision.of(answer, approved) to table.of(answer, approved)
                        else -> TefDecision.of(answer as Throwable, approved) to table.of(answer, approved)
                    }
                assertEquals(sale.action, capture.action, "$answer")
                assertEquals(sale.escalate, capture.escalate, "$answer")
                assertFalse("venda" in capture.text, capture.text)
            }
        }
    }
}
