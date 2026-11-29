package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PatternKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SchedulePatternsStateTest {
    private val manage = setOf(STAFF_SCHEDULE_READ, STAFF_SCHEDULE_MANAGE, STAFF_EMPLOYEES_READ)

    private fun TestScope.state(
        source: FakeStaffConfigSource,
        permissions: Set<String> = manage,
    ) = SchedulePatternsState(source, backgroundScope, permissions).also { runCurrent() }

    private fun SchedulePatternsState.fillNew(
        kind: PatternKind = PatternKind.TWELVE_THIRTY_SIX,
        startsOn: String = "01/12/2026",
        endsOn: String = "",
    ) {
        startCreate()
        chooseEmployee(EMPLOYEE_ANA)
        chooseKind(kind)
        chooseShift(SHIFT_MORNING)
        this.startsOn = startsOn
        this.endsOn = endsOn
    }

    @Test
    fun fixedWithoutWeekdayIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.fillNew(PatternKind.FIXED)
            state.save()
            assertEquals(StaffConfigText.WEEKDAYS_REQUIRED, state.fieldErrors["weekdays"])
            assertTrue(source.patternCreates.isEmpty())
            state.toggleWeekday(DayOfWeek.TUESDAY)
            state.save()
            runCurrent()
            val sent = source.patternCreates.single()
            assertEquals(setOf(DayOfWeek.TUESDAY), sent.weekdays)
            assertEquals(PatternKind.FIXED, sent.kind)
            assertEquals(LocalDate.of(2026, 12, 1), sent.startsOn)
        }

    @Test
    fun endBeforeStartIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.fillNew(startsOn = "10/12/2026", endsOn = "09/12/2026")
            state.save()
            assertEquals(StaffConfigText.ENDS_BEFORE_START, state.fieldErrors["endsOn"])
            state.startsOn = "xx"
            state.save()
            assertEquals(StaffConfigText.DATE_INVALID, state.fieldErrors["startsOn"])
            assertTrue(source.patternCreates.isEmpty())
        }

    @Test
    fun kindOtherThanFixedSendsNoWeekdays() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.fillNew(PatternKind.FIXED, endsOn = "31/12/2026")
            state.toggleWeekday(DayOfWeek.MONDAY)
            state.chooseKind(PatternKind.SIX_ON_ONE_OFF)
            state.save()
            runCurrent()
            val sent = source.patternCreates.single()
            assertEquals(emptySet(), sent.weekdays)
            assertEquals(LocalDate.of(2026, 12, 31), sent.endsOn)
        }

    @Test
    fun employeeIsReadOnlyWhenEditing() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.startCreate()
            assertTrue(state.employeeEditable)
            state.edit(source.patterns.first())
            runCurrent()
            assertFalse(state.employeeEditable)
            assertEquals(EMPLOYEE_ANA, state.employeeId)
            state.chooseEmployee(EMPLOYEE_BRUNO)
            assertEquals(EMPLOYEE_ANA, state.employeeId)
            assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), state.weekdays)
            assertEquals("01/12/2026", state.startsOn)
            state.endsOn = "31/12/2026"
            state.save()
            runCurrent()
            val (id, etag, sent) = source.patternUpdates.single()
            assertEquals(PATTERN_FIXED to "\"p1\"", id to etag)
            assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), sent.weekdays, "o PUT leva os dias lidos")
            assertEquals(StaffConfigText.PATTERN_SAVED, state.message)
        }

    @Test
    fun onlyActiveEmployeesAndTheirDepartmentShiftsAreOffered() =
        runTest {
            val state = state(FakeStaffConfigSource())
            state.startCreate()
            assertEquals(listOf(EMPLOYEE_ANA), state.activeEmployees.map { it.id.toString() })
            assertTrue(state.shiftsOffered.isEmpty(), "sem colaborador, sem turno")
            state.chooseEmployee(EMPLOYEE_ANA)
            assertEquals(listOf(SHIFT_MORNING), state.shiftsOffered.map { it.id.toString() })
            state.chooseShift(SHIFT_MORNING)
            state.chooseEmployee(EMPLOYEE_BRUNO)
            assertEquals(EMPLOYEE_ANA, state.employeeId, "colaborador inativo não é oferecido")
        }

    @Test
    fun unknownKindShowsOther() {
        assertEquals("12x36", StaffConfigText.patternKind("TWELVE_THIRTY_SIX"))
        assertEquals("6x1", StaffConfigText.patternKind("SIX_ON_ONE_OFF"))
        assertEquals("Fixo", StaffConfigText.patternKind("FIXED"))
        assertEquals("Outro (ROTATING)", StaffConfigText.patternKind("ROTATING"))
    }

    @Test
    fun deactivateRefreshesTheRow() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            assertEquals(listOf(PATTERN_FIXED), state.visible.map { it.id.toString() })
            state.askToggle(source.patterns.first())
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf(PATTERN_FIXED), source.patternDeactivations)
            assertTrue(state.visible.isEmpty())
            assertEquals(StaffConfigText.PATTERN_DEACTIVATED, state.message)
            state.showInactive = true
            assertFalse(state.items.first { it.id.toString() == PATTERN_FIXED }.active)
        }

    @Test
    fun inactivePatternCannotBeReactivated() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            val old = source.patterns.last()
            assertFalse(state.canToggle(old))
            state.askToggle(old)
            assertEquals(null, state.pendingToggle)
            assertTrue(state.canToggle(source.patterns.first()))
        }

    @Test
    fun serverRefusalsShowInPortuguese() =
        runTest {
            listOf(
                "SCHEDULE_PATTERN_OVERLAP" to "O padrão de escala se sobrepõe a outro.",
                "SCHEDULE_PATTERN_INVALID" to "O padrão de escala está inválido.",
                "EMPLOYEE_INACTIVE" to "O colaborador está inativo.",
                "SCHEDULE_PATTERN_INACTIVE" to "O padrão de escala está inativo.",
                "UNKNOWN_SHIFT" to "O turno informado não existe.",
            ).forEach { (code, text) ->
                val source = FakeStaffConfigSource().apply { failWith = ApiError.Problem(409, code, null, emptyList()) }
                val state = state(source)
                state.fillNew()
                state.save()
                runCurrent()
                assertEquals(text, state.message, code)
                assertTrue(state.formOpen)
            }
        }

    @Test
    fun savedPatternRemindsToGenerate() =
        runTest {
            val state = state(FakeStaffConfigSource())
            state.fillNew()
            state.save()
            runCurrent()
            assertEquals(StaffConfigText.PATTERN_CREATED, state.message)
            assertTrue(StaffConfigText.PATTERN_CREATED.contains("Montar escala"))
            assertTrue(StaffConfigText.PATTERN_SAVED.contains("A escala só muda ao gerar"))
        }

    @Test
    fun listCanBeFilteredByEmployee() =
        runTest {
            val source = FakeStaffConfigSource()
            source.patterns += patternResponse(PATTERN_NEW, EMPLOYEE_BRUNO)
            val state = state(source)
            state.showInactive = true
            assertEquals(3, state.visible.size)
            state.chooseEmployeeFilter(EMPLOYEE_BRUNO)
            runCurrent()
            assertEquals(listOf(PATTERN_NEW), state.visible.map { it.id.toString() })
            assertEquals("Bruno Lima", state.employeeNameOf(state.visible.first()))
        }

    @Test
    fun changingTheFilterWhileTheFormIsOpenKeepsTheForm() =
        runTest {
            val state = state(FakeStaffConfigSource())
            state.fillNew(endsOn = "31/12/2026")
            state.chooseEmployeeFilter(EMPLOYEE_BRUNO)
            runCurrent()
            assertTrue(state.formOpen)
            assertEquals("31/12/2026", state.endsOn)
            assertEquals(null, state.employeeFilter)
        }

    @Test
    fun withoutEmployeesReadTheChoicesAreNotReadAndTheNoticeSaysWhy() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source, setOf(STAFF_SCHEDULE_READ, STAFF_SCHEDULE_MANAGE))
            assertFalse(state.choicesAllowed)
            assertEquals(0, source.employeeListReads)
            assertEquals(0, source.shiftListReads)
            assertEquals(1, source.patternListReads)
        }

    @Test
    fun refreshChoicesPicksUpANewEmployee() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            source.employees += employeeResponse(EMPLOYEE_NEW, name = "Zélia")
            state.refreshChoices()
            runCurrent()
            assertTrue(state.activeEmployees.any { it.id.toString() == EMPLOYEE_NEW })
        }

    @Test
    fun preconditionFailedRereadsTheForm() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.edit(source.patterns.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.endsOn = "31/12/2026"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.patternUpdates.size, "nada é regravado sozinho")
            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            state.edit(source.patterns.first())
            runCurrent()
            assertEquals("", state.endsOn)
            assertEquals(2, source.patternOneReads.size)
        }

    @Test
    fun doubleClickSavesOnce() =
        runTest {
            val source = FakeStaffConfigSource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.fillNew()
            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.patternCreates.size, "um clique, uma requisição")
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.patternCreates.size)
        }

    @Test
    fun doubleClickOnDeactivateSendsOnce() =
        runTest {
            val source = FakeStaffConfigSource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.askToggle(source.patterns.first())
            state.confirmToggle()
            state.askToggle(source.patterns.first())
            state.confirmToggle()
            runCurrent()
            assertEquals(1, source.patternDeactivations.size)
            source.gate?.complete(Unit)
            runCurrent()
        }

    @Test
    fun withoutManagePermissionTheListIsReadOnly() =
        runTest {
            val state = state(FakeStaffConfigSource(), setOf(STAFF_SCHEDULE_READ))
            assertFalse(state.canManage)
            state.startCreate()
            assertFalse(state.formOpen)
        }
}
