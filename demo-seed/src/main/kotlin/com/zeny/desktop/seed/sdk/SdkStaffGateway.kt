@file:OptIn(RawSdkAccess::class)

package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.RawSdkAccess
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.CreateShiftRequest
import com.zeny.desktop.sdk.model.EmployeeRequest
import com.zeny.desktop.sdk.model.RecordScheduleEntriesRequest
import com.zeny.desktop.seed.staff.DepartmentKey
import com.zeny.desktop.seed.staff.EmployeeFound
import com.zeny.desktop.seed.staff.EntryKind
import com.zeny.desktop.seed.staff.ShiftFound
import com.zeny.desktop.seed.staff.StaffGateway
import de.quati.kotlin.util.Option
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.uuid.Uuid

private const val PAGE_SIZE = 200

/** O horário do turno vai em horas e minutos: o servidor recusa segundos diferentes de zero (`SHIFT_TIMES_INVALID`). */
private val HOUR_MINUTE = DateTimeFormatter.ofPattern("HH:mm")

/** O pessoal e a escala sobre o `sdk`. O colaborador vai sem e-mail nem telefone; o `to` vai sempre explícito. */
class SdkStaffGateway(
    private val seed: SeedCore,
) : StaffGateway {
    private val executor get() = seed.executor
    private val staffApi get() = seed.apis.staff

    override suspend fun departmentIds(): Map<DepartmentKey, String> =
        allPages { cursor, limit ->
            val page = executor.execute { staffApi.listDepartments(cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.mapNotNull { department ->
            val key = department.key.valueOrNull()?.name ?: return@mapNotNull null
            DepartmentKey.entries.firstOrNull { it.name == key }?.let { it to department.id.toString() }
        }.toMap()

    override suspend fun shifts(): List<ShiftFound> =
        allPages { cursor, limit ->
            val page = executor.execute { staffApi.listShifts(null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map { ShiftFound(it.id.toString(), it.departmentId.toString(), it.name) }

    override suspend fun createShift(
        departmentId: String,
        name: String,
        start: LocalTime,
        end: LocalTime,
    ): String {
        val request =
            CreateShiftRequest(
                departmentId = Uuid.parse(departmentId),
                end = end.format(HOUR_MINUTE),
                name = name,
                start = start.format(HOUR_MINUTE),
            )
        return executor
            .execute { staffApi.createShift(request, it.headers) }
            .value.id
            .toString()
    }

    override suspend fun employees(): List<EmployeeFound> =
        allPages { cursor, limit ->
            val page = executor.execute { staffApi.listEmployees(null, null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map { EmployeeFound(it.id.toString(), it.name, it.userId.valueOrNull()?.toString(), it.active) }

    override suspend fun createEmployee(
        departmentId: String,
        name: String,
        position: String,
        userId: String?,
    ): String {
        val request =
            EmployeeRequest(
                departmentId = Uuid.parse(departmentId),
                name = name,
                position = position,
                userId = userId?.let { Option.Some(Uuid.parse(it)) } ?: Option.Undefined,
            )
        return executor
            .execute { staffApi.createEmployee(request, it.headers) }
            .value.id
            .toString()
    }

    override suspend fun recordEntries(
        employeeId: String,
        from: LocalDate,
        to: LocalDate,
        kind: EntryKind,
        shiftId: String?,
    ): Int {
        val request =
            RecordScheduleEntriesRequest(
                employeeId = Uuid.parse(employeeId),
                from = from.toString(),
                kind = RecordScheduleEntriesRequest.Kind.fromSerial(kind.name),
                shiftId = shiftId?.let { Option.Some(Uuid.parse(it)) } ?: Option.Undefined,
                to = Option.Some(to.toString()),
            )
        return executor
            .execute { staffApi.recordScheduleEntries(request, it.headers) }
            .value.items.size
    }

    private fun <T> Option<T?>.valueOrNull(): T? = (this as? Option.Some)?.value
}

private suspend fun <I> allPages(fetch: suspend (cursor: String?, limit: Int) -> Page<I>): List<I> {
    val pager = CursorPager(PAGE_SIZE, fetch)
    val all = mutableListOf<I>()
    while (pager.hasMore) all += pager.next()
    return all
}
