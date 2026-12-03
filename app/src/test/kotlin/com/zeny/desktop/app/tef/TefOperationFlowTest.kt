package com.zeny.desktop.app.tef

import com.zeny.desktop.app.folio.AUTHORIZATION_ID
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CardMethod
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** O `TefSaleFlow` da pré-autorização, da captura e da liberação: fonte falsa, simulador em memória, tempo virtual. */
@OptIn(ExperimentalCoroutinesApi::class)
class TefOperationFlowTest {
    private val verbs =
        mapOf(
            TefOperationKind.SALE to "sell",
            TefOperationKind.PRE_AUTHORIZATION to "preAuthorize",
            TefOperationKind.CAPTURE to "capture",
            TefOperationKind.RELEASE to "release",
        )

    @Test
    fun recordedJournalsRecordedBeforeConfirmingAndReportsToTheEndpointOfTheKind() =
        runTest {
            cautionKinds.forEach { kind ->
                val rig = TefOperationRig(kind, this)
                val id = rig.op.operationId
                val verb = "${verbs.getValue(kind)}:$id"

                val recorded = assertIs<TefSaleOutcome.Recorded>(rig.chosen(rig.flow()), "$kind")

                assertEquals(listOf(verb, "confirm:$id"), rig.terminal.calls, "$kind")
                assertEquals(TefPhase.SELLING, rig.terminal.phaseAt[verb], "$kind")
                assertEquals(TefPhase.RECORDED, rig.terminal.phaseAt["confirm:$id"], "$kind")
                assertTrue(rig.journal.all().isEmpty() && rig.store.all().isEmpty(), "$kind")
                val report = rig.reports.single()
                assertEquals(rig.endpoint, report.endpoint, "$kind")
                assertEquals(rig.targetId, report.targetId, "$kind")
                assertEquals(1, rig.sourceReportCount, "$kind: um reporte só, no endpoint do tipo")
                val entry = report.journalAt.single()
                assertEquals(TefPhase.REPORTING, entry.phase, "$kind")
                assertEquals(kind, entry.kind)
                assertEquals(rig.targetId, entry.targetId)
                val input = report.input
                assertTrue(input.approved)
                assertEquals(rig.op.amount, input.amount)
                assertEquals(TERMINAL_ID, input.terminalId)
                assertEquals("SIMULADOR", input.acquirer)
                assertNotEquals(AUTHORIZATION_NSU, input.nsu, "$kind: o NSU reportado é o da operação")
                assertTrue(Regex("[0-9]{6,12}").matches(input.nsu.orEmpty()))
                assertEquals(input.brand, recorded.brand)
                assertEquals(input.last4, recorded.last4)
            }
        }

    @Test
    fun captureAndReleaseGiveTheTerminalTheNsuOfThePreAuthorization() =
        runTest {
            cautionKinds.forEach { kind ->
                val rig = TefOperationRig(kind, this)

                rig.chosen(rig.flow())

                val expected =
                    if (kind ==
                        TefOperationKind.PRE_AUTHORIZATION
                    ) {
                        emptyList()
                    } else {
                        listOf(AUTHORIZATION_NSU)
                    }
                assertEquals(expected, rig.terminal.authorizationNsus, "$kind")
            }
        }

    @Test
    fun concurrentUpdateThenRecordedReportsTwiceWithTheSameKey() =
        runTest {
            cautionKinds.forEach { kind ->
                val rig = TefOperationRig(kind, this)
                rig.respond(apiProblem(409, "CONCURRENT_UPDATE"), "RECORDED")

                assertIs<TefSaleOutcome.Recorded>(rig.chosen(rig.flow()), "$kind")

                assertEquals(2, rig.keys.size, "$kind")
                assertEquals(rig.keys[0], rig.keys[1], "$kind")
                assertEquals(1, rig.terminal.confirms.size)
            }
        }

    @Test
    fun serverErrorThenRecordedReportsWithANewKey() =
        runTest {
            cautionKinds.forEach { kind ->
                val rig = TefOperationRig(kind, this)
                rig.respond(apiProblem(503, null), "RECORDED")

                assertIs<TefSaleOutcome.Recorded>(rig.chosen(rig.flow()), "$kind")

                assertEquals(2, rig.keys.size, "$kind")
                assertNotEquals(rig.keys[0], rig.keys[1], "$kind")
            }
        }

