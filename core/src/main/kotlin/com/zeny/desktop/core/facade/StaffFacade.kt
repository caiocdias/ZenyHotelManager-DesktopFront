package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.client.StaffApi
import com.zeny.desktop.sdk.model.EntryShiftResponse
import com.zeny.desktop.sdk.model.ScheduleEntryResponse
import com.zeny.desktop.sdk.model.ShiftResponse
import de.quati.kotlin.util.Option
import java.time.DateTimeException
import java.time.LocalTime

/** Maior página que o contrato aceita: as listas vêm inteiras, com o mínimo de idas ao servidor. */
private const val STAFF_PAGE_SIZE = 200

/** O tipo de uma entrada da escala: turno, troca, folga, falta ou férias. */
enum class ScheduleKind { SHIFT, SWAP, DAY_OFF, ABSENCE, VACATION }

/** O turno de uma entrada; [crossesMidnight] quando termina no dia seguinte à data da entrada. */
data class EntryShift(
    val id: String,
    val name: String,
    val start: LocalTime,
    val end: LocalTime,
    val crossesMidnight: Boolean,
)

/**
 * Uma entrada da escala numa data; [departmentId] é o do turno, ou o do colaborador nas ausências, e [shift] é nulo
 * nas ausências. O nome do colaborador e a nota ficam fora do `toString` (LGPD).
 */
data class ScheduleEntry(
    val id: String,
    val date: BusinessDate,
    val employeeId: String,
    val employeeName: String,
    val departmentId: String,
    val kind: ScheduleKind,
    val shift: EntryShift?,
    val note: String?,
) {
    override fun toString(): String = "ScheduleEntry(id=$id, date=${date.toApi()}, kind=$kind, shift=${shift?.id})"
}

/** Um colaborador para os relatórios; o nome fica fora do `toString` (LGPD). */
data class Employee(
    val id: String,
    val name: String,
) {
    override fun toString(): String = "Employee(id=$id)"
}

/**
 * A escala (`staff.schedule.read`; com escopo `OWN`, o servidor devolve só as do colaborador vinculado), os setores e
 * os turnos (`staff.employees.read`). Horas e datas fora do contrato são `IncompatibleResponse`, sem o valor na
 * mensagem.
 */
class StaffFacade internal constructor(
    private val staff: StaffApi,
    private val executor: ApiExecutor,
) {
    /** Todas as entradas da escala de [date], em todas as páginas. */
    suspend fun scheduleOf(date: BusinessDate): List<ScheduleEntry> =
        allPages { cursor, limit ->
            val page =
                executor
                    .execute {
                        staff.listScheduleEntries(
                            from = date.toApi(),
                            to = date.toApi(),
                            cursor = cursor,
                            limit = limit,
                            block = it.headers,
                        )
                    }.value
            Page(page.items.map(::scheduleEntryOf), page.nextCursor.valueOrNull())
        }

    /** Os setores, na ordem do servidor. */
    suspend fun departments(): List<Department> =
        allPages { cursor, limit ->
            val page = executor.execute { staff.listDepartments(cursor, limit, it.headers) }.value
            Page(page.items.map(::departmentOf), page.nextCursor.valueOrNull())
        }

    /** Os turnos de todos os setores, na ordem do servidor. */
    suspend fun shifts(): List<ShiftResponse> =
        allPages { cursor, limit ->
            val page = executor.execute { staff.listShifts(null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    /** Todos os colaboradores, em todas as páginas, na ordem do servidor. */
    suspend fun employees(): List<Employee> =
        allPages { cursor, limit ->
            val page = executor.execute { staff.listEmployees(null, null, cursor, limit, it.headers) }.value
            Page(page.items.map { Employee(it.id.toString(), it.name) }, page.nextCursor.valueOrNull())
        }
}

/** A entrada do contrato como a fachada a entrega; também usada ao lançar entradas. */
internal fun scheduleEntryOf(it: ScheduleEntryResponse) =
    ScheduleEntry(
        id = it.id.toString(),
        date = dateOf(it.date),
        employeeId = it.employeeId.toString(),
        employeeName = it.employeeName,
        departmentId = it.departmentId.toString(),
        kind = kindOf(it.kind),
        shift = (it.shift as? Option.Some)?.value?.let(::shiftOf),
        note = (it.note as? Option.Some)?.value,
    )

private fun kindOf(kind: ScheduleEntryResponse.Kind): ScheduleKind =
    when (kind) {
        ScheduleEntryResponse.Kind.SHIFT -> ScheduleKind.SHIFT
        ScheduleEntryResponse.Kind.SWAP -> ScheduleKind.SWAP
        ScheduleEntryResponse.Kind.DAY_OFF -> ScheduleKind.DAY_OFF
        ScheduleEntryResponse.Kind.ABSENCE -> ScheduleKind.ABSENCE
        ScheduleEntryResponse.Kind.VACATION -> ScheduleKind.VACATION
    }

private fun shiftOf(it: EntryShiftResponse) =
    EntryShift(it.id.toString(), it.name, timeOf(it.start), timeOf(it.end), it.crossesMidnight)

/** O `time-local` do contrato: hora e minuto, com segundos e fração opcionais, sem fuso. */
private val TIME_TEXT = Regex("""^\d{2}:\d{2}(:\d{2}(\.\d{1,9})?)?$""")

private fun timeOf(text: String): LocalTime {
    if (!TIME_TEXT.matches(text)) throw unreadable("hora ilegível")
    return try {
        LocalTime.parse(text)
    } catch (_: DateTimeException) {
        throw unreadable("hora ilegível")
    }
}

private fun dateOf(text: String): BusinessDate =
    try {
        BusinessDate.parse(text)
    } catch (_: IllegalArgumentException) {
        throw unreadable("data ilegível")
    }

/** Fora do contrato, sem o valor na mensagem. */
private fun unreadable(what: String) =
    ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException(what)))

private fun Option<String?>.valueOrNull(): String? = (this as? Option.Some)?.value?.takeIf { it.isNotBlank() }

private suspend fun <I> allPages(fetch: suspend (cursor: String?, limit: Int) -> Page<I>): List<I> {
    val pager = CursorPager(STAFF_PAGE_SIZE, fetch)
    val all = mutableListOf<I>()
    while (pager.hasMore) all += pager.next()
    return all
}
