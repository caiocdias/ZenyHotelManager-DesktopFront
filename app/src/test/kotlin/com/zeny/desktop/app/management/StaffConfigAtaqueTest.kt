package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PatternKind
import com.zeny.desktop.core.facade.ScheduleKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** O ataque de fim de etapa à Gestão de pessoal: concorrência, dado pessoal e as bordas dos formulários. */
@OptIn(ExperimentalCoroutinesApi::class)
class StaffConfigAtaqueTest {
    private val staleText = ApiError.PreconditionFailed(null).userMessage
    private val employeePermissions = setOf(STAFF_EMPLOYEES_READ, STAFF_EMPLOYEES_MANAGE, IAM_USERS_READ)
    private val schedulePermissions = setOf(STAFF_SCHEDULE_READ, STAFF_SCHEDULE_MANAGE, STAFF_EMPLOYEES_READ)

    private fun TestScope.departments(source: FakeStaffConfigSource) =
        DepartmentsState(source, backgroundScope, employeePermissions).also { runCurrent() }

    private fun TestScope.shifts(source: FakeStaffConfigSource) =
        ShiftsState(source, backgroundScope, employeePermissions).also { runCurrent() }

    private fun TestScope.employees(source: FakeStaffConfigSource) =
        EmployeesState(source, FakeAccessSource(), backgroundScope, employeePermissions).also { runCurrent() }

    private fun TestScope.patterns(source: FakeStaffConfigSource) =
        SchedulePatternsState(source, backgroundScope, schedulePermissions).also { runCurrent() }

    private fun TestScope.build(source: FakeStaffConfigSource) =
        ScheduleBuildState(source, backgroundScope, schedulePermissions).also { runCurrent() }

    @Test
    fun preconditionFailedKeepsTheNoticeAndLocksSaveInEveryEditableTab() =
        runTest {
            val source = FakeStaffConfigSource()
            val states =
                listOf(
                    departments(source).also { it.edit(source.departments.first()) },
                    shifts(source).also { it.edit(source.shifts.first()) },
                    employees(source).also { it.edit(source.employees.first()) },
                    patterns(source).also { it.edit(source.patterns.first()) },
                )
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            states.forEach { state ->
                state.save()
                runCurrent()
                val tab = state::class.simpleName
                assertTrue(state.staleOffered, tab)
                assertEquals(staleText, state.message, tab)
                assertTrue(state.formOpen, "$tab: o formulário fica aberto para a pessoa ver o aviso")
                assertFalse(state.canSave, tab)
                state.save()
                runCurrent()
                assertEquals(staleText, state.message, "$tab: o aviso não some ao tentar de novo")
            }
            assertEquals(1, source.departmentUpdates.size)
            assertEquals(1, source.shiftUpdates.size)
            assertEquals(1, source.employeeUpdates.size)
            assertEquals(1, source.patternUpdates.size)
        }

    @Test
    fun secondSaveSendsTheEtagReturnedByTheFirstSaveInEveryEditableTab() =
        runTest {
            val source = FakeStaffConfigSource()
            val dep = departments(source)
            val shift = shifts(source)
            val emp = employees(source)
            val pat = patterns(source)
            dep.edit(source.departments.first())
            shift.edit(source.shifts.first())
            emp.edit(source.employees.first())
            pat.edit(source.patterns.first())
            runCurrent()
            repeat(2) {
                dep.save()
                shift.save()
                emp.save()
                pat.save()
                runCurrent()
            }
            val sent =
                mapOf(
                    "setor" to source.departmentUpdates.map { it.second },
                    "turno" to source.shiftUpdates.map { it.second },
                    "colaborador" to source.employeeUpdates.map { it.second },
                    "padrão" to source.patternUpdates.map { it.second },
                )
            sent.forEach { (tab, etags) ->
                assertEquals(2, etags.size, tab)
                assertNotEquals(etags[0], etags[1], "$tab: o segundo PUT leva o ETag da resposta do primeiro")
            }
        }