    @Test
    fun threeNetworkErrorsHoldEscalatedAndTheRetryUsesAnotherKey() =
        runTest {
            cautionKinds.forEach { kind ->
                val rig = TefOperationRig(kind, this)
                rig.respond(ApiError.Network(IOException("rede")))
                val flow = rig.flow()

                val held = assertIs<TefSaleOutcome.Held>(rig.chosen(flow), "$kind")

                assertTrue(held.canRetry, "$kind")
                assertEquals(3, rig.keys.toSet().size, "$kind")
                assertTrue(rig.terminal.confirms.isEmpty() && rig.terminal.undos.isEmpty(), "$kind")
                assertEquals(listOf(TefPhase.ESCALATED), rig.journal.all().map { it.phase }, "$kind")

                rig.respond("RECORDED")
                assertIs<TefSaleOutcome.Recorded>(rig.retry(flow), "$kind")

                assertEquals(4, rig.keys.toSet().size, "$kind: a repetição usa outra chave")
                assertEquals(rig.endpoint, rig.reports.last().endpoint)
                assertEquals(1, rig.terminal.confirms.size)
                assertTrue(rig.journal.all().isEmpty())
            }
        }

    @Test
    fun declinedAtTheTerminalIsReportedAndNothingIsConfirmedNorUndone() =
        runTest {
            cautionKinds.forEach { kind ->
                val rig = TefOperationRig(kind, this)
                rig.respond("DECLINED")

                assertIs<TefSaleOutcome.Declined>(rig.chosen(rig.flow(), approve = false), "$kind")

                val input = rig.reports.single().input
                assertFalse(input.approved)
                assertEquals("05", input.declineCode)
                assertEquals(null, input.nsu)
                assertTrue(rig.terminal.confirms.isEmpty() && rig.terminal.undos.isEmpty(), "$kind")
                assertTrue(rig.journal.all().isEmpty())
            }
        }

    @Test
    fun cancelledBeforeTheChoiceReportsNothing() =
        runTest {
            cautionKinds.forEach { kind ->
                val rig = TefOperationRig(kind, this)
                val outcome = rig.start(rig.flow())
                runCurrent()
                rig.simulator.cancel(rig.op.operationId)

                assertIs<TefSaleOutcome.Declined>(outcome.await(), "$kind")
                assertEquals(0, rig.sourceReportCount)
                assertTrue(rig.journal.all().isEmpty())
            }
        }

    @Test
    fun releaseDiscrepancyAndNotFoundNeverUndoAndStayEscalatedAcrossOpenings() =
        runTest {
            listOf<Any>("DISCREPANCY", apiProblem(404, "CARD_AUTHORIZATION_REQUEST_NOT_FOUND")).forEach { answer ->
                val rig = TefOperationRig(TefOperationKind.RELEASE, this)
                rig.respond(answer)

                assertIs<TefSaleOutcome.Held>(rig.chosen(rig.flow()), "$answer")

                assertTrue(rig.terminal.undos.isEmpty(), "$answer: a liberação nunca é desfeita")
                assertTrue(rig.terminal.confirms.isEmpty(), "$answer")
                assertEquals(listOf(TefPhase.ESCALATED), rig.journal.all().map { it.phase }, "$answer")
                val reopened = RecordingTerminal(TefSimulator(rig.store), rig.journal)
                val interrupted = TefSaleFlow(reopened, rig.journal, backgroundScope).recover()
                assertEquals(listOf(false), interrupted.map { it.undone })
                assertEquals(listOf(TefOperationKind.RELEASE), interrupted.map { it.kind })
                assertTrue(reopened.calls.isEmpty(), "$answer: a recuperação não a desfaz")
            }
        }

