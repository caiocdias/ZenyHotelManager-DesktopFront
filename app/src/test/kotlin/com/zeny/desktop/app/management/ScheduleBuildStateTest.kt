package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ScheduleBuildStateTest {
    private val manage = setOf(STAFF_SCHEDULE_READ, STAFF_SCHEDULE_MANAGE, STAFF_EMPLOYEES_READ)

    private fun TestScope.state(
        source: FakeStaffConfigSource,
        permissions: Set<String> = manage,
    ) = ScheduleBuildState(source, backgroundScope, permissions).also { runCurrent() }

    private fun ScheduleBuildState.fillRecord(
        kind: ScheduleKind,
        shift: String? = null,
        from: String = "02/12/2026",
        to: String = "",
        note: String = "",
    ) {
        chooseEntryEmployee(EMPLOYEE_ANA)
        chooseEntryKind(kind)
        if (shift != null) chooseEntryShift(shift)
        entryFrom = from
        entryTo = to
        entryNote = note
    }

    @Test
    fun startsOnTheBusinessDateWithAWeek() =
        runTest {
            val state = state(FakeStaffConfigSource())
            assertEquals("29/11/2026", state.generateFrom)
            assertEquals("05/12/2026", state.generateTo)
            assertEquals("29/11/2026", state.entryFrom)
        }

    @Test
    fun generationShowsServerCountsInPortuguese() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.generateFrom = "01/12/2026"
            state.generateTo = "07/12/2026"
            state.generate()
            runCurrent()
            val sent = source.generations.single()
            assertEquals(LocalDate.of(2026, 12, 1), sent.from)
            assertEquals(LocalDate.of(2026, 12, 7), sent.to)
            assertNull(sent.departmentId)
            assertNull(sent.employeeId)
            val result = checkNotNull(state.generationResult)
            listOf("5 criadas", "2 refeitas", "3 retiradas", "1 mantida à mão", "01/12/2026", "07/12/2026").forEach {
                assertTrue(result.contains(it), "$it em: $result")
            }
        }

    @Test
    fun generationSendsTheChosenDepartmentOrEmployee() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.chooseGenerateDepartment(DEPARTMENT_RECEPTION)
            state.generate()
            runCurrent()
            assertEquals(DEPARTMENT_RECEPTION, source.generations.last().departmentId)
            state.chooseGenerateEmployee(EMPLOYEE_ANA)
            state.generate()
            runCurrent()
            assertEquals(EMPLOYEE_ANA, source.generations.last().employeeId)
            // quem escolhe um colaborador deixa o setor de lado
            assertNull(source.generations.last().departmentId)
        }

    @Test
    fun periodOver92DaysIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.generateFrom = "01/12/2026"
            state.generateTo = "03/03/2027"
            state.generate()
            assertEquals(StaffConfigText.PERIOD_TOO_LONG, state.generateErrors["to"])
            assertTrue(source.generations.isEmpty())
            // 92 dias contados nas duas pontas é o máximo aceito
            state.generateTo = "02/03/2027"
            state.generate()
            runCurrent()
            assertEquals(1, source.generations.size)
        }

    @Test
    fun periodEndingBeforeItsStartIsRefusedInTheField() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.generateFrom = "05/12/2026"
            state.generateTo = "04/12/2026"
            state.generate()
            assertEquals(StaffConfigText.ENDS_BEFORE_START, state.generateErrors["to"])
            state.generateFrom = "xx"
            state.generate()
            assertEquals(StaffConfigText.DATE_INVALID, state.generateErrors["from"])
            assertTrue(source.generations.isEmpty())
        }

    @Test
    fun periodStartingBeforeTheBusinessDateIsRefusedInTheField() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.generateFrom = "28/11/2026"
            state.generateTo = "30/11/2026"
            state.generate()
            assertEquals(StaffConfigText.generatePast("29/11/2026"), state.generateErrors["from"])
            assertTrue(source.generations.isEmpty())
        }

    @Test
    fun serverPastRefusalLandsOnTheStartField() =
        runTest {
            val source = FakeStaffConfigSource()
            source.day = null
            val state = state(source)
            state.generateFrom = "01/01/2026"
            state.generateTo = "02/01/2026"
            source.failWith = ApiError.Problem(422, "SCHEDULE_PERIOD_IN_PAST", null, emptyList())
            state.generate()
            runCurrent()
            assertEquals("O período da escala está no passado.", state.generateErrors["from"])
            assertNull(state.generationResult)
        }

    @Test
    fun withoutTheBusinessDateTheLocalCheckYieldsToTheServer() =
        runTest {
            val source = FakeStaffConfigSource()
            source.day = null
            val state = state(source)
            assertEquals("", state.generateFrom)
            state.generateFrom = "01/01/2026"
            state.generateTo = "02/01/2026"
            state.generate()
            runCurrent()
            assertEquals(1, source.generations.size)
        }

    @Test
    fun doubleClickGeneratesOnce() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            source.gate = CompletableDeferred()
            state.generate()
            state.generate()
            runCurrent()
            assertEquals(1, source.generations.size)
            assertTrue(state.generating)
            source.gate?.complete(Unit)
            runCurrent()
            assertFalse(state.generating)
            assertEquals(1, source.generations.size)
        }

    @Test
    fun generationFailureShowsThePortugueseMessage() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            source.failWith = ApiError.Problem(403, "FORBIDDEN", null, emptyList())
            state.generate()
            runCurrent()
            assertEquals(ApiError.Problem(403, "FORBIDDEN", null, emptyList()).userMessage, state.generateMessage)
            assertNull(state.generationResult)
        }

    @Test
    fun shiftAndSwapRequireAShift() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            listOf(ScheduleKind.SHIFT, ScheduleKind.SWAP).forEach {
                state.fillRecord(it)
                state.record()
                assertEquals(StaffConfigText.SHIFT_REQUIRED, state.entryErrors["shiftId"], it.name)
            }
            assertTrue(source.recordings.isEmpty())
            state.chooseEntryShift(SHIFT_MORNING)
            state.record()
            runCurrent()
            val sent = source.recordings.single()
            assertEquals(SHIFT_MORNING, sent.shiftId)
            assertEquals(ScheduleKind.SWAP, sent.kind)
        }

    @Test
    fun dayOffAbsenceAndVacationSendNoShift() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            listOf(ScheduleKind.DAY_OFF, ScheduleKind.ABSENCE, ScheduleKind.VACATION).forEach {
                state.fillRecord(ScheduleKind.SHIFT, SHIFT_MORNING)
                state.chooseEntryKind(it)
                state.record()
                runCurrent()
                assertNull(source.recordings.last().shiftId, it.name)
                assertEquals(it, source.recordings.last().kind)
            }
            assertEquals(3, source.recordings.size)
        }

    @Test
    fun emptyEndAndNoteGoAsNullAndTheRangeAsDates() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.fillRecord(ScheduleKind.VACATION)
            state.record()
            runCurrent()
            assertNull(source.recordings.last().to)
            assertNull(source.recordings.last().note)
            state.fillRecord(ScheduleKind.VACATION, to = "10/12/2026", note = " atestado ")
            state.record()
            runCurrent()
            assertEquals(LocalDate.of(2026, 12, 10), source.recordings.last().to)
            assertEquals("atestado", source.recordings.last().note)
        }

    @Test
    fun entryFieldsAreCheckedWithoutNetwork() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.record()
            assertEquals(StaffConfigText.EMPLOYEE_REQUIRED, state.entryErrors["employeeId"])
            state.fillRecord(ScheduleKind.DAY_OFF, from = "05/12/2026", to = "04/12/2026")
            state.record()
            assertEquals(StaffConfigText.ENDS_BEFORE_START, state.entryErrors["to"])
            state.entryTo = "05/05/2027"
            state.record()
            assertEquals(StaffConfigText.PERIOD_TOO_LONG, state.entryErrors["to"])
            state.entryTo = ""
            state.entryNote = "x".repeat(201)
            state.record()
            assertEquals(StaffConfigText.NOTE_TOO_LONG, state.entryErrors["note"])
            assertTrue(source.recordings.isEmpty())
        }

    @Test
    fun serverRefusalsShowInPortuguese() =
        runTest {
            listOf(
                "SCHEDULE_ENTRY_INVALID" to "A entrada da escala é inválida.",
                "EMPLOYEE_INACTIVE" to "O colaborador está inativo.",
                "UNKNOWN_EMPLOYEE" to "O colaborador informado não existe.",
                "UNKNOWN_SHIFT" to "O turno informado não existe.",
            ).forEach { (code, text) ->
                val source = FakeStaffConfigSource()
                val state = state(source)
                source.failWith = ApiError.Problem(422, code, null, emptyList())
                state.fillRecord(ScheduleKind.DAY_OFF)
                state.record()
                runCurrent()
                assertEquals(text, state.recordMessage, code)
                assertNull(state.recordResult)
            }
        }

    @Test
    fun refreshChoicesPicksUpANewEmployeeAndKeepsWhatWasTyped() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.entryNote = "ficou"
            source.employees += employeeResponse(EMPLOYEE_NEW, name = "Zélia")
            state.refreshChoices()
            runCurrent()
            assertTrue(state.activeEmployees.any { it.id.toString() == EMPLOYEE_NEW })
            assertEquals("ficou", state.entryNote)
        }

    @Test
    fun withoutEmployeesReadTheChoicesAreNotReadAndTheNoticeSaysWhy() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source, setOf(STAFF_SCHEDULE_READ, STAFF_SCHEDULE_MANAGE))
            assertFalse(state.choicesAllowed)
            assertEquals(0, source.employeeListReads + source.shiftListReads + source.departmentListReads)
            assertFalse(state.loading)
        }

    @Test
    fun loadingIsTrueUntilTheChoicesAreRead() =
        runTest {
            val state = ScheduleBuildState(FakeStaffConfigSource(), backgroundScope, manage)
            assertTrue(state.loading)
            runCurrent()
            assertFalse(state.loading)
        }

    @Test
    fun doubleClickRecordsOnce() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.fillRecord(ScheduleKind.DAY_OFF)
            source.gate = CompletableDeferred()
            state.record()
            state.record()
            runCurrent()
            assertEquals(1, source.recordings.size)
            assertTrue(state.recording)
            source.gate?.complete(Unit)
            runCurrent()
            assertFalse(state.recording)
            assertEquals(StaffConfigText.ENTRY_RECORDED, state.recordResult)
        }

    @Test
    fun noteStaysOutOfToString() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.fillRecord(ScheduleKind.ABSENCE, note = "atestado médico")
            assertFalse(state.toString().contains("atestado"))
            state.record()
            runCurrent()
            assertFalse(state.toString().contains("atestado"))
            assertFalse(
                source.recordings
                    .single()
                    .toString()
                    .contains("atestado"),
            )
        }

    @Test
    fun withoutManagePermissionNothingIsSent() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source, setOf(STAFF_SCHEDULE_READ))
            assertFalse(state.canManage)
            state.generate()
            state.fillRecord(ScheduleKind.DAY_OFF)
            state.record()
            runCurrent()
            assertTrue(source.generations.isEmpty())
            assertTrue(source.recordings.isEmpty())
        }

    @Test
    fun entryShiftsAreTheOnesOfTheServer() =
        runTest {
            val state = state(FakeStaffConfigSource())
            assertEquals(setOf(SHIFT_MORNING, SHIFT_NIGHT), state.shifts.map { it.id.toString() }.toSet())
            assertEquals(listOf(EMPLOYEE_ANA), state.activeEmployees.map { it.id.toString() })
            assertEquals(BusinessDate(LocalDate.of(2026, 11, 29)), state.businessDate)
        }
}
