package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.core.types.BusinessDate
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ENTRY_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val ENTRY_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a02"
private const val EMPLOYEE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
private const val DEPT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val DEPT_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val SHIFT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val SHIFT_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"
private const val EMPLOYEE_NAME = "Camareira Sigilosa Demo"

/** A escala, os setores e os turnos contra o `MockEngine`; só dados fictícios. */
class StaffFacadeTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun core(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { request ->
                requests += request
                handler(request)
            },
        )

    private val date = BusinessDate(LocalDate.of(2026, 11, 27))

    private fun shift(
        start: String = "23:00:00",
        end: String = "07:00:00",
    ) = """{"crossesMidnight":true,"end":"$end","id":"$SHIFT","name":"Noite","start":"$start"}"""

    private fun entry(
        id: String = ENTRY_1,
        kind: String = "SHIFT",
        shift: String? = shift(),
        date: String = "2026-11-27",
        note: String? = null,
    ) = """{"date":"$date","departmentId":"$DEPT","employeeId":"$EMPLOYEE","employeeName":"$EMPLOYEE_NAME",
        "id":"$id","kind":"$kind","source":"MANUAL","shift":${shift ?: "null"},
        "note":${note?.let { "\"$it\"" } ?: "null"},"updatedAt":"2026-11-27T10:00:00Z"}"""

    private fun shiftRow(
        id: String,
        name: String,
    ) = """{"createdAt":"2026-11-27T10:00:00Z","crossesMidnight":false,"departmentId":"$DEPT","end":"15:00:00",
        "id":"$id","name":"$name","start":"07:00:00","updatedAt":"2026-11-27T10:00:00Z"}"""

    private fun department(
        id: String,
        name: String,
    ) = """{"createdAt":"2026-11-27T10:00:00Z","id":"$id","name":"$name","updatedAt":"2026-11-27T10:00:00Z"}"""

    @Test
    fun scheduleOfReadsEveryPage() =
        runTest {
            core { request ->
                if (request.url.parameters["cursor"] == null) {
                    json("""{"items":[${entry()}],"nextCursor":"c2"}""")
                } else {
                    json("""{"items":[${entry(ENTRY_2, "DAY_OFF", null, note = "folga combinada")}]}""")
                }
            }.use { core ->
                val all = core.staff.scheduleOf(date)
                assertEquals(
                    listOf(
                        ScheduleEntry(
                            id = ENTRY_1,
                            date = date,
                            employeeId = EMPLOYEE,
                            employeeName = EMPLOYEE_NAME,
                            departmentId = DEPT,
                            kind = ScheduleKind.SHIFT,
                            shift = EntryShift(SHIFT, "Noite", LocalTime.of(23, 0), LocalTime.of(7, 0), true),
                            note = null,
                        ),
                        ScheduleEntry(
                            id = ENTRY_2,
                            date = date,
                            employeeId = EMPLOYEE,
                            employeeName = EMPLOYEE_NAME,
                            departmentId = DEPT,
                            kind = ScheduleKind.DAY_OFF,
                            shift = null,
                            note = "folga combinada",
                        ),
                    ),
                    all,
                )
            }
            assertEquals(2, requests.size)
            val first = requests[0]
            assertEquals(HttpMethod.Get, first.method)
            assertEquals("/api/v1/schedule", first.url.encodedPath)
            assertEquals("2026-11-27", first.url.parameters["from"])
            assertEquals("2026-11-27", first.url.parameters["to"])
            assertEquals("200", first.url.parameters["limit"])
            assertNull(first.url.parameters["departmentId"])
            assertNull(first.url.parameters["employeeId"])
            assertEquals("c2", requests[1].url.parameters["cursor"])
            assertEquals("2026-11-27", requests[1].url.parameters["from"])
        }

    @Test
    fun scheduleOfRefusalsAreTyped() =
        runTest {
            core { problem(HttpStatusCode.BadRequest, "SCHEDULE_PERIOD_INVALID") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.staff.scheduleOf(date) }
                assertEquals(400, error.status)
                assertEquals("SCHEDULE_PERIOD_INVALID", error.code)
            }
            core { problem(HttpStatusCode.Forbidden, "FORBIDDEN") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.staff.scheduleOf(date) }
                assertEquals(403, error.status)
                assertEquals("FORBIDDEN", error.code)
            }
        }

    @Test
    fun timesAreParsedFromTheContract() =
        runTest {
            core { json("""{"items":[${entry(shift = shift("07:00", "15:00:00"))}]}""") }.use { core ->
                val entry = core.staff.scheduleOf(date).single()
                val shift = checkNotNull(entry.shift)
                assertEquals(LocalTime.of(7, 0), shift.start)
                assertEquals(LocalTime.of(15, 0), shift.end)
            }
            listOf("7h", "25:00", "07:00:00Z", "").forEach { bad ->
                core { json("""{"items":[${entry(shift = shift(end = bad))}]}""") }.use { core ->
                    val error = assertFailsWith<ApiError.IncompatibleResponse> { core.staff.scheduleOf(date) }
                    assertNoValue(error, bad)
                }
            }
        }

    @Test
    fun unreadableDateOrKindIsIncompatible() =
        runTest {
            core { json("""{"items":[${entry(date = "27/11/2026")}]}""") }.use { core ->
                assertNoValue(assertFailsWith<ApiError.IncompatibleResponse> { core.staff.scheduleOf(date) }, "27/11")
            }
            core { json("""{"items":[${entry(kind = "OVERTIME")}]}""") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.staff.scheduleOf(date) }
            }
        }

    @Test
    fun scheduleEntryToStringHidesTheEmployeeName() {
        val entry =
            ScheduleEntry(ENTRY_1, date, EMPLOYEE, EMPLOYEE_NAME, DEPT, ScheduleKind.SWAP, null, "nota sigilosa")
        val text = entry.toString()
        assertFalse(text.contains(EMPLOYEE_NAME), text)
        assertFalse(text.contains("nota sigilosa"), text)
        assertTrue(text.contains("SWAP"), text)
    }

    @Test
    fun departmentsReadEveryPage() =
        runTest {
            core { request ->
                if (request.url.parameters["cursor"] == null) {
                    json("""{"items":[${department(DEPT, "Recepção")}],"nextCursor":"c2"}""")
                } else {
                    json("""{"items":[${department(DEPT_2, "Governança")}]}""")
                }
            }.use { core ->
                assertEquals(
                    listOf(Department(DEPT, "Recepção"), Department(DEPT_2, "Governança")),
                    core.staff.departments(),
                )
            }
            assertEquals("/api/v1/departments", requests[0].url.encodedPath)
            assertEquals("200", requests[0].url.parameters["limit"])
            assertEquals("c2", requests[1].url.parameters["cursor"])
        }

    @Test
    fun departmentsCarryTheirKey() =
        runTest {
            val rows =
                """{"items":[{"createdAt":"2026-11-27T10:00:00Z","id":"$DEPT","key":"HOUSEKEEPING",
                "name":"Governança","updatedAt":"2026-11-27T10:00:00Z"},{"createdAt":"2026-11-27T10:00:00Z",
                "id":"$DEPT_2","key":null,"name":"Eventos extras","updatedAt":"2026-11-27T10:00:00Z"}]}"""
            val expected = listOf(Department(DEPT, "Governança", "HOUSEKEEPING"), Department(DEPT_2, "Eventos extras"))
            core { json(rows) }.use { core ->
                assertEquals(expected, core.staff.departments())
                assertEquals(expected, core.traces.departments(), "os recados leem a mesma chave")
            }
            assertNull(Department(DEPT, "Recepção").key, "sem a chave, nula")
        }

    @Test
    fun shiftsReadEveryPage() =
        runTest {
            core { request ->
                if (request.url.parameters["cursor"] == null) {
                    json("""{"items":[${shiftRow(SHIFT, "Manhã")}],"nextCursor":"c2"}""")
                } else {
                    json("""{"items":[${shiftRow(SHIFT_2, "Tarde")}]}""")
                }
            }.use { core ->
                assertEquals(listOf("Manhã", "Tarde"), core.staff.shifts().map { it.name })
            }
            assertEquals("/api/v1/shifts", requests[0].url.encodedPath)
            assertEquals("200", requests[0].url.parameters["limit"])
            assertNull(requests[0].url.parameters["departmentId"])
            assertEquals("c2", requests[1].url.parameters["cursor"])
        }

    private fun assertNoValue(
        error: Throwable,
        value: String,
    ) {
        if (value.isEmpty()) return
        var cause: Throwable? = error
        while (cause != null) {
            assertFalse(cause.message.orEmpty().contains(value), cause.message)
            cause = cause.cause
        }
    }
}
