package com.zeny.desktop.app.maintenance

import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.core.facade.WorkOrderCategory
import com.zeny.desktop.core.facade.WorkOrderLocation
import com.zeny.desktop.core.facade.WorkOrderOrigin
import com.zeny.desktop.core.facade.WorkOrderPriority
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A abertura: UH ou área, a origem padrão pelas permissões, o prazo local e as recusas. */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkOrderOpenFormStateTest {
    private val source = FakeMaintenanceSource()
    private var state: WorkOrdersState? = null

    private fun TestScope.form(permissions: Set<String> = MT_RECEPTION): WorkOrderOpenFormState {
        val authors = AuthorNames(source, permissions, null)
        val created = WorkOrdersState(source, backgroundScope, permissions, authors) { it.run(null) }
        runCurrent()
        state = created
        return checkNotNull(created.form)
    }

    private fun WorkOrderOpenFormState.ready() {
        open()
        chooseRoom(MT_ROOM_101)
        category = WorkOrderCategory.ELECTRICAL
        description = LEAK
    }

    @Test
    fun originDefaultsByPermission() {
        assertEquals(WorkOrderOrigin.MAINTENANCE, defaultOrigin(setOf(MT_MANAGE, "housekeeping.assignments.manage")))
        assertEquals(WorkOrderOrigin.HOUSEKEEPING, defaultOrigin(setOf("housekeeping.assignments.manage")))
        assertEquals(WorkOrderOrigin.RECEPTION, defaultOrigin(setOf(MT_REQUEST)))
    }

    @Test
    fun roomOrAreaNeverBoth() =
        runTest {
            val form = form()
            form.open()
            form.chooseRoom(MT_ROOM_101)
            form.chooseArea(MT_LOBBY)
            assertNull(form.roomId)
            assertEquals(MT_LOBBY, form.areaId)
            form.chooseRoom(MT_ROOM_205)
            assertNull(form.areaId)
        }

    @Test
    fun submitSendsTrimmedDescriptionPriorityAndOrigin() =
        runTest {
            val form = form()
            form.ready()
            form.description = "  $LEAK  "
            form.priority = WorkOrderPriority.URGENT
            form.submit()
            runCurrent()

            val input = source.opened.single()
            assertEquals(WorkOrderLocation.Room(MT_ROOM_101), input.location)
            assertEquals(LEAK, input.description)
            assertEquals(WorkOrderPriority.URGENT, input.priority)
            assertEquals(WorkOrderOrigin.RECEPTION, input.origin)
            assertNull(input.dueAt)
            assertEquals(1, state?.items?.size)
            assertFalse(form.visible)
        }

    @Test
    fun dueIsLocalToTheHotel() =
        runTest {
            val form = form()
            form.ready()
            form.dueDate = "05/12/2026"
            form.dueTime = "10:30"
            form.submit()
            runCurrent()

            assertEquals(Instant.parse("2026-12-05T13:30:00Z"), source.opened.single().dueAt)
        }

    @Test
    fun badInputIsRefusedInTheFieldWithoutTheNetwork() =
        runTest {
            val form = form()
            form.ready()
            form.description = "   "
            assertFalse(form.canSubmit)
            form.description = "x".repeat(2001)
            form.submit()
            assertNotNull(form.fieldErrors["description"])
            form.description = LEAK
            form.dueDate = "05/12/2026"
            form.submit()
            assertNotNull(form.fieldErrors["due"])
            form.dueTime = "25:61"
            form.submit()
            assertNotNull(form.fieldErrors["due"])
            runCurrent()
            assertTrue(source.opened.isEmpty())
        }

    @Test
    fun unknownOutcomeDoesNotRepeat() =
        runTest {
            val form = form()
            form.ready()
            source.fail("open", IOException("caiu"))
            form.submit()
            runCurrent()

            val reads = source.filters.size
            assertEquals(1, source.opened.size)
            assertTrue(reads >= 2, "a lista é relida")
            assertEquals(MaintenanceText.UNKNOWN_OUTCOME, form.error)
        }

    @Test
    fun noRequestNoForm() =
        runTest {
            val only = setOf(MT_READ)
            val state = WorkOrdersState(source, backgroundScope, only, AuthorNames(source, only, null)) { it.run(null) }
            assertNull(state.form)
        }
}
