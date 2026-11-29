package com.zeny.desktop.app.maintenance

import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.FieldChange
import com.zeny.desktop.core.facade.WorkOrderCategory
import com.zeny.desktop.core.facade.WorkOrderLocation
import com.zeny.desktop.core.facade.WorkOrderPriority
import com.zeny.desktop.core.facade.WorkOrderVersion
import com.zeny.desktop.sdk.model.WorkOrderResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val CATALOG_LOCKED = "O local desta ordem de serviço não pode mais ser trocado."

/** A edição: o formulário nasce com o lido, o que não muda vai como lido (ADR 0016) e os custos pelo parser da E11. */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkOrderEditFormStateTest {
    private val source = FakeMaintenanceSource()

    private fun TestScope.detail(
        order: WorkOrderResponse = workOrder(assignee = MT_EMPLOYEE),
        permissions: Set<String> = MT_MANAGER,
    ): WorkOrderDetailState {
        source.orders[WO_A] = WorkOrderVersion(order, "v1")
        val labels = WorkOrderLabels().also { it.zone = source.zone }
        return WorkOrderDetailState(
            source,
            backgroundScope,
            permissions,
            WO_A,
            labels,
            AuthorNames(source, permissions, null),
            { it.run(null) },
        ) {}.also { runCurrent() }
    }

    private fun full(): WorkOrderResponse =
        workOrder(assignee = MT_EMPLOYEE, labor = "12.50").copy(
            thirdPartyName = Option.Some("Frio Ltda"),
            dueAt = Option.Some("2026-11-25T15:30:00Z"),
        )

    private fun TestScope.save(form: WorkOrderEditFormState) {
        form.submit()
        runCurrent()
    }

    @Test
    fun formStartsWithTheReadValuesAndSavingUntouchedSendsThemBack() =
        runTest {
            val state = detail(full())
            val form = checkNotNull(state.edit)
            form.open()

            assertEquals(WorkOrderCategory.PLUMBING, form.category)
            assertEquals(WorkOrderPriority.HIGH, form.priority)
            assertEquals(LEAK, form.description)
            assertEquals("Frio Ltda", form.thirdPartyName)
            assertEquals("12,50", form.laborCost)
            assertEquals("25/11/2026", form.dueDate)
            assertEquals("12:30", form.dueTime)
            save(form)

            val edit = source.edits.single()
            assertEquals(FieldChange.Unchanged, edit.location)
            assertEquals(FieldChange.Unchanged, edit.assigneeEmployeeId)
            assertEquals(FieldChange.Unchanged, edit.thirdPartyName)
            assertEquals(FieldChange.Unchanged, edit.dueAt)
            assertEquals("12.50", edit.laborCost.toApi())
            assertEquals("0.00", edit.partsCost.toApi())
            assertFalse(form.visible)
            assertEquals("v2", state.version?.etag)
        }

    @Test
    fun changingOnlyThePriorityKeepsTheRest() =
        runTest {
            val state = detail(workOrder())
            val form = checkNotNull(state.edit)
            form.open()
            form.priority = WorkOrderPriority.URGENT
            save(form)

            val edit = source.edits.single()
            assertEquals(WorkOrderPriority.URGENT, edit.priority)
            assertEquals(FieldChange.Unchanged, edit.location)
            assertEquals(FieldChange.Unchanged, edit.assigneeEmployeeId)
            assertEquals(FieldChange.Unchanged, edit.thirdPartyName)
            assertEquals(FieldChange.Unchanged, edit.dueAt)
        }

    @Test
    fun removingTheAssigneeTheThirdPartyAndTheDueSendsNull() =
        runTest {
            val state = detail(full())
            val form = checkNotNull(state.edit)
            form.open()
            form.chooseAssignee(null)
            form.thirdPartyName = "  "
            form.dueDate = ""
            form.dueTime = ""
            save(form)

            val edit = source.edits.single()
            assertNull(assertIs<FieldChange.Set<String>>(edit.assigneeEmployeeId).value)
            assertNull(assertIs<FieldChange.Set<String>>(edit.thirdPartyName).value)
            assertNull(assertIs<FieldChange.Set<Instant>>(edit.dueAt).value)
        }

    @Test
    fun changedAssigneeThirdPartyDueAndLocationAreSent() =
        runTest {
            val state = detail(full())
            val form = checkNotNull(state.edit)
            form.open()
            form.chooseAssignee("0190f000-0000-7000-8000-0000000e0002")
            form.thirdPartyName = "Outra Ltda"
            form.dueDate = "26/11/2026"
            form.dueTime = "09:00"
            form.chooseArea(MT_LOBBY)
            save(form)

            val edit = source.edits.single()
            assertEquals(
                "0190f000-0000-7000-8000-0000000e0002",
                assertIs<FieldChange.Set<String>>(edit.assigneeEmployeeId).value,
            )
            assertEquals("Outra Ltda", assertIs<FieldChange.Set<String>>(edit.thirdPartyName).value)
            assertEquals(
                Instant.parse("2026-11-26T12:00:00Z"),
                assertIs<FieldChange.Set<Instant>>(edit.dueAt).value,
            )
            assertEquals(
                WorkOrderLocation.Area(MT_LOBBY),
                assertIs<FieldChange.Set<WorkOrderLocation>>(edit.location).value,
            )
        }

    @Test
    fun costsAreRefusedInTheFieldAndTheGoodOnesGoAsDecimalText() =
        runTest {
            val state = detail()
            val form = checkNotNull(state.edit)
            form.open()
            listOf("-1", "100000", "100.000,00", "12,345", "abc", "").forEach { bad ->
                form.laborCost = bad
                save(form)
                assertTrue(source.edits.isEmpty(), "foi à rede com '$bad'")
                assertTrue(form.visible)
                assertTrue(form.costError(CostField.LABOR) != null, "sem recusa para '$bad'")
            }
            form.laborCost = "0"
            form.partsCost = "12,5"
            form.thirdPartyCost = "1.234,56"
            save(form)
            assertEquals(
                listOf("0.00", "12.50", "1234.56"),
                source.edits.single().let {
                    listOf(it.laborCost.toApi(), it.partsCost.toApi(), it.thirdPartyCost.toApi())
                },
            )
        }

    @Test
    fun textsAreCheckedBeforeTheNetwork() =
        runTest {
            val form = checkNotNull(detail().edit)
            form.open()
            form.description = "   "
            save(form)
            assertEquals(MaintenanceText.DESCRIPTION_REQUIRED, form.fieldErrors[DESCRIPTION_FIELD])
            form.description = "x".repeat(2001)
            save(form)
            assertEquals(MaintenanceText.DESCRIPTION_TOO_LONG, form.fieldErrors[DESCRIPTION_FIELD])
            form.description = LEAK
            form.dueDate = "26/11/2026"
            form.dueTime = ""
            save(form)
            assertEquals(MaintenanceText.DUE_INCOMPLETE, form.fieldErrors[DUE_FIELD])
            assertTrue(source.edits.isEmpty())
        }

    @Test
    fun lockedLocationShowsTheCatalogMessageAndKeepsTheForm() =
        runTest {
            val state = detail()
            val form = checkNotNull(state.edit)
            form.open()
            form.chooseArea(MT_LOBBY)
            source.fail("update", ApiError.Problem(409, "WORK_ORDER_LOCATION_LOCKED", null, emptyList()))
            save(form)

            assertEquals(CATALOG_LOCKED, state.notice)
            assertTrue(form.visible)
            assertEquals(MT_LOBBY, form.areaId)
        }

    @Test
    fun staleVersionRereadsAndKeepsWhatWasTyped() =
        runTest {
            val state = detail()
            val form = checkNotNull(state.edit)
            form.open()
            form.description = "Texto novo"
            form.laborCost = "7,00"
            source.fail("update", ApiError.PreconditionFailed(null))
            save(form)

            assertEquals(MaintenanceText.STALE, state.notice)
            assertEquals("Texto novo", form.description)
            assertEquals("7,00", form.laborCost)
            assertTrue(form.visible)
        }

    @Test
    fun editIsOnlyOfferedToManagersOnLiveOrders() =
        runTest {
            assertNull(detail(permissions = MT_RECEPTION).edit)
            assertTrue(checkNotNull(detail().edit).offered)
            assertFalse(checkNotNull(detail(workOrder(status = "DONE")).edit).offered)
            assertFalse(checkNotNull(detail(workOrder(status = "ON_FIRE")).edit).offered)
            assertFalse(checkNotNull(detail(workOrder(category = "NEW_KIND")).edit).offered)
        }

    @Test
    fun withoutTheHotelZoneTheDueIsShownInUtcAndCannotBeEdited() =
        runTest {
            source.orders[WO_A] = WorkOrderVersion(full(), "v1")
            val state =
                WorkOrderDetailState(
                    source,
                    backgroundScope,
                    MT_MANAGER,
                    WO_A,
                    WorkOrderLabels(),
                    AuthorNames(source, MT_MANAGER, null),
                    { it.run(null) },
                ) {}.also { runCurrent() }
            val form = checkNotNull(state.edit)
            form.open()

            assertFalse(form.dueEditable)
            assertEquals("25/11/2026", form.dueDate)
            assertEquals("15:30", form.dueTime)
            assertTrue(checkNotNull(state.view).lines.contains("Prazo: 25/11/2026 15:30 UTC"))
            form.dueDate = ""
            form.dueTime = ""
            save(form)
            assertEquals(FieldChange.Unchanged, source.edits.single().dueAt)
        }

    @Test
    fun theZoneArrivingAfterTheFormOpenedDoesNotShiftTheDue() =
        runTest {
            source.orders[WO_A] = WorkOrderVersion(full(), "v1")
            val labels = WorkOrderLabels()
            val state =
                WorkOrderDetailState(
                    source,
                    backgroundScope,
                    MT_MANAGER,
                    WO_A,
                    labels,
                    AuthorNames(source, MT_MANAGER, null),
                    { it.run(null) },
                ) {}.also { runCurrent() }
            val form = checkNotNull(state.edit)
            form.open()
            labels.zone = source.zone
            runCurrent()

            assertFalse(form.dueEditable)
            assertEquals("15:30", form.dueTime)
            save(form)
            assertEquals(FieldChange.Unchanged, source.edits.single().dueAt)
        }
}
