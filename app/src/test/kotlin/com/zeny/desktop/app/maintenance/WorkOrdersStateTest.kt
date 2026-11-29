package com.zeny.desktop.app.maintenance

import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.core.facade.WorkOrderPriority
import com.zeny.desktop.core.facade.WorkOrderStatus
import com.zeny.desktop.core.http.Page
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A lista da área "Manutenção": linhas, filtros, páginas, leituras de apoio por permissão e a abertura. */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkOrdersStateTest {
    private val source = FakeMaintenanceSource()

    private fun TestScope.state(permissions: Set<String> = MT_MANAGER): WorkOrdersState =
        WorkOrdersState(source, backgroundScope, permissions, AuthorNames(source, permissions, null)) { it.run(null) }
            .also { runCurrent() }

    private fun listed(vararg orders: com.zeny.desktop.sdk.model.WorkOrderResponse) {
        source.pages[null] = Page(orders.toList(), null)
        orders.forEach { source.orders[it.id.toString()] = versionOf(it) }
    }

    @Test
    fun openedOrderAppearsOpenWithNumber() =
        runTest {
            val state = state(MT_RECEPTION)
            val form = assertNotNull(state.form)
            form.open()
            runCurrent()
            form.chooseRoom(MT_ROOM_101)
            form.category = com.zeny.desktop.core.facade.WorkOrderCategory.PLUMBING
            form.description = "  $LEAK  "
            form.submit()
            runCurrent()

            val line = assertNotNull(state.items).single()
            assertEquals("OPEN", line.status)
            assertEquals("Aberta", line.statusLabel)
            assertEquals("OS-2026-000001", line.number)
            assertEquals(com.zeny.desktop.core.facade.WorkOrderOrigin.RECEPTION, source.opened.single().origin)
            assertEquals(
                LEAK,
                source.opened
                    .single()
                    .description
                    .trim(),
            )
        }

    @Test
    fun linesShowLocationAndAssigneeWithLabels() =
        runTest {
            listed(
                workOrder(assignee = MT_EMPLOYEE),
                workOrder(WO_B, room = null, area = MT_LOBBY, number = "OS-2026-000002"),
            )
            val state = state()

            val lines = assertNotNull(state.items)
            assertEquals("UH 101", lines[0].location)
            assertEquals("Joana Técnica", lines[0].assignee)
            assertEquals("Lobby", lines[1].location)
            assertEquals("Sem responsável", lines[1].assignee)
            assertEquals("Hidráulica", lines[0].categoryLabel)
            assertEquals("Alta", lines[0].priorityLabel)
            assertEquals("Recepção", lines[0].originLabel)
        }

    @Test
    fun unknownEnumsAndMissingLocationDoNotBreak() =
        runTest {
            listed(workOrder(status = "ON_FIRE", category = "ROBOTS", priority = "MEH", origin = "DRONE", room = null))
            val state = state()

            val line = assertNotNull(state.items).single()
            assertEquals("Outro (ON_FIRE)", line.statusLabel)
            assertEquals("Outro (ROBOTS)", line.categoryLabel)
            assertEquals("Outro (MEH)", line.priorityLabel)
            assertEquals("Outro (DRONE)", line.originLabel)
            assertEquals("—", line.location)
        }

    @Test
    fun filtersGoToTheRead() =
        runTest {
            val state = state()
            state.setStatus(WorkOrderStatus.ON_HOLD)
            runCurrent()
            state.setRoom(MT_ROOM_101)
            state.setPriority(WorkOrderPriority.URGENT)
            state.setAssignee(MT_EMPLOYEE)
            runCurrent()

            val last = source.filters.last()
            assertEquals(WorkOrderStatus.ON_HOLD, last.status)
            assertEquals(MT_ROOM_101, last.roomId)
            assertNull(last.areaId)
            assertEquals(WorkOrderPriority.URGENT, last.priority)
            assertEquals(MT_EMPLOYEE, last.assigneeEmployeeId)

            state.setArea(MT_LOBBY)
            runCurrent()
            assertEquals(MT_LOBBY, source.filters.last().areaId)
            assertNull(source.filters.last().roomId)
        }

    @Test
    fun loadMoreFollowsTheCursor() =
        runTest {
            source.pages[null] = Page(listOf(workOrder()), "c2")
            source.pages["c2"] = Page(listOf(workOrder(WO_B, number = "OS-2026-000002")), null)
            val state = state()
            assertTrue(state.hasMore)

            state.loadMore()
            runCurrent()

            assertEquals(listOf("OS-2026-000001", "OS-2026-000002"), assertNotNull(state.items).map { it.number })
            assertFalse(state.hasMore)
        }

    @Test
    fun oldAnswerDoesNotOverwriteTheNewOne() =
        runTest {
            source.pages[null] = Page(listOf(workOrder()), null)
            val slow = CompletableDeferred<Unit>()
            source.gates["page"] = slow
            val state =
                WorkOrdersState(source, backgroundScope, MT_MANAGER, AuthorNames(source, MT_MANAGER, null)) {
                    it.run(null)
                }
            runCurrent()
            source.gates.remove("page")
            source.pages[null] = Page(listOf(workOrder(WO_B, number = "OS-2026-000009")), null)
            state.refresh()
            runCurrent()
            slow.complete(Unit)
            runCurrent()

            assertEquals(listOf("OS-2026-000009"), assertNotNull(state.items).map { it.number })
        }

    @Test
    fun receptionPermissionSetWorks() =
        runTest {
            source.employeeList = null
            listed(workOrder(assignee = MT_EMPLOYEE))
            val state = state(MT_RECEPTION)

            assertTrue(state.employeeOptions.isEmpty())
            assertTrue(state.roomOptions.isNotEmpty())
            assertEquals("—", assertNotNull(state.items).single().assignee)
            assertEquals("UH 101", state.items!!.single().location)
            assertNotNull(state.form)
        }

    @Test
    fun maintenancePermissionSetWorks() =
        runTest {
            source.employeeList = null
            source.areaList = null
            source.roomMap = null
            listed(workOrder(assignee = MT_EMPLOYEE))
            val state = state(MT_MAINTENANCE)

            assertTrue(state.employeeOptions.isEmpty() && state.roomOptions.isEmpty() && state.areaOptions.isEmpty())
            val line = assertNotNull(state.items).single()
            assertEquals("UH —", line.location)
            assertEquals("—", line.assignee)
            assertNull(state.error)
        }

    @Test
    fun supportReadsFailingWith403DoNotBringTheListDown() =
        runTest {
            source.employeeList = null
            source.areaList = null
            source.roomMap = null
            listed(workOrder())
            val state = state(MT_MANAGER)

            assertEquals(1, assertNotNull(state.items).size)
            assertNull(state.error)
            assertTrue(state.areaOptions.isEmpty())
        }

    @Test
    fun noRequestPermissionNoForm() =
        runTest {
            assertNull(state(setOf(MT_READ)).form)
        }
}