    @Test
    fun cardReportConflictNeverUndoesInAnyOperation() =
        runTest {
            (listOf(TefOperationKind.SALE) + cautionKinds).forEach { kind ->
                val rig = TefOperationRig(kind, this)
                rig.respond(apiProblem(409, "CARD_REPORT_CONFLICT"))

                assertIs<TefSaleOutcome.Held>(rig.chosen(rig.flow()), "$kind")

                assertTrue(rig.terminal.undos.isEmpty(), "$kind: CARD_REPORT_CONFLICT desfez")
                assertEquals(listOf(TefPhase.ESCALATED), rig.journal.all().map { it.phase }, "$kind")
            }
        }

    @Test
    fun eachRetryOnlyServesItsOwnFamilyAndOtherwiseCallsNothing() =
        runTest {
            (listOf(TefOperationKind.SALE) + cautionKinds).forEach { kind ->
                val rig = TefOperationRig(kind, this)
                rig.respond(ApiError.Network(IOException("rede")))
                val flow = rig.flow()
                assertIs<TefSaleOutcome.Held>(rig.chosen(flow))
                val reports = rig.sourceReportCount
                val calls = rig.terminal.calls.toList()

                val wrong =
                    when (kind) {
                        TefOperationKind.SALE, TefOperationKind.CAPTURE -> {
                            flow.retryAuthorizationReport(rig.authorizations, rig.op.operationId)
                        }

                        else -> {
                            flow.retryReport(rig.receipts, rig.op.operationId)
                        }
                    }

                val held = assertIs<TefSaleOutcome.Held>(wrong, "$kind")
                assertFalse(held.canRetry)
                assertTrue("Não há reporte a repetir" in held.text, held.text)
                assertEquals(reports, rig.sourceReportCount, "$kind: chamou a fonte")
                assertEquals(calls, rig.terminal.calls, "$kind: chamou o terminal")
                assertEquals(listOf(TefPhase.ESCALATED), rig.journal.all().map { it.phase })
                assertIs<TefSaleOutcome.Held>(rig.retry(flow), "$kind: a repetição certa ainda serve")
            }
        }

    @Test
    fun aSaleAndAPreAuthorizationStartedTogetherGoThroughTheTerminalOneAtATime() =
        runTest {
            val rig = TefOperationRig(TefOperationKind.PRE_AUTHORIZATION, this)
            val flow = rig.flow()
            val sale = TefSale("venda-1", rig.op.amount, CardMethod.CREDIT, TERMINAL_ID)

            val a = async { flow.run(rig.receipts, FOLIO_ID, RECEIPT_REQUEST_ID, sale) }
            val b = rig.start(flow)
            runCurrent()
            assertEquals(listOf("sell:venda-1"), rig.terminal.calls)
            assertEquals(TefOperationKind.SALE, rig.simulator.prompt?.kind)
            rig.simulator.choose(true)
            runCurrent()
            assertEquals(TefOperationKind.PRE_AUTHORIZATION, rig.simulator.prompt?.kind)
            rig.simulator.choose(true)

            assertIs<TefSaleOutcome.Recorded>(a.await())
            assertIs<TefSaleOutcome.Recorded>(b.await())
            val id = rig.op.operationId
            assertEquals(
                listOf("sell:venda-1", "confirm:venda-1", "preAuthorize:$id", "confirm:$id"),
                rig.terminal.calls,
            )
            assertEquals(1, rig.receipts.reportCalls.size)
            assertEquals(
                AUTHORIZATION_ID,
                rig.authorizations.authorizationReportCalls
                    .single()
                    .id,
            )
        }

    @Test
    fun anOperationOfAnotherKindIsRefusedBeforeTheTerminal() =
        runTest {
            val rig = TefOperationRig(TefOperationKind.RELEASE, this)
            val flow = rig.flow()

            assertFailsWith<IllegalArgumentException> {
                flow.runCapture(rig.receipts, FOLIO_ID, RECEIPT_REQUEST_ID, rig.op, AUTHORIZATION_NSU)
            }
            assertFailsWith<IllegalArgumentException> {
                flow.runPreAuthorization(rig.authorizations, FOLIO_ID, AUTHORIZATION_ID, rig.op)
            }

            assertTrue(rig.terminal.calls.isEmpty())
            assertTrue(rig.journal.all().isEmpty())
        }
}
