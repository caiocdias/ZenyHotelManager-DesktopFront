package com.zeny.desktop.app.schedule

import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.Department
import com.zeny.desktop.core.facade.EntryShift
import com.zeny.desktop.core.facade.ScheduleEntry
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal const val SCHEDULE_READ = "staff.schedule.read"
internal const val EMPLOYEES_READ = "staff.employees.read"

/** A Governanta: lê a escala de todos e os setores. */
internal val HOUSEKEEPER = setOf(SCHEDULE_READ, EMPLOYEES_READ)

/** A Camareira: só a escala dela (`OWN`), sem os setores. */
internal val MAID = setOf(SCHEDULE_READ)

internal val HOUSEKEEPING = Department("0190f000-0000-7000-8000-000000000001", "Governança")
internal val RECEPTION = Department("0190f000-0000-7000-8000-000000000002", "Recepção")

internal val MORNING = shift(1, "Manhã", "07:00", "15:00")
internal val AFTERNOON = shift(2, "Tarde", "15:00", "23:00")
internal val NIGHT = shift(3, "Noite", "22:00", "06:00", crossesMidnight = true)

internal fun date(day: Int): BusinessDate = BusinessDate(LocalDate.of(2026, 11, day))

internal fun shift(
    n: Int,
    name: String,
    start: String,
    end: String,
    crossesMidnight: Boolean = false,
): EntryShift =
    EntryShift(
        "0190f000-0000-7000-8000-00000000010$n",
        name,
        LocalTime.parse(start),
        LocalTime.parse(end),
        crossesMidnight,
    )

@Suppress("LongParameterList") // os campos da entrada que os testes variam
internal fun scheduled(
    n: Int,
    name: String,
    department: Department = HOUSEKEEPING,
    kind: ScheduleKind = ScheduleKind.SHIFT,
    shift: EntryShift? = MORNING,
    on: BusinessDate = date(27),
): ScheduleEntry =
    ScheduleEntry(
        id = "0190f000-0000-7000-8000-00000000020$n",
        date = on,
        employeeId = "0190f000-0000-7000-8000-00000000030$n",
        employeeName = name,
        departmentId = department.id,
        kind = kind,
        shift = shift,
        note = null,
    )

/** A porta da área "Escala" num teste: as entradas por data, os setores, o dia do hotel e as leituras pedidas. */
internal class FakeScheduleSource : ScheduleSource {
    var day = BusinessDay(date(27), ZoneId.of("America/Sao_Paulo"))
    val entries = mutableMapOf<BusinessDate, List<ScheduleEntry>>()
    val departmentList = mutableListOf(HOUSEKEEPING, RECEPTION)

    val scheduleRequests = mutableListOf<BusinessDate>()
    var departmentRequests = 0
    var dayRequests = 0

    var scheduleFailure: Exception? = null
    var departmentsFailure: Exception? = null
    var dayFailure: Exception? = null

    /** Uma leitura da escala dessa data espera até o teste liberar. */
    val holds = mutableMapOf<BusinessDate, CompletableDeferred<Unit>>()

    override suspend fun scheduleOf(date: BusinessDate): List<ScheduleEntry> {
        scheduleRequests += date
        holds[date]?.await()
        scheduleFailure?.let { throw it }
        return entries[date].orEmpty()
    }

    override suspend fun departments(): List<Department> {
        departmentRequests++
        departmentsFailure?.let { throw it }
        return departmentList.toList()
    }

    override suspend fun businessDay(): BusinessDay {
        dayRequests++
        dayFailure?.let { throw it }
        return day
    }
}
