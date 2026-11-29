package com.zeny.desktop.app.management

import com.zeny.desktop.app.schedule.ScheduleSource
import com.zeny.desktop.app.schedule.ScheduleState
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.Department
import com.zeny.desktop.core.facade.EntryShift
import com.zeny.desktop.core.facade.GenerateInput
import com.zeny.desktop.core.facade.GenerationResult
import com.zeny.desktop.core.facade.PatternKind
import com.zeny.desktop.core.facade.RecordEntriesInput
import com.zeny.desktop.core.facade.ScheduleEntry
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * O servidor de mentira da escala: as mesmas entradas servem a montagem (`StaffConfigSource`) e a área "Escala" do M6
 * (`ScheduleSource`). As duas portas têm um `departments()` de tipos diferentes, então são duas faces do mesmo objeto.
 */
private class FlowServer {
    val staff = FakeStaffConfigSource()
    val entries = mutableMapOf<LocalDate, MutableList<ScheduleEntry>>()

    val schedule: ScheduleSource =
        object : ScheduleSource {
            override suspend fun scheduleOf(date: BusinessDate): List<ScheduleEntry> = entries[date.value].orEmpty()

            override suspend fun departments(): List<Department> = listOf(Department(DEPARTMENT_RECEPTION, "Recepção"))

            override suspend fun businessDay(): BusinessDay = staff.businessDay()
        }

    init {
        staff.patterns.clear()
        staff.onGenerate = ::generate
        staff.onRecord = ::record
    }

    /** Cria as entradas de turno dos padrões fixos ativos; o que foi lançado à mão fica. */
    private fun generate(input: GenerateInput): GenerationResult {
        var created = 0
        var kept = 0
        var day = input.from
        while (!day.isAfter(input.to)) {
            val list = entries.getOrPut(day) { mutableListOf() }
            staff.patterns.filter { it.active }.forEach { pattern ->
                val weekdays = pattern.weekdays.map { DayOfWeek.valueOf(it.value) }
                val starts = LocalDate.parse(pattern.startsOn)
                if (!day.isBefore(starts) && day.dayOfWeek in weekdays) {
                    if (list.any { it.employeeId == pattern.employeeId.toString() }) {
                        kept++
                    } else {
                        list +=
                            entryOf(day, pattern.employeeId.toString(), ScheduleKind.SHIFT, pattern.shiftId.toString())
                        created++
                    }
                }
            }
            day = day.plusDays(1)
        }
        return GenerationResult(input.from, input.to, created, 0, 0, kept)
    }

    private fun record(input: RecordEntriesInput): List<ScheduleEntry> {
        val end = input.to ?: input.from
        val recorded = mutableListOf<ScheduleEntry>()
        var day = input.from
        while (!day.isAfter(end)) {
            val list = entries.getOrPut(day) { mutableListOf() }
            list.removeAll { it.employeeId == input.employeeId }
            val entry = entryOf(day, input.employeeId, input.kind, input.shiftId)
            list += entry
            recorded += entry
            day = day.plusDays(1)
        }
        return recorded
    }

    private fun entryOf(
        day: LocalDate,
        employeeId: String,
        kind: ScheduleKind,
        shiftId: String?,
    ): ScheduleEntry {
        val employee = staff.employees.first { it.id.toString() == employeeId }
        val shift =
            shiftId?.let { id ->
                val read = staff.shifts.first { it.id.toString() == id }
                EntryShift(id, read.name, LocalTime.parse(read.start), LocalTime.parse(read.end), read.crossesMidnight)
            }
        return ScheduleEntry(
            id = "0199d6b8-1f2e-7a3b-8c4d-${entries.values.sumOf { it.size } + 1000}".padEnd(36, '0'),
            date = BusinessDate(day),
            employeeId = employeeId,
            employeeName = employee.name,
            departmentId = employee.departmentId.toString(),
            kind = kind,
            shift = shift,
            note = null,
        )
    }
}

/** O ponta a ponta na fonte falsa: o padrão criado pela aba "Padrões", a geração e o lançamento vistos na "Escala". */
@OptIn(ExperimentalCoroutinesApi::class)
class ScheduleBuildFlowTest {
    private val permissions = setOf(STAFF_SCHEDULE_READ, STAFF_SCHEDULE_MANAGE, STAFF_EMPLOYEES_READ)

    private fun TestScope.createFixedTuesdayPattern(server: FlowServer) {
        val patterns = SchedulePatternsState(server.staff, backgroundScope, permissions)
        runCurrent()
        patterns.startCreate()
        patterns.chooseEmployee(EMPLOYEE_ANA)
        patterns.chooseKind(PatternKind.FIXED)
        patterns.chooseShift(SHIFT_MORNING)
        patterns.toggleWeekday(DayOfWeek.TUESDAY)
        patterns.startsOn = "01/12/2026"
        patterns.save()
        runCurrent()
        assertEquals(1, server.staff.patternCreates.size)
    }

    private fun TestScope.generateTheWeek(server: FlowServer): ScheduleBuildState {
        val build = ScheduleBuildState(server.staff, backgroundScope, permissions)
        runCurrent()
        build.generateFrom = "01/12/2026"
        build.generateTo = "07/12/2026"
        build.generate()
        runCurrent()
        return build
    }

    private fun TestScope.openScheduleAt(
        server: FlowServer,
        date: String,
    ): ScheduleState {
        val area = ScheduleState(server.schedule, backgroundScope, setOf(STAFF_SCHEDULE_READ, STAFF_EMPLOYEES_READ))
        runCurrent()
        area.setDate(date)
        runCurrent()
        return area
    }

    @Test
    fun generatedWeekShowsInTheScheduleArea() =
        runTest {
            val server = FlowServer()
            createFixedTuesdayPattern(server)
            val build = generateTheWeek(server)
            assertTrue(checkNotNull(build.generationResult).contains("1 criada"), build.generationResult)
            val area = openScheduleAt(server, "01/12/2026")
            val department = area.departments.single()
            val shift = department.shifts.single()
            assertTrue(shift.title.startsWith("Manhã"), shift.title)
            assertEquals(listOf("Ana Souza"), shift.people.map { it.name })
            assertTrue(department.absences.isEmpty())
            // quarta-feira: o padrão fixo não pede ninguém
            assertTrue(openScheduleAt(server, "02/12/2026").departments.isEmpty())
        }

    @Test
    fun recordedDayOffShowsOnTheChosenDate() =
        runTest {
            val server = FlowServer()
            createFixedTuesdayPattern(server)
            generateTheWeek(server)
            val build = ScheduleBuildState(server.staff, backgroundScope, permissions)
            runCurrent()
            build.chooseEntryEmployee(EMPLOYEE_ANA)
            build.chooseEntryKind(ScheduleKind.DAY_OFF)
            build.entryFrom = "01/12/2026"
            build.record()
            runCurrent()
            assertEquals(StaffConfigText.ENTRY_RECORDED, build.recordResult)
            val area = openScheduleAt(server, "01/12/2026")
            val department = area.departments.single()
            assertTrue(department.shifts.isEmpty())
            val absence = department.absences.single()
            assertEquals("Ana Souza", absence.name)
            assertEquals("Folga", absence.kind)
            // gerar de novo não desfaz a folga lançada à mão
            build.generate()
            runCurrent()
            assertEquals(
                "Folga",
                openScheduleAt(server, "01/12/2026")
                    .departments
                    .single()
                    .absences
                    .single()
                    .kind,
            )
        }
}
