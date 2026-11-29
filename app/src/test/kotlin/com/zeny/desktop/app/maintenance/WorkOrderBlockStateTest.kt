package com.zeny.desktop.app.maintenance

import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.WorkOrderVersion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.WorkOrderResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** O bloqueio da UH pela OS: tipo e período (padrão, a data operacional), a confirmação e a aprovação do OOO. */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkOrderBlockStateTest {
    private val source = FakeMaintenanceSource()
    private var answer: suspend (
        ApprovableAction<WorkOrderVersion>,
    ) -> ApiResponse<WorkOrderVersion>? = { it.run(null) }
    private var approvals = 0

    private fun TestScope.detail(
        order: WorkOrderResponse = workOrder(),
        permissions: Set<String> = MT_MANAGER,
    ): WorkOrderDetailState {
        source.orders[WO_A] = versionOf(order)
        val labels = WorkOrderLabels().also { it.roomNumbers = source.roomMap }
        return WorkOrderDetailState(
            source,
            backgroundScope,
            permissions,
            WO_A,
            labels,
            AuthorNames(source, permissions, null),
            {
                approvals++
                answer(it)
            },
        ) {}.also { runCurrent() }
    }

    @Test
    fun buttonOnlyOnLiveRoomOrdersOfManagers() =
        runTest {
            assertTrue(checkNotNull(detail().block).offered)
            assertFalse(checkNotNull(detail(workOrder(room = null, area = MT_LOBBY)).block).offered)
            assertFalse(checkNotNull(detail(workOrder(status = "DONE")).block).offered)
            assertFalse(checkNotNull(detail(workOrder(status = "CANCELLED")).block).offered)
            assertNull(detail(permissions = MT_RECEPTION).block)
        }

    @Test
    fun opensWithOutOfOrderAndTheOperatingDateAndConfirmsWithRoomAndPeriod() =
        runTest {
            val state = detail()
            val block = checkNotNull(state.block)
            block.open()
            runCurrent()

            assertEquals(BlockKind.OUT_OF_ORDER, block.kind)
            assertEquals("20/11/2026", block.startsOn)
            assertEquals("20/11/2026", block.endsOn)
            assertTrue(block.summary.contains("UH 101"))
            assertTrue(block.summary.contains("Fora de ordem"))
            assertTrue(block.summary.contains("20/11/2026"))

            block.kind = BlockKind.OUT_OF_SERVICE
            block.endsOn = "22/11/2026"
            block.confirm()
            runCurrent()

            assertEquals(listOf("OUT_OF_SERVICE:2026-11-20:2026-11-22:v1"), source.blocks)
            assertFalse(block.visible)
            assertEquals(1, approvals)
        }

    @Test
    fun approvalRetriesWithTheTokenAndTheSameVersion() =
        runTest {
            answer = { it.run("tok-1") }
            val block = checkNotNull(detail().block)
            block.open()
            runCurrent()
            block.confirm()
            runCurrent()

            assertEquals(listOf<String?>("tok-1"), source.blockTokens)
            assertEquals("OUT_OF_ORDER:2026-11-20:2026-11-20:v1", source.blocks.single())
        }

    @Test
    fun cancelledApprovalChangesNothing() =
        runTest {
            answer = { null }
            val state = detail()
            val block = checkNotNull(state.block)
            block.open()
            runCurrent()
            block.confirm()
            runCurrent()

            assertTrue(source.blocks.isEmpty())
            assertTrue(block.visible)
            assertNull(state.notice)
            assertFalse(state.writing)
        }

    @Test
    fun invalidPeriodIsRefusedInTheFieldWithoutTheNetwork() =
        runTest {
            val block = checkNotNull(detail().block)
            block.open()
            runCurrent()
            block.startsOn = "abc"
            block.confirm()
            runCurrent()
            assertTrue(block.error != null)
            block.startsOn = "21/11/2026"
            block.endsOn = "20/11/2026"
            block.confirm()
            assertEquals(MaintenanceText.BLOCK_END_BEFORE_START, block.error)
            block.startsOn = "20/11/2026"
            block.endsOn = "21/11/2027"
            block.confirm()
            assertEquals(MaintenanceText.BLOCK_TOO_LONG, block.error)
            runCurrent()
            assertTrue(source.blocks.isEmpty() && approvals == 0)
        }

    @Test
    fun areaOrderIsRefusedByTheServerWithTheCatalogMessage() =
        runTest {
            val state = detail(workOrder(room = null, area = MT_LOBBY))
            val block = checkNotNull(state.block)
            block.open()
            runCurrent()
            answer = { _ -> throw ApiError.Problem(422, "WORK_ORDER_NOT_ROOM", null, emptyList()) }
            block.confirm()
            runCurrent()

            assertEquals("O bloqueio só vale para uma UH, não para uma área comum.", state.notice)
        }

    @Test
    fun staleVersionRereadsAndKeepsTheForm() =
        runTest {
            val state = detail()
            val block = checkNotNull(state.block)
            block.open()
            runCurrent()
            block.endsOn = "22/11/2026"
            source.fail("block", ApiError.PreconditionFailed(null))
            block.confirm()
            runCurrent()

            assertEquals(MaintenanceText.STALE, state.notice)
            assertEquals("22/11/2026", block.endsOn)
            assertTrue(block.visible)
        }

    @Test
    fun summaryNeverShowsAnUnconfirmedRoomAsIfItWereKnown() =
        runTest {
            source.orders[WO_A] = versionOf()
            val state =
                WorkOrderDetailState(
                    source,
                    backgroundScope,
                    MT_MAINTENANCE,
                    WO_A,
                    WorkOrderLabels(),
                    AuthorNames(source, MT_MAINTENANCE, null),
                    { it.run(null) },
                ) {}.also { runCurrent() }
            val block = checkNotNull(state.block)
            block.open()
            runCurrent()

            assertTrue(block.summary.startsWith(MaintenanceText.NO_ROOM_NUMBER))
            assertFalse(block.summary.contains("UH —"))
            assertTrue(block.summary.contains("20/11/2026"))
        }
}
