package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.sdk.model.ChecklistRoutineResponse.Frequency
import com.zeny.desktop.sdk.model.ChecklistSubjectDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val EMPLOYEES_READ_PERMISSION = "staff.employees.read"

@OptIn(ExperimentalCoroutinesApi::class)
class ChecklistRoutinesStateTest {
    private val manage =
        setOf(
            CHECKLIST_ROUTINES_READ,
            CHECKLIST_ROUTINES_MANAGE,
            CHECKLIST_TEMPLATES_READ,
            EMPLOYEES_READ_PERMISSION,
            ROOMS_REGISTRY_READ,
        )

    private fun TestScope.state(
        source: FakeChecklistConfigSource,
        permissions: Set<String> = manage,
    ) = ChecklistRoutinesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.open(
        state: ChecklistRoutinesState,
        id: String,
    ) {
        state.showInactive = true
        state.edit(state.items.first { it.id.toString() == id })
        runCurrent()
    }

    private fun ChecklistRoutinesState.fillNew(
        name: String = "Vistoria semanal",
        frequency: Frequency = Frequency.WEEKLY,
        dueAt: String = "06:00",
    ) {
        startCreate()
        this.name = name
        chooseTemplate(TEMPLATE_B)
        chooseDepartment(DEPARTMENT_1)
        this.frequency = frequency
        this.dueAtText = dueAt
    }

    private fun problem(
        status: Int,
        code: String,
    ) = ApiError.Problem(status, code, null, emptyList())

