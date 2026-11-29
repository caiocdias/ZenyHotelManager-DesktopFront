package com.zeny.desktop.app.maintenance

import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.WorkOrderVersion
import com.zeny.desktop.core.http.ApiResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** O detalhe: a leitura com a versão, as ações por situação, as recusas, a aprovação e as observações. */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkOrderDetailStateTest {
    private val source = FakeMaintenanceSource()
    private val changed = mutableListOf<WorkOrderVersion>()
    private var approvals = 0
    private var approveWith: (suspend (ApprovableAction<WorkOrderVersion>) -> ApiResponse<WorkOrderVersion>?) =
        { it.run(null) }

    private fun TestScope.detail(
        permissions: Set<String> = MT_MANAGER,
        status: String = "OPEN",
    ): WorkOrderDetailState {
        source.orders[WO_A] = versionOf(workOrder(status = status))
        return WorkOrderDetailState(
            source,
            backgroundScope,
            permissions,
            WO_A,
            WorkOrderLabels(),
            AuthorNames(source, permissions, null),
            {
                approvals++
                approveWith(it)
            },
        ) { changed += it }.also { runCurrent() }
    }

    private fun WorkOrderDetailState.actionNames() = actions.map { it.name }

    @Test
    fun requestOnlyHasNoManagementActions() =
        runTest {
            val state = detail(MT_RECEPTION)

            assertEquals("v1", state.version?.etag)
            assertFalse(state.canManage)
            assertTrue(state.actions.isEmpty())
            assertNotNull(state.view)
        }

    @Test
    fun actionsBySituation() =
        runTest {
            assertEquals(listOf("START", "HOLD", "CANCEL"), detail(status = "OPEN").actionNames())
            assertEquals(listOf("HOLD", "COMPLETE", "CANCEL"), detail(status = "IN_PROGRESS").actionNames())
            assertEquals(listOf("RESUME", "CANCEL"), detail(status = "ON_HOLD").actionNames())
            assertTrue(detail(status = "DONE").actions.isEmpty())
            assertTrue(detail(status = "CANCELLED").actions.isEmpty())
            val unknown = detail(status = "ON_FIRE")
            assertTrue(unknown.actions.isEmpty())
            val situation = unknown.view?.lines?.first { it.startsWith("Situação") }
            assertEquals("Situação: Outro (ON_FIRE)", situation)
        }

    @Test
    fun lifecycleToDone() =
        runTest {
            val state = detail()
            state.perform(WorkOrderAction.START)
            runCurrent()
            assertEquals("IN_PROGRESS", state.version?.order?.status)

            state.perform(WorkOrderAction.HOLD)
            state.holdReason = "  $REASON  "
            state.confirm()
            runCurrent()
            assertEquals("ON_HOLD", state.version?.order?.status)

            state.perform(WorkOrderAction.RESUME)
            runCurrent()
            state.perform(WorkOrderAction.COMPLETE)
            state.completionNotes = "Trocado o vedante"
            state.laborCost = "12,5"
            state.partsCost = "1.234,56"
            state.thirdPartyCost = "0"
            state.confirm()
            runCurrent()

            assertEquals("DONE", state.version?.order?.status)
            assertTrue(state.actions.isEmpty())
            assertEquals(listOf("start:v1", "hold:$REASON:v2", "resume:v3", "complete:v4"), source.writes)
            val done = source.completions.single()
            assertEquals("12.50", done.laborCost?.toApi())
            assertEquals("1234.56", done.partsCost?.toApi())
            assertEquals("0.00", done.thirdPartyCost?.toApi())
            assertEquals("DONE", changed.last().order.status)
        }

    @Test
    fun completionCostsAreRefusedInTheFieldWithoutTheNetwork() =
        runTest {
            val state = detail(status = "IN_PROGRESS")
            state.perform(WorkOrderAction.COMPLETE)
            listOf("-1", "100000", "100.000,00", "12,345", "abc", "").forEach { bad ->
                state.laborCost = bad
                state.partsCost = "0"
                state.thirdPartyCost = "0"
                state.confirm()
                runCurrent()
                assertNotNull(state.costError(CostField.LABOR), "custo '$bad' devia ser recusado")
            }
            assertTrue(source.writes.isEmpty())

            state.laborCost = "99999,99"
            state.confirm()
            runCurrent()
            assertEquals(
                "99999.99",
                source.completions
                    .single()
                    .laborCost
                    ?.toApi(),
            )
        }

    @Test
    fun completionStartsFromTheCostsRead() =
        runTest {
            source.orders[WO_A] = versionOf(workOrder(status = "IN_PROGRESS", labor = "10.00"))
            val state =
                WorkOrderDetailState(
                    source,
                    backgroundScope,
                    MT_MANAGER,
                    WO_A,
                    WorkOrderLabels(),
                    AuthorNames(source, MT_MANAGER, null),
                    { it.run(null) },
                ) {}
            runCurrent()
            state.perform(WorkOrderAction.COMPLETE)

            assertEquals(BigDecimal("10.00"), BigDecimal(state.laborCost.replace(',', '.')))
        }

    @Test
    fun staleVersionRereads() =
        runTest {
            val state = detail()
            // outra sessão agiu: o servidor já tem a versão v9, em andamento
            state.perform(WorkOrderAction.HOLD)
            state.holdReason = REASON
            source.orders[WO_A] = WorkOrderVersion(workOrder(status = "IN_PROGRESS"), "v9")
            source.fail("hold:$REASON", ApiError.PreconditionFailed(null))
            state.confirm()
            runCurrent()

            assertEquals(MaintenanceText.STALE, state.notice)
            assertEquals("v9", state.version?.etag)
            assertEquals("IN_PROGRESS", state.version?.order?.status)
            assertEquals(REASON, state.holdReason)
            assertEquals(1, source.writes.size)
        }

    @Test
    fun transitionRefusedInPortuguese() =
        runTest {
            val state = detail()
            source.fail("start", ApiError.Problem(409, "WORK_ORDER_TRANSITION_NOT_ALLOWED", null, emptyList()))
            state.perform(WorkOrderAction.START)
            runCurrent()

            assertEquals("Esta ação não vale para a situação atual da ordem de serviço.", state.notice)
            assertEquals(1, source.writes.size)
        }

    @Test
    fun cancelGoesThroughApproval() =
        runTest {
            val state = detail()
            state.perform(WorkOrderAction.CANCEL)
            state.cancelReason = " $REASON "
            state.confirm()
            runCurrent()

            assertEquals(1, approvals)
            assertEquals("CANCELLED", state.version?.order?.status)
            assertEquals("cancel:$REASON:v1", source.writes.single())
        }

    @Test
    fun cancelledApprovalChangesNothing() =
        runTest {
            val state = detail()
            approveWith = { null }
            state.perform(WorkOrderAction.CANCEL)
            state.cancelReason = REASON
            state.confirm()
            runCurrent()

            assertTrue(source.writes.isEmpty())
            assertEquals("OPEN", state.version?.order?.status)
            assertNull(state.notice)
            assertFalse(state.writing)
            assertEquals(REASON, state.cancelReason)
        }

    @Test
    fun emptyReasonIsRefusedBeforeTheNetwork() =
        runTest {
            val state = detail()
            state.perform(WorkOrderAction.HOLD)
            state.holdReason = "   "
            state.confirm()
            runCurrent()

            assertNotNull(state.reasonError)
            assertTrue(source.writes.isEmpty())
        }

    @Test
    fun unknownOutcomeRereadsWithoutRepeating() =
        runTest {
            val state = detail()
            source.fail("start", IOException("caiu"))
            state.perform(WorkOrderAction.START)
            runCurrent()

            assertEquals(MaintenanceText.UNKNOWN_OUTCOME, state.notice)
            assertEquals(1, source.writes.size)
            assertNotNull(state.version)
        }

    @Test
    fun noteAppearsWithAuthorAndKeepsTheVersion() =
        runTest {
            val state = detail(MT_RECEPTION)
            state.noteText = "  Voltei lá  "
            state.addNote()
            runCurrent()

            assertEquals("v1", state.version?.etag)
            val note = state.view?.notes?.single()
            assertEquals("Voltei lá", note?.text)
            assertEquals("Outro usuário", note?.author)
            assertEquals("", state.noteText)
        }

    @Test
    fun noteNeedsRequestOrManage() =
        runTest {
            val state = detail(setOf(MT_READ))
            assertFalse(state.canNote)
            state.noteText = "x"
            state.addNote()
            runCurrent()
            assertTrue(source.writes.isEmpty())
        }

    @Test
    fun viewShowsGenericLabelsWhenLookupsAreMissing() =
        runTest {
            val state = detail()
            val lines = assertNotNull(state.view).lines
            assertTrue(lines.any { it == "Local: UH —" }, lines.toString())
            assertTrue(lines.any { it.startsWith("Categoria: Hidráulica") })
        }
}