    @Test
    fun doubleClickOnReactivateSendsOnce() =
        runTest {
            val source = FakeStaffConfigSource().apply { gate = CompletableDeferred() }
            val state = employees(source)
            val inactive = source.employees.first { !it.active }
            state.askToggle(inactive)
            state.confirmToggle()
            state.askToggle(inactive)
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf(inactive.id.toString() to true), source.employeeToggles)
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.employeeToggles.size)
        }

    @Test
    fun registriesWithoutDeactivationNeverAskToToggleEvenWithManage() =
        runTest {
            val source = FakeStaffConfigSource()
            val dep = departments(source)
            val shift = shifts(source)
            dep.askToggle(source.departments.first())
            shift.askToggle(source.shifts.first())
            assertNull(dep.pendingToggle)
            assertNull(shift.pendingToggle)
            assertFalse(dep.supportsDeactivation)
            assertFalse(shift.supportsDeactivation)
            assertTrue(employees(source).supportsDeactivation)
        }

    @Test
    fun emailThatIsNotAnAddressIsRefusedAndBlankEmailGoesAsNull() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = employees(source)
            state.startCreate()
            state.chooseDepartment(DEPARTMENT_RECEPTION)
            state.name = "Novo"
            state.position = "Cargo"
            listOf("sem-arroba", "a@", "@b", "a b@c.d", "a@b@c").forEach {
                state.email = it
                state.save()
                runCurrent()
                assertEquals(StaffConfigText.EMAIL_INVALID, state.fieldErrors["email"], it)
            }
            assertTrue(source.employeeCreates.isEmpty())
            state.email = "   "
            state.phone = "   "
            state.save()
            runCurrent()
            val sent = source.employeeCreates.single()
            assertNull(sent.email)
            assertNull(sent.phone)
            assertNull(sent.userId)
        }

    @Test
    fun overlongEmployeeFieldsAreRefusedWithoutNetwork() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = employees(source)
            state.startCreate()
            state.chooseDepartment(DEPARTMENT_RECEPTION)
            state.name = "n".repeat(121)
            state.position = "p".repeat(81)
            state.phone = "1".repeat(31)
            state.email = "a".repeat(250) + "@b.cd"
            state.save()
            assertEquals(setOf("name", "position", "phone", "email"), state.fieldErrors.keys)
            assertTrue(source.employeeCreates.isEmpty())
            state.name = "n".repeat(120)
            state.position = "p".repeat(80)
            state.phone = "1".repeat(30)
            state.email = "a".repeat(248) + "@b.c"
            state.save()
            runCurrent()
            assertEquals(1, source.employeeCreates.size, state.fieldErrors.toString())
        }

    @Test
    fun employeeFormStateAndErrorsKeepPersonalDataOutOfToString() =
        runTest {
            val source = FakeStaffConfigSource()
            source.failWith = ApiError.Problem(409, "USER_ALREADY_LINKED", null, emptyList())
            val state = employees(source)
            state.startCreate()
            state.chooseDepartment(DEPARTMENT_RECEPTION)
            state.name = "Maria Segredo"
            state.position = "Gerente"
            state.email = "maria@segredo.test"
            state.phone = "+55 11 90000-0000"
            state.save()
            runCurrent()
            val seen = listOf(state.toString(), state.message.orEmpty(), state.fieldErrors.toString())
            seen.forEach { text ->
                listOf("Maria Segredo", "maria@segredo.test", "90000-0000").forEach {
                    assertFalse(text.contains(it), "$it em $text")
                }
            }
            val sent = source.employeeCreates.single()
            assertFalse(sent.toString().contains("Maria"))
        }

    @Test
    fun editingToAnotherKindSendsEmptyWeekdaysAndClearedEndAsNull() =
        runTest {
            val source = FakeStaffConfigSource()
            source.patterns[0] = patternResponse(endsOn = "2026-12-31")
            val state = patterns(source)
            state.edit(source.patterns.first())
            runCurrent()
            assertEquals("31/12/2026", state.endsOn)
            state.chooseKind(PatternKind.TWELVE_THIRTY_SIX)
            state.endsOn = ""
            state.save()
            runCurrent()
            val sent = source.patternUpdates.single().third
            assertEquals(PatternKind.TWELVE_THIRTY_SIX, sent.kind)
            assertEquals(emptySet(), sent.weekdays, "outro tipo que não FIXED manda os dias vazios, não os lidos")
            assertNull(sent.endsOn)
        }

    @Test
    fun fixedPatternWithEveryWeekdayAndSameDayEndIsAccepted() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = patterns(source)
            state.startCreate()
            state.chooseEmployee(EMPLOYEE_ANA)
            state.chooseShift(SHIFT_MORNING)
            state.chooseKind(PatternKind.FIXED)
            DayOfWeek.entries.forEach(state::toggleWeekday)
            state.startsOn = "01/12/2026"
            state.endsOn = "01/12/2026"
            state.save()
            runCurrent()
            val sent = source.patternCreates.single()
            assertEquals(DayOfWeek.entries.toSet(), sent.weekdays)
            assertEquals(sent.startsOn, sent.endsOn)
        }

    @Test
    fun generationStartingOnTheBusinessDateIsAccepted() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = build(source)
            state.generateFrom = "29/11/2026"
            state.generateTo = "29/11/2026"
            state.generate()
            runCurrent()
            assertEquals(1, source.generations.size, state.generateErrors.toString())
        }

    @Test
    fun generationInFlightBlocksRecordingAndTheOtherWayAround() =
        runTest {
            val source = FakeStaffConfigSource().apply { gate = CompletableDeferred() }
            val state = build(source)
            state.generateFrom = "01/12/2026"
            state.generateTo = "02/12/2026"
            state.generate()
            state.chooseEntryEmployee(EMPLOYEE_ANA)
            state.chooseEntryKind(ScheduleKind.DAY_OFF)
            state.entryFrom = "03/12/2026"
            state.record()
            runCurrent()
            assertEquals(1, source.generations.size)
            assertTrue(source.recordings.isEmpty(), "uma escrita por vez")
            source.gate?.complete(Unit)
            runCurrent()
            source.gate = CompletableDeferred()
            state.record()
            state.generate()
            runCurrent()
            assertEquals(1, source.recordings.size)
            assertEquals(1, source.generations.size, "gerar com um lançamento em voo não manda nada")
            source.gate?.complete(Unit)
            runCurrent()
        }

    @Test
    fun failedGenerationCanBeTriedAgainAndSendsOneRequestEachTime() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = build(source)
            source.failWith = ApiError.Problem(500, null, null, emptyList())
            state.generate()
            runCurrent()
            assertFalse(state.generating)
            source.failWith = null
            state.generate()
            runCurrent()
            assertEquals(2, source.generations.size)
            assertEquals(null, state.generateMessage)
        }

    @Test
    fun switchingTheEntryKindAwayFromShiftDropsTheChosenShift() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = build(source)
            state.chooseEntryEmployee(EMPLOYEE_ANA)
            state.chooseEntryKind(ScheduleKind.SHIFT)
            state.chooseEntryShift(SHIFT_MORNING)
            state.entryFrom = "02/12/2026"
            state.chooseEntryKind(ScheduleKind.ABSENCE)
            state.record()
            runCurrent()
            assertNull(source.recordings.single().shiftId)
            assertNull(source.recordings.single().note)
            assertNull(source.recordings.single().to)
        }
}