    @Test
    fun createdRoutineAppearsInNameOrder() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            state.fillNew(name = "Abertura")
            state.toggleWeekday(DayOfWeek.WEDNESDAY)
            state.toggleWeekday(DayOfWeek.MONDAY)
            state.chooseArea(AREA_1)
            state.save()
            runCurrent()
            val sent = source.routineCreates.single()
            assertEquals(listOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), sent.weekdays)
            assertEquals(ChecklistSubjectDto(Uuid.parse(AREA_1), "rooms.area"), sent.location)
            assertEquals("06:00", sent.dueAt)
            assertEquals(ChecklistConfigText.ROUTINE_CREATED, state.message)
            assertFalse(state.formOpen)
            assertEquals(listOf("Abertura", "Faxina da manhã"), state.visible.map { it.name })
            assertEquals("Semanal: seg, qua", state.frequencyOf(state.visible.first()))
            assertEquals("Diária", state.frequencyOf(state.visible.last()))
            assertEquals("Área Piscina", state.locationOf(state.visible.first()))
        }

    @Test
    fun weeklyWithoutDayIsRefused() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            state.fillNew()
            state.save()
            runCurrent()
            assertTrue(state.fieldErrors.containsKey("weekdays"))
            assertTrue(source.routineCreates.isEmpty())
        }

    @Test
    fun dailySendsEmptyWeekdays() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            state.fillNew()
            state.toggleWeekday(DayOfWeek.FRIDAY)
            state.frequency = Frequency.DAILY
            state.save()
            runCurrent()
            assertEquals(emptyList(), source.routineCreates.single().weekdays)
            assertNull(source.routineCreates.single().location)
        }

    @Test
    fun dueAtMustBeHourAndMinute() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            state.fillNew(frequency = Frequency.DAILY)
            listOf("6:00", "06:00:00", "24:00", "12:60", "").forEach {
                state.dueAtText = it
                state.save()
                runCurrent()
                assertTrue(state.fieldErrors.containsKey("dueAt"), "recusa '$it'")
            }
            assertTrue(source.routineCreates.isEmpty())
            state.dueAtText = "23:59"
            state.save()
            runCurrent()
            assertEquals("23:59", source.routineCreates.single().dueAt)
        }

    @Test
    fun nameTemplateAndDepartmentAreRequired() =
        runTest {
            val state = state(FakeChecklistConfigSource())
            state.startCreate()
            state.name = " "
            state.save()
            runCurrent()
            assertEquals(setOf("name", "templateId", "departmentId", "dueAt"), state.fieldErrors.keys)
            state.name = "x".repeat(121)
            state.save()
            runCurrent()
            assertEquals(ChecklistConfigText.ROUTINE_NAME_TOO_LONG, state.fieldErrors["name"])
        }

    @Test
    fun onlyActivePublishedTemplatesAreOffered() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            state.startCreate()
            assertEquals(listOf(TEMPLATE_B), state.offeredTemplates.map { it.id.toString() })
        }

    @Test
    fun readTemplateStaysVisibleWhenInactive() =
        runTest {
            val source = FakeChecklistConfigSource()
            source.routines += checklistRoutineResponse(ROUTINE_B, "Antiga", templateId = TEMPLATE_A)
            val state = state(source)
            open(state, ROUTINE_B)
            assertTrue(TEMPLATE_A in state.offeredTemplates.map { it.id.toString() })
            assertTrue(TEMPLATE_B in state.offeredTemplates.map { it.id.toString() })
            assertEquals(TEMPLATE_A, state.templateId)
        }

    @Test
    fun editKeepsTheReadLocation() =
        runTest {
            val source = FakeChecklistConfigSource()
            val unknown = ChecklistSubjectDto(Uuid.parse(AREA_1), "rooms.outro")
            source.routines += checklistRoutineResponse(ROUTINE_B, "Com local", location = unknown)
            val state = state(source)
            open(state, ROUTINE_B)
            assertEquals(ChecklistConfigText.OTHER_LOCATION, state.locationLabel)
            state.name = "Com local 2"
            state.save()
            runCurrent()
            val (id, etag, sent) = source.routineUpdates.single()
            assertEquals(ROUTINE_B, id)
            assertEquals("\"r1\"", etag)
            assertEquals(unknown, sent.location)
            assertEquals(ChecklistConfigText.ROUTINE_SAVED, state.message)
        }

    @Test
    fun editLocationCanBeClearedOrChanged() =
        runTest {
            val source = FakeChecklistConfigSource()
            source.routines +=
                checklistRoutineResponse(
                    ROUTINE_B,
                    "Com UH",
                    location = ChecklistSubjectDto(Uuid.parse(ROOM_1), "rooms.room"),
                )
            val state = state(source)
            open(state, ROUTINE_B)
            assertEquals("UH 101", state.locationLabel)
            state.clearLocation()
            state.save()
            runCurrent()
            assertNull(
                source.routineUpdates
                    .single()
                    .third.location,
            )
        }

    @Test
    fun serverRefusalsShowInPortuguese() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            listOf(
                400 to "CHECKLIST_ROUTINE_INVALID",
                422 to "UNKNOWN_CHECKLIST_TEMPLATE",
                422 to "UNKNOWN_DEPARTMENT",
                422 to "CHECKLIST_TEMPLATE_INACTIVE",
            ).forEach { (status, code) ->
                state.fillNew(frequency = Frequency.DAILY)
                source.failWith = problem(status, code)
                state.save()
                runCurrent()
                val shown = (state.fieldErrors.values + listOfNotNull(state.message)).joinToString(" ")
                assertTrue(checkNotNull(ErrorCatalog.message(code)) in shown, "$code em pt-BR: $shown")
                assertFalse(code in shown)
                assertTrue(state.formOpen)
            }
        }

    @Test
    fun withoutSupportReadsSaysWhy() =
        runTest {
            val source = FakeChecklistConfigSource()
            source.routines +=
                checklistRoutineResponse(
                    ROUTINE_B,
                    "Sem apoio",
                    location = ChecklistSubjectDto(Uuid.parse(ROOM_1), "rooms.room"),
                )
            val state = state(source, setOf(CHECKLIST_ROUTINES_READ, CHECKLIST_ROUTINES_MANAGE))
            val row = state.items.first { it.name == "Sem apoio" }
            assertEquals(ChecklistConfigText.shortId(TEMPLATE_B), state.templateNameOf(row))
            assertEquals(ChecklistConfigText.shortId(DEPARTMENT_1), state.departmentNameOf(row))
            assertEquals("UH ${ChecklistConfigText.shortId(ROOM_1)}", state.locationOf(row))
            assertEquals(ChecklistConfigText.TEMPLATES_NO_READ, state.templatesNote)
            assertEquals(ChecklistConfigText.DEPARTMENTS_NO_READ, state.departmentsNote)
            assertEquals(ChecklistConfigText.LOCATIONS_NO_READ, state.locationsNote)
            assertTrue(state.offeredDepartments.isEmpty())
            assertEquals(0, source.roomTypeReads + source.listReads)
            open(state, ROUTINE_B)
            state.name = "Sem apoio 2"
            state.save()
            runCurrent()
            val sent = source.routineUpdates.single().third
            assertEquals(TEMPLATE_B, sent.templateId)
            assertEquals(DEPARTMENT_1, sent.departmentId)
            assertEquals(ROOM_1, sent.location?.id.toString())
        }

    @Test
    fun withSupportReadsNamesAreShown() =
        runTest {
            val state = state(FakeChecklistConfigSource())
            val row = state.items.single()
            assertEquals("Vistoria", state.templateNameOf(row))
            assertEquals("Governança", state.departmentNameOf(row))
            assertEquals("", state.templatesNote + state.departmentsNote + state.locationsNote)
        }

    @Test
    fun preconditionFailedRereadsTheForm() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            open(state, ROUTINE_A)
            source.failWith = ApiError.PreconditionFailed(null)
            state.name = "Outro"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.routineUpdates.size, "nada é regravado sozinho")
            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            open(state, ROUTINE_A)
            assertEquals("Faxina da manhã", state.name)
            assertEquals(2, source.routineOneReads)
        }

    @Test
    fun doubleClickSavesOnce() =
        runTest {
            val source = FakeChecklistConfigSource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.fillNew(frequency = Frequency.DAILY)
            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.routineCreates.size, "um clique, uma requisição")
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.routineCreates.size)
        }

    @Test
    fun deactivateAndReactivateRefreshTheRow() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            state.askToggle(state.items.single())
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate-routine:$ROUTINE_A"), source.toggles)
            assertFalse(state.items.single().active)
            assertEquals(ChecklistConfigText.ROUTINE_DEACTIVATED, state.message)
            state.askToggle(state.items.single())
            state.confirmToggle()
            runCurrent()
            assertTrue(state.items.single().active)
            assertEquals(ChecklistConfigText.ROUTINE_REACTIVATED, state.message)
        }

    @Test
    fun withoutManageIsReadOnly() =
        runTest {
            val state = state(FakeChecklistConfigSource(), setOf(CHECKLIST_ROUTINES_READ))
            assertFalse(state.canManage)
            state.startCreate()
            assertFalse(state.formOpen)
        }
}
