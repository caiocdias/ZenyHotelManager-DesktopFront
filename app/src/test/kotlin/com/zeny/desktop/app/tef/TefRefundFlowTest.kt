package com.zeny.desktop.app.tef

import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** O estorno TEF no `TefSaleFlow`: o NSU da venda só vai ao terminal, e o reporte segue a tabela do estorno. */
@OptIn(ExperimentalCoroutinesApi::class)
class TefRefundFlowTest {
    private val kind = TefOperationKind.REFUND
    private val node = Preferences.userRoot().node("com/zeny/desktop/test/tef-refund-${System.nanoTime()}")

    @AfterTest
    fun cleanUp() = node.removeNode()

    @Test
    fun recordedConfirmsAndReportsTheRefundNsuNeverTheSaleNsu() =
        runTest {
            val rig = TefOperationRig(kind, this)
            val id = rig.op.operationId

            assertIs<TefSaleOutcome.Recorded>(rig.chosen(rig.flow()))

            assertEquals(listOf("refund:$id", "confirm:$id"), rig.terminal.calls)
            assertEquals(listOf(SALE_NSU), rig.terminal.authorizationNsus, "o terminal recebe o NSU da venda")
            val report = rig.reports.single()
            assertEquals("card-result da devolução", report.endpoint)
            assertEquals(rig.targetId, report.targetId)
            assertEquals(TefOperationKind.REFUND, report.journalAt.single().kind)
            assertNotEquals(SALE_NSU, report.input.nsu, "o NSU reportado é o do estorno")
            assertTrue(Regex("[0-9]{6,12}").matches(report.input.nsu.orEmpty()))
            assertEquals(rig.op.amount, report.input.amount)
            assertTrue(rig.journal.all().isEmpty())
        }

    @Test
    fun aNotFoundUndoesTheRefundAndACardReportConflictDoesNot() =
        runTest {
            val notFound = TefOperationRig(kind, this)
            notFound.respond(apiProblem(404, null))
            assertIs<TefSaleOutcome.Undone>(notFound.chosen(notFound.flow()))
            assertEquals(1, notFound.terminal.undos.size)

            val conflict = TefOperationRig(kind, this)
            conflict.respond(apiProblem(409, "CARD_REPORT_CONFLICT"))
            val held = assertIs<TefSaleOutcome.Held>(conflict.chosen(conflict.flow()))
            assertTrue(held.canRetry)
            assertTrue(conflict.terminal.undos.isEmpty())
            assertTrue(conflict.terminal.confirms.isEmpty())
        }

    @Test
    fun afterA5xxTheReportUsesANewKeyAndAfterAConcurrentUpdateTheSameKey() =
        runTest {
            val server = TefOperationRig(kind, this)
            server.respond(apiProblem(503, null), "RECORDED")
            assertIs<TefSaleOutcome.Recorded>(server.chosen(server.flow()))
            assertEquals(2, server.keys.size)
            assertNotEquals(server.keys[0], server.keys[1])

            val network = TefOperationRig(kind, this)
            network.respond(ApiError.Network(IOException("caiu")), "RECORDED")
            assertIs<TefSaleOutcome.Recorded>(network.chosen(network.flow()))
            assertNotEquals(network.keys[0], network.keys[1])

            val concurrent = TefOperationRig(kind, this)
            concurrent.respond(apiProblem(409, "CONCURRENT_UPDATE"), "RECORDED")
            assertIs<TefSaleOutcome.Recorded>(concurrent.chosen(concurrent.flow()))
            assertEquals(concurrent.keys[0], concurrent.keys[1])
        }

    @Test
    fun unknownOutcomeHoldsWithoutConfirmingAndTheRetryUsesTheRefundEndpoint() =
        runTest {
            val rig = TefOperationRig(kind, this)
            rig.respond("SOMETHING_NEW", "RECORDED")
            val flow = rig.flow()
            val held = assertIs<TefSaleOutcome.Held>(rig.chosen(flow))
            assertTrue(held.canRetry)
            assertTrue(rig.terminal.confirms.isEmpty() && rig.terminal.undos.isEmpty())

            assertIs<TefSaleOutcome.Recorded>(rig.retry(flow))
            assertEquals(listOf("card-result da devolução"), rig.reports.map { it.endpoint }.distinct())
            assertNotEquals(rig.keys[0], rig.keys[1])
        }

    @Test
    fun declinedAtTheTerminalReportsTheRefusalAndNothingIsUndone() =
        runTest {
            val rig = TefOperationRig(kind, this)
            rig.respond("DECLINED")
            val declined = assertIs<TefSaleOutcome.Declined>(rig.chosen(rig.flow(), approve = false))
            assertTrue("reembolsável" in declined.text, declined.text)
            assertFalse(
                rig.reports
                    .single()
                    .input.approved,
            )
            assertTrue(rig.terminal.undos.isEmpty())
        }

    @Test
    fun theRefundJournalEntryIsReadBackAsARefundAndRecoveredLikeTheOthers() =
        runTest {
            val journal = PreferencesTefJournal(node)
            val entry =
                TefJournalEntry(
                    tefOperation(kind).operationId,
                    FOLIO_ID,
                    "60000000-0000-0000-0000-0000000000b1",
                    tefOperation(kind).amount,
                    TERMINAL_ID,
                    TefPhase.REPORTING,
                    kind,
                )
            journal.put(entry)
            assertEquals(listOf(entry), journal.all())
            assertFalse(SALE_NSU in node.dump())

            val rig = TefOperationRig(kind, this, journal = journal)
            val recovered = rig.flow().recover().single()
            assertTrue(recovered.undone)
            assertEquals(kind, recovered.kind)
            assertTrue("estorno" in recovered.noticeText(), recovered.noticeText())
        }
}
