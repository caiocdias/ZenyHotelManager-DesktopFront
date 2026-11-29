package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private const val DEPARTMENT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val SHIFT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e11"
private const val EMPLOYEE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e21"
private const val PATTERN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e31"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e41"
private const val VERSION = "\"4\""
private const val STAMP = "2026-11-12T10:00:00Z"

/** A fachada de setores e turnos contra o `MockEngine`. */
class StaffConfigFacadeTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()
    private val bodies = CopyOnWriteArrayList<String>()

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
                bodies += request.body.toByteArray().decodeToString()
                handler(request)
            },
        )

    private val department =
        """{"createdAt":"$STAMP","id":"$DEPARTMENT","key":"RECEPTION","name":"Recepção","updatedAt":"$STAMP"}"""

    private val shift =
        """{"createdAt":"$STAMP","crossesMidnight":true,"departmentId":"$DEPARTMENT","end":"07:00","id":"$SHIFT",
        "name":"Noite","start":"19:00","updatedAt":"$STAMP"}"""

    private fun MockRequestHandleScope.versioned(
        body: String,
        etag: String? = VERSION,
    ): HttpResponseData =
        if (etag == null) json(body, HttpStatusCode.OK) else json(body, HttpStatusCode.OK, HttpHeaders.ETag to etag)

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    @Test
    fun createDepartmentSendsName() =
        runTest {
            core { versioned(department) }.use { core ->
                val created = core.staffConfig.createDepartment("Recepção")
                assertEquals(VERSION, created.etag)
                assertEquals("Recepção", created.value.name)
            }
            assertEquals(HttpMethod.Post, requests.single().method)
            assertEquals("/api/v1/departments", requests.single().url.encodedPath)
            assertNull(requests.single().headers["Idempotency-Key"])
            assertEquals(setOf("name"), lastBody().keys)
            assertEquals("Recepção", lastBody().getValue("name").jsonPrimitive.content)
        }

    @Test
    fun updateDepartmentSendsIfMatch() =
        runTest {
            core { versioned(department) }.use { core ->
                assertEquals(VERSION, core.staffConfig.department(DEPARTMENT).etag)
                core.staffConfig.updateDepartment(DEPARTMENT, "\"3\"", "Portaria")
            }
            assertEquals(HttpMethod.Put, requests.last().method)
            assertEquals("\"3\"", requests.last().headers[HttpHeaders.IfMatch])
            assertEquals("/api/v1/departments/$DEPARTMENT", requests.last().url.encodedPath)
            assertEquals(setOf("name"), lastBody().keys)
            assertEquals("Portaria", lastBody().getValue("name").jsonPrimitive.content)
        }

    @Test
    fun createShiftSendsDepartmentAndTimes() =
        runTest {
            core { versioned(shift) }.use { core ->
                val created =
                    core.staffConfig.createShift(
                        ShiftInput(DEPARTMENT, "Noite", LocalTime.of(19, 0), LocalTime.of(7, 5)),
                    )
                assertEquals(VERSION, created.etag)
                assertEquals(true, created.value.crossesMidnight)
            }
            assertEquals(HttpMethod.Post, requests.single().method)
            assertEquals("/api/v1/shifts", requests.single().url.encodedPath)
            val body = lastBody()
            assertEquals(setOf("departmentId", "name", "start", "end"), body.keys)
            assertEquals(DEPARTMENT, body.getValue("departmentId").jsonPrimitive.content)
            assertEquals("Noite", body.getValue("name").jsonPrimitive.content)
            assertEquals("19:00", body.getValue("start").jsonPrimitive.content)
            assertEquals("07:05", body.getValue("end").jsonPrimitive.content)
        }

    @Test
    fun updateShiftSendsOnlyNameAndTimesWithIfMatch() =
        runTest {
            core { versioned(shift) }.use { core ->
                assertEquals(VERSION, core.staffConfig.shift(SHIFT).etag)
                core.staffConfig.updateShift(
                    SHIFT,
                    "\"3\"",
                    ShiftUpdateInput("Manhã", LocalTime.of(6, 0), LocalTime.of(14, 0)),
                )
            }
            assertEquals(HttpMethod.Put, requests.last().method)
            assertEquals("\"3\"", requests.last().headers[HttpHeaders.IfMatch])
            assertEquals("/api/v1/shifts/$SHIFT", requests.last().url.encodedPath)
            val body = lastBody()
            assertEquals(setOf("name", "start", "end"), body.keys)
            assertEquals("06:00", body.getValue("start").jsonPrimitive.content)
            assertEquals("14:00", body.getValue("end").jsonPrimitive.content)
        }

    @Test
    fun listsReadEveryPageAndShiftsCanFilterByDepartment() =
        runTest {
            core {
                val next = if (it.url.parameters["cursor"] == null) ""","nextCursor":"c2"""" else ""
                val item = if (it.url.encodedPath.endsWith("/shifts")) shift else department
                json("""{"items":[$item]$next}""", HttpStatusCode.OK)
            }.use { core ->
                assertEquals(2, core.staffConfig.departments().size)
                assertEquals(2, core.staffConfig.shifts().size)
                assertNull(requests.last().url.parameters["departmentId"])
                requests.clear()
                assertEquals(2, core.staffConfig.shifts(DEPARTMENT).size)
                assertEquals(DEPARTMENT, requests.first().url.parameters["departmentId"])
            }
        }

    @Test
    fun missingEtagIsIncompatibleAndBadInputNeverReachesTheNetwork() =
        runTest {
            core { versioned(department, etag = null) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.staffConfig.department(DEPARTMENT) }
                requests.clear()
                assertFailsWith<IllegalArgumentException> { core.staffConfig.department("x") }
                assertFailsWith<IllegalArgumentException> { core.staffConfig.shift("x") }
                assertFailsWith<IllegalArgumentException> { core.staffConfig.updateDepartment(DEPARTMENT, " ", "A") }
                assertFailsWith<IllegalArgumentException> {
                    core.staffConfig.createShift(ShiftInput("x", "A", LocalTime.of(1, 0), LocalTime.of(2, 0)))
                }
                assertFailsWith<IllegalArgumentException> {
                    core.staffConfig.updateShift(
                        SHIFT,
                        " ",
                        ShiftUpdateInput("A", LocalTime.of(1, 0), LocalTime.of(2, 0)),
                    )
                }
            }
            assertEquals(0, requests.size)
        }

    private val employee =
        """{"active":true,"createdAt":"$STAMP","departmentId":"$DEPARTMENT","email":null,"id":"$EMPLOYEE",
        "name":"Ana","phone":null,"position":"Recepcionista","updatedAt":"$STAMP","userId":"$USER"}"""

    private val pattern =
        """{"active":true,"createdAt":"$STAMP","employeeId":"$EMPLOYEE","endsOn":null,"id":"$PATTERN","kind":"FIXED",
        "shiftId":"$SHIFT","startsOn":"2026-12-01","updatedAt":"$STAMP","weekdays":["MONDAY","FRIDAY"]}"""

    @Test
    fun createEmployeeSendsOptionalFieldsAsJsonNull() =
        runTest {
            core { versioned(employee) }.use { core ->
                core.staffConfig.createEmployee(EmployeeInput(DEPARTMENT, "Ana", "Recepcionista", null, null, null))
            }
            assertEquals(HttpMethod.Post, requests.single().method)
            assertEquals("/api/v1/employees", requests.single().url.encodedPath)
            val body = lastBody()
            assertEquals(setOf("departmentId", "name", "position", "email", "phone", "userId"), body.keys)
            assertEquals(JsonNull, body.getValue("email"))
            assertEquals(JsonNull, body.getValue("phone"))
            assertEquals(JsonNull, body.getValue("userId"))
        }

    @Test
    fun updateEmployeeResendsReadUserId() =
        runTest {
            core { versioned(employee) }.use { core ->
                core.staffConfig.updateEmployee(
                    EMPLOYEE,
                    "\"3\"",
                    EmployeeInput(DEPARTMENT, "Ana", "Gerente", "a@x.com", "+5511999999999", USER),
                )
            }
            assertEquals(HttpMethod.Put, requests.last().method)
            assertEquals("\"3\"", requests.last().headers[HttpHeaders.IfMatch])
            assertEquals("/api/v1/employees/$EMPLOYEE", requests.last().url.encodedPath)
            assertEquals(USER, lastBody().getValue("userId").jsonPrimitive.content)
            assertEquals("a@x.com", lastBody().getValue("email").jsonPrimitive.content)
        }

    @Test
    fun updateEmployeeWithNoLinkSendsJsonNull() =
        runTest {
            core { versioned(employee) }.use { core ->
                core.staffConfig.updateEmployee(
                    EMPLOYEE,
                    "\"3\"",
                    EmployeeInput(DEPARTMENT, "Ana", "Gerente", null, null, null),
                )
            }
            assertEquals(JsonNull, lastBody().getValue("userId"))
        }

    @Test
    fun employeeInputKeepsPersonalDataOutOfToString() {
        val text = EmployeeInput(DEPARTMENT, "Ana Souza", "Gerente", "ana@x.com", "+5511999999999", null).toString()
        listOf("Ana Souza", "ana@x.com", "+5511999999999").forEach { assertEquals(false, text.contains(it)) }
    }

    @Test
    fun deactivateAndReactivateEmployeeUseTheirPaths() =
        runTest {
            core { json(employee, HttpStatusCode.OK) }.use { core ->
                core.staffConfig.deactivateEmployee(EMPLOYEE)
                core.staffConfig.reactivateEmployee(EMPLOYEE)
            }
            assertEquals("/api/v1/employees/$EMPLOYEE/deactivate", requests.first().url.encodedPath)
            assertEquals("/api/v1/employees/$EMPLOYEE/reactivate", requests.last().url.encodedPath)
        }

    @Test
    fun employeesReadEveryPageWithFilters() =
        runTest {
            core {
                val next = if (it.url.parameters["cursor"] == null) ""","nextCursor":"c2"""" else ""
                json("""{"items":[$employee]$next}""", HttpStatusCode.OK)
            }.use { core ->
                assertEquals(2, core.staffConfig.employees(DEPARTMENT, true).size)
            }
            assertEquals(DEPARTMENT, requests.first().url.parameters["departmentId"])
            assertEquals("true", requests.first().url.parameters["active"])
        }

    @Test
    fun createPatternSendsWeekdaysAlwaysExplicit() =
        runTest {
            core { versioned(pattern) }.use { core ->
                val start = LocalDate.of(2026, 12, 1)
                core.staffConfig.createSchedulePattern(
                    SchedulePatternInput(EMPLOYEE, PatternKind.TWELVE_THIRTY_SIX, SHIFT, start, null, emptySet()),
                )
                assertEquals(JsonArray(emptyList()), lastBody().getValue("weekdays"))
                assertEquals(JsonNull, lastBody().getValue("endsOn"))
                core.staffConfig.createSchedulePattern(
                    SchedulePatternInput(
                        EMPLOYEE,
                        PatternKind.SIX_ON_ONE_OFF,
                        SHIFT,
                        start,
                        start.plusDays(9),
                        emptySet(),
                    ),
                )
                assertEquals(JsonArray(emptyList()), lastBody().getValue("weekdays"))
                assertEquals("2026-12-10", lastBody().getValue("endsOn").jsonPrimitive.content)
                core.staffConfig.createSchedulePattern(
                    SchedulePatternInput(
                        EMPLOYEE,
                        PatternKind.FIXED,
                        SHIFT,
                        start,
                        null,
                        setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY),
                    ),
                )
                assertEquals(
                    listOf("MONDAY", "FRIDAY"),
                    (lastBody().getValue("weekdays") as JsonArray).map { it.jsonPrimitive.content },
                )
                assertEquals("FIXED", lastBody().getValue("kind").jsonPrimitive.content)
                assertEquals("2026-12-01", lastBody().getValue("startsOn").jsonPrimitive.content)
            }
            assertEquals("/api/v1/schedule-patterns", requests.first().url.encodedPath)
            assertNull(requests.first().headers["Idempotency-Key"])
        }

    @Test
    fun updatePatternSendsWeekdaysWithIfMatch() =
        runTest {
            core { versioned(pattern) }.use { core ->
                core.staffConfig.updateSchedulePattern(
                    PATTERN,
                    "\"3\"",
                    SchedulePatternUpdateInput(
                        PatternKind.SIX_ON_ONE_OFF,
                        SHIFT,
                        LocalDate.of(2026, 12, 1),
                        null,
                        emptySet(),
                    ),
                )
            }
            assertEquals(HttpMethod.Put, requests.last().method)
            assertEquals("\"3\"", requests.last().headers[HttpHeaders.IfMatch])
            assertEquals("/api/v1/schedule-patterns/$PATTERN", requests.last().url.encodedPath)
            assertEquals(setOf("kind", "shiftId", "startsOn", "endsOn", "weekdays"), lastBody().keys)
            assertEquals(JsonArray(emptyList()), lastBody().getValue("weekdays"))
            assertEquals(JsonNull, lastBody().getValue("endsOn"))
        }

    @Test
    fun patternsReadByEmployeeAndDeactivate() =
        runTest {
            core {
                json(
                    if (it.url.encodedPath.endsWith("deactivate")) pattern else """{"items":[$pattern]}""",
                    HttpStatusCode.OK,
                )
            }.use { core ->
                assertEquals(1, core.staffConfig.schedulePatterns(EMPLOYEE).size)
                assertEquals(EMPLOYEE, requests.first().url.parameters["employeeId"])
                core.staffConfig.deactivateSchedulePattern(PATTERN)
            }
            assertEquals("/api/v1/schedule-patterns/$PATTERN/deactivate", requests.last().url.encodedPath)
        }

    private val generation =
        """{"created":5,"from":"2026-12-01","keptManual":1,"removed":3,"to":"2026-12-07","updated":2}"""

    private fun entriesResponse(
        kind: String,
        withShift: Boolean,
    ): String {
        val entryShift =
            if (withShift) {
                """{"crossesMidnight":false,"end":"14:00","id":"$SHIFT","name":"Manhã","start":"06:00"}"""
            } else {
                "null"
            }
        return """{"items":[{"date":"2026-12-02","departmentId":"$DEPARTMENT","employeeId":"$EMPLOYEE",
            "employeeName":"Ana Souza","id":"$PATTERN","kind":"$kind","note":"Consulta","shift":$entryShift,
            "source":"MANUAL","updatedAt":"$STAMP"}]}"""
    }

    @Test
    fun generateSendsPeriodAndOptionalFiltersAsJsonNull() =
        runTest {
            core { json(generation, HttpStatusCode.OK) }.use { core ->
                core.staffConfig.generateSchedule(
                    GenerateInput(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), null, null),
                )
                assertEquals(HttpMethod.Post, requests.last().method)
                assertEquals("/api/v1/schedule/generate", requests.last().url.encodedPath)
                assertNull(requests.last().headers["Idempotency-Key"])
                assertEquals(setOf("from", "to", "departmentId", "employeeId"), lastBody().keys)
                assertEquals("2026-12-01", lastBody().getValue("from").jsonPrimitive.content)
                assertEquals("2026-12-07", lastBody().getValue("to").jsonPrimitive.content)
                assertEquals(JsonNull, lastBody().getValue("departmentId"))
                assertEquals(JsonNull, lastBody().getValue("employeeId"))
                core.staffConfig.generateSchedule(
                    GenerateInput(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), DEPARTMENT, EMPLOYEE),
                )
                assertEquals(DEPARTMENT, lastBody().getValue("departmentId").jsonPrimitive.content)
                assertEquals(EMPLOYEE, lastBody().getValue("employeeId").jsonPrimitive.content)
            }
        }

    @Test
    fun generateReturnsTheServerCounts() =
        runTest {
            core { json(generation, HttpStatusCode.OK) }.use { core ->
                val result =
                    core.staffConfig.generateSchedule(
                        GenerateInput(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), null, null),
                    )
                assertEquals(
                    GenerationResult(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), 5, 2, 3, 1),
                    result,
                )
            }
        }

    @Test
    fun generateWithUnreadableDateIsIncompatible() =
        runTest {
            core { json(generation.replace("2026-12-07", "amanhã"), HttpStatusCode.OK) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> {
                    core.staffConfig.generateSchedule(
                        GenerateInput(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), null, null),
                    )
                }
            }
        }

    @Test
    fun recordEntriesSendsShiftOnlyForShiftAndSwap() =
        runTest {
            core { json(entriesResponse("SHIFT", true), HttpStatusCode.OK) }.use { core ->
                core.staffConfig.recordEntries(
                    RecordEntriesInput(EMPLOYEE, ScheduleKind.SWAP, SHIFT, LocalDate.of(2026, 12, 2), null, null),
                )
                assertEquals("/api/v1/schedule/entries", requests.last().url.encodedPath)
                assertNull(requests.last().headers["Idempotency-Key"])
                assertEquals(setOf("employeeId", "kind", "shiftId", "from", "to", "note"), lastBody().keys)
                assertEquals("SWAP", lastBody().getValue("kind").jsonPrimitive.content)
                assertEquals(SHIFT, lastBody().getValue("shiftId").jsonPrimitive.content)
                assertEquals(JsonNull, lastBody().getValue("to"))
                assertEquals(JsonNull, lastBody().getValue("note"))
                ScheduleKind.entries.filter { it !in setOf(ScheduleKind.SHIFT, ScheduleKind.SWAP) }.forEach {
                    core.staffConfig.recordEntries(
                        RecordEntriesInput(
                            EMPLOYEE,
                            it,
                            SHIFT,
                            LocalDate.of(2026, 12, 2),
                            LocalDate.of(2026, 12, 4),
                            "Consulta",
                        ),
                    )
                    assertEquals(it.name, lastBody().getValue("kind").jsonPrimitive.content)
                    assertEquals(JsonNull, lastBody().getValue("shiftId"))
                    assertEquals("2026-12-04", lastBody().getValue("to").jsonPrimitive.content)
                    assertEquals("Consulta", lastBody().getValue("note").jsonPrimitive.content)
                }
            }
        }

    @Test
    fun recordEntriesReturnsTheEntriesOfTheM6Read() =
        runTest {
            core { json(entriesResponse("DAY_OFF", false), HttpStatusCode.OK) }.use { core ->
                val entries =
                    core.staffConfig.recordEntries(
                        RecordEntriesInput(EMPLOYEE, ScheduleKind.DAY_OFF, null, LocalDate.of(2026, 12, 2), null, null),
                    )
                val entry = entries.single()
                assertEquals(ScheduleKind.DAY_OFF, entry.kind)
                assertNull(entry.shift)
                assertEquals("2026-12-02", entry.date.toApi())
                assertEquals(EMPLOYEE, entry.employeeId)
            }
        }

    @Test
    fun recordEntriesInputKeepsTheNoteOutOfToString() {
        val day = LocalDate.of(2026, 12, 2)
        val input = RecordEntriesInput(EMPLOYEE, ScheduleKind.ABSENCE, null, day, null, "atestado")
        assertEquals(false, input.toString().contains("atestado"))
    }

    @Test
    fun malformedIdsAreRefusedBeforeTheNetwork() =
        runTest {
            core { json(generation, HttpStatusCode.OK) }.use { core ->
                assertFailsWith<IllegalArgumentException> {
                    core.staffConfig.generateSchedule(
                        GenerateInput(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), "x", null),
                    )
                }
                assertFailsWith<IllegalArgumentException> {
                    core.staffConfig.recordEntries(
                        RecordEntriesInput("x", ScheduleKind.DAY_OFF, null, LocalDate.of(2026, 12, 2), null, null),
                    )
                }
            }
            assertEquals(0, requests.size)
        }
}
