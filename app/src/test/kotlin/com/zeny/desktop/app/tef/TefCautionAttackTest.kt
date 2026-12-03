package com.zeny.desktop.app.tef

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.LocalValidationException
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Ataque do testador à caução TEF (M8 E11): as quatro tabelas cruzadas contra respostas fora do texto do contrato,
 * a repetição depois de esgotar as tentativas, o duplo "Repetir o reporte" e os registros do diário fora do formato.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TefCautionAttackTest {
    private val allKinds = TefOperationKind.entries
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val journalNode = base.node("tef/journal")

    @AfterTest
    fun cleanUp() {
        base.removeNode()
    }

    /** `outcome` parecido com `RECORDED`, mas não ele: nenhum pode confirmar. */
    private val almostRecorded =
        listOf("Recorded", " RECORDED", "RECORDED ", "RECORDED\n", "RECORDED_", "CONFIRMED", "APPROVED", "OK", "null")

    private val everyAnswer: List<Throwable> =
        everyReportError + unlistedErrors + serverAndNetworkErrors + forbiddenErrors +
            listOf(
                apiProblem(409, "IDEMPOTENCY_KEY_IN_USE"),
                apiProblem(409, "RECEIPT_REQUEST_NOT_TEF"),
                apiProblem(409, "RECEIPT_REQUEST_NOT_CARD"),
                apiProblem(422, "PAYMENT_TEF_NOT_ENABLED"),
                apiProblem(409, null),
                apiProblem(400, null),
                apiProblem(422, null),
                ApiError.Unexpected(404),
                ApiError.Unexpected(409),
            )

    @Test
    fun noTableConfirmsAnythingButAnExactRecordedWithTheTerminalApproving() {
        allKinds.forEach { kind ->
            val table = tefDecisionFor(kind)
            listOf(true, false).forEach { approved ->
                (almostRecorded + everyOutcome.filter { it != "RECORDED" }).forEach { outcome ->
                    assertNotEquals(TefAction.CONFIRM, table.of(outcome, approved).action, "$kind/$approved/'$outcome'")
                }
                everyAnswer.forEach { error ->
                    assertNotEquals(TefAction.CONFIRM, table.of(error, approved).action, "$kind/$approved/$error")
                }
            }
            assertNotEquals(TefAction.CONFIRM, table.of("RECORDED", approved = false).action, "$kind")
        }
    }

    @Test
    fun withTheTerminalDeclinedNoTableUndoesAnyAnswer() {
        allKinds.forEach { kind ->
            val table = tefDecisionFor(kind)
            (almostRecorded + everyOutcome).forEach { outcome ->
                assertNotEquals(TefAction.UNDO, table.of(outcome, approved = false).action, "$kind/'$outcome'")
            }
            everyAnswer.forEach { error ->
                assertNotEquals(TefAction.UNDO, table.of(error, approved = false).action, "$kind/$error")
            }
        }
    }

    @Test
    fun cardReportConflictNeverUndoesInAnyTableAndAlwaysEscalatesWhenApproved() {
        allKinds.forEach { kind ->
            val decision = tefDecisionFor(kind).of(apiProblem(409, "CARD_REPORT_CONFLICT"), approved = true)
            assertTefDecision(TefAction.HOLD, true, decision, rawCode = "CARD_REPORT_CONFLICT")
        }
    }

    @Test
    fun theReleaseNeverUndoesADiscrepancyNorAnyNotFound() {
        val notFounds =
            listOf(
                apiProblem(404, "CARD_AUTHORIZATION_REQUEST_NOT_FOUND"),
                apiProblem(404, "RECEIPT_REQUEST_NOT_FOUND"),
                apiProblem(404, null),
                ApiError.Unexpected(404),
            )
        listOf(true, false).forEach { approved ->
            val discrepancy = TefReleaseDecision.of("DISCREPANCY", approved)
            assertEquals(TefAction.HOLD, discrepancy.action, "$approved")
            notFounds.forEach { error ->
                val decision = TefReleaseDecision.of(error, approved)
                assertEquals(TefAction.HOLD, decision.action, "$approved/$error")
                if (approved) assertTrue(decision.escalate, "$error")
            }
        }
    }

    @Test
    fun thePreAuthorizationUndoesOnlyTheNotFoundThatCitesItsCode() {
        assertTefDecision(
            TefAction.UNDO,
            false,
            TefAuthorizationDecision.of(apiProblem(404, "CARD_AUTHORIZATION_REQUEST_NOT_FOUND"), approved = true),
        )
        listOf(apiProblem(404, "RECEIPT_REQUEST_NOT_FOUND"), apiProblem(404, null), ApiError.Unexpected(404))
            .forEach { error ->
                assertTefDecision(TefAction.HOLD, true, TefAuthorizationDecision.of(error, approved = true))
            }
    }

    @Test
    fun aLocalValidationAfterTheTerminalApprovedUndoesTheCautionOperationsWithoutEscalation() {
        listOf(TefOperationKind.PRE_AUTHORIZATION, TefOperationKind.RELEASE).forEach { kind ->
            val decision = tefDecisionFor(kind).of(LocalValidationException("nsu"), approved = true)
            assertTefDecision(TefAction.UNDO, false, decision)
        }
    }

    @Test
    fun aReleaseRetriedAfterExhaustionIsNeverUndoneByANotFound() =
        runTest {
            val rig = TefOperationRig(TefOperationKind.RELEASE, this)
            rig.respond(ApiError.Network(IOException("rede")))
            val flow = rig.flow()
            assertIs<TefSaleOutcome.Held>(rig.chosen(flow))

            rig.respond(apiProblem(404, "CARD_AUTHORIZATION_REQUEST_NOT_FOUND"))
            assertIs<TefSaleOutcome.Held>(rig.retry(flow))

            assertEquals("release-result", rig.reports.last().endpoint)
            assertTrue(rig.terminal.undos.isEmpty(), "a repetição desfez a liberação")
            assertTrue(rig.terminal.confirms.isEmpty())
            assertEquals(listOf(TefPhase.ESCALATED), rig.journal.all().map { it.phase })
        }

    @Test
    fun aPreAuthorizationRetriedAfterExhaustionFollowsItsOwnTable() =
        runTest {
            val rig = TefOperationRig(TefOperationKind.PRE_AUTHORIZATION, this)
            rig.respond(apiProblem(503, null))
            val flow = rig.flow()
            assertIs<TefSaleOutcome.Held>(rig.chosen(flow))

            rig.respond(apiProblem(404, "RECEIPT_REQUEST_NOT_FOUND"))
            assertIs<TefSaleOutcome.Held>(rig.retry(flow))
            assertTrue(rig.terminal.undos.isEmpty(), "um 404 de outro código desfez a pré-autorização")
            assertEquals("card-result da caução", rig.reports.last().endpoint)

            rig.respond(apiProblem(409, "CARD_REPORT_CONFLICT"))
            assertIs<TefSaleOutcome.Held>(rig.retry(flow))
            assertTrue(rig.terminal.undos.isEmpty(), "CARD_REPORT_CONFLICT desfez a pré-autorização")
            assertEquals(listOf(TefPhase.ESCALATED), rig.journal.all().map { it.phase })
        }

    @Test
    fun aSameKeyRetryAfterANewKeyRetryKeepsTheNewKey() =
        runTest {
            listOf(TefOperationKind.PRE_AUTHORIZATION, TefOperationKind.CAPTURE, TefOperationKind.RELEASE)
                .forEach { kind ->
                    val rig = TefOperationRig(kind, this)
                    rig.respond(apiProblem(503, null), apiProblem(409, "CONCURRENT_UPDATE"), "RECORDED")

                    assertIs<TefSaleOutcome.Recorded>(rig.chosen(rig.flow()), "$kind")

                    val keys = rig.keys
                    assertEquals(3, keys.size, "$kind")
                    assertNotEquals(keys[0], keys[1], "$kind: o 503 não trocou a chave")
                    assertEquals(keys[1], keys[2], "$kind: o CONCURRENT_UPDATE trocou a chave")
                    assertTrue(rig.reports.all { it.endpoint == rig.endpoint }, "$kind")
                }
        }

    @Test
    fun aDoubleRetryOfTheSameHeldOperationReportsOnceAndConfirmsOnce() =
        runTest {
            listOf(TefOperationKind.PRE_AUTHORIZATION, TefOperationKind.CAPTURE, TefOperationKind.RELEASE)
                .forEach { kind ->
                    val rig = TefOperationRig(kind, this)
                    rig.respond(ApiError.Network(IOException("rede")))
                    val flow = rig.flow()
                    assertIs<TefSaleOutcome.Held>(rig.chosen(flow), "$kind")
                    val before = rig.reports.size

                    rig.respond("RECORDED")
                    val outcomes = listOf(async { rig.retry(flow) }, async { rig.retry(flow) }).awaitAll()

                    assertEquals(1, outcomes.count { it is TefSaleOutcome.Recorded }, "$kind: $outcomes")
                    assertEquals(before + 1, rig.reports.size, "$kind: o duplo clique reportou duas vezes")
                    assertEquals(1, rig.terminal.confirms.size, "$kind")
                    assertTrue(rig.journal.all().isEmpty(), "$kind")
                }
        }

    @Test
    fun aRetryAfterTheAcknowledgeHasNothingToRepeat() =
        runTest {
            val rig = TefOperationRig(TefOperationKind.RELEASE, this)
            rig.respond(ApiError.Network(IOException("rede")))
            val flow = rig.flow()
            assertIs<TefSaleOutcome.Held>(rig.chosen(flow))
            val before = rig.reports.size

            flow.acknowledge(rig.op.operationId)
            val held = assertIs<TefSaleOutcome.Held>(rig.retry(flow))

            assertEquals(false, held.canRetry)
            assertEquals(before, rig.reports.size)
            assertTrue(rig.terminal.undos.isEmpty() && rig.terminal.confirms.isEmpty())
        }

    @Test
    fun theJournalReadsEachKindBackAndAnE03RecordInAnyPhaseAsASale() {
        val journal = PreferencesTefJournal(journalNode)
        allKinds.forEach { kind ->
            journal.put(TefJournalEntry("op-$kind", "f", "t", Money.parse("10.00"), "TERM-1", TefPhase.REPORTING, kind))
        }
        TefPhase.entries.forEach { phase -> journalNode.put("e03-$phase", "f|t|10.00|TERM-1|${phase.name}") }

        val read = PreferencesTefJournal(journalNode).all().associateBy { it.saleId }

        allKinds.forEach { kind -> assertEquals(kind, read.getValue("op-$kind").kind) }
        TefPhase.entries.forEach { phase ->
            val entry = read.getValue("e03-$phase")
            assertEquals(TefOperationKind.SALE to phase, entry.kind to entry.phase)
        }
    }

    @Test
    fun aJournalRecordWithAnUnknownOrEmptyKindIsNeverReadAsASale() {
        journalNode.put("unknown", "f|t|10.00|TERM-1|SELLING|FUTURE_KIND")
        journalNode.put("empty", "f|t|10.00|TERM-1|SELLING|")
        journalNode.put("lower", "f|t|10.00|TERM-1|SELLING|release")
        journalNode.put("seven", "f|t|10.00|TERM-1|SELLING|RELEASE|x")

        val read = PreferencesTefJournal(journalNode).all()

        assertTrue(read.none { it.kind == TefOperationKind.SALE }, "$read")
        assertTrue(read.isEmpty(), "$read")
    }
}
