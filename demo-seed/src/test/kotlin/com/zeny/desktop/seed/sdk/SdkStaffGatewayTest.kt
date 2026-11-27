package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.staff.DepartmentKey
import com.zeny.desktop.seed.staff.EmployeeFound
import com.zeny.desktop.seed.staff.EntryKind
import com.zeny.desktop.seed.staff.ShiftFound
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

private const val DEPT_RECEPTION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val DEPT_HOUSEKEEPING = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val DEPT_CUSTOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c03"
private const val DEPT_EVENTS = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c04"
private const val SHIFT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val SHIFT_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"
private const val EMPLOYEE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val EMPLOYEE_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e02"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val ENTRY = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"

/** O pessoal e a escala sobre o `sdk`, com o `MockEngine`. */
class SdkStaffGatewayTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()
    private val bodies = CopyOnWriteArrayList<String>()

    private fun gateway(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        SdkStaffGateway(
            SeedCore(
                SERVER_A,
                MockEngine { request ->
                    requests += request
                    bodies += request.body.toByteArray().decodeToString()
                    handler(request)
                },
            ),
        )

    private fun MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ): HttpResponseData = respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun department(
        id: String,
        key: String?,
    ) = """{"createdAt":"2026-11-27T10:00:00Z","id":"$id",${key?.let { """"key":"$it",""" }.orEmpty()}
        "name":"Setor","updatedAt":"2026-11-27T10:00:00Z"}"""

    private fun shift(
        id: String,
        name: String,
    ) = """{"createdAt":"2026-11-27T10:00:00Z","crossesMidnight":false,"departmentId":"$DEPT_RECEPTION",
        "end":"15:00:00","id":"$id","name":"$name","start":"07:00:00","updatedAt":"2026-11-27T10:00:00Z"}"""

    private fun employee(
        id: String,
        name: String,
        userId: String?,
        active: Boolean = true,
    ) = """{"active":$active,"createdAt":"2026-11-27T10:00:00Z","departmentId":"$DEPT_RECEPTION","id":"$id",
        "name":"$name","position":"Recepcionista","updatedAt":"2026-11-27T10:00:00Z",
        "userId":${userId?.let { "\"$it\"" } ?: "null"}}"""

    private val inactiveAna = employee(EMPLOYEE_2, "Camareira Ana Demo", null, active = false)

    private fun entry(date: String) =
        """{"date":"$date","departmentId":"$DEPT_RECEPTION","employeeId":"$EMPLOYEE","employeeName":"Fictício",
        "id":"$ENTRY","kind":"SHIFT","source":"MANUAL","updatedAt":"2026-11-27T10:00:00Z"}"""

    private fun body(index: Int): JsonObject = Json.parseToJsonElement(bodies[index]).jsonObject

    @Test
    fun departmentIdsReadEveryPageByKey() =
        runTest {
            val ids =
                gateway { request ->
                    if (request.url.parameters["cursor"] == null) {
                        json(
                            """{"items":[${department(DEPT_RECEPTION, "RECEPTION")},${department(DEPT_CUSTOM, null)}],
                            "nextCursor":"p2"}""",
                        )
                    } else {
                        json(
                            """{"items":[${department(DEPT_HOUSEKEEPING, "HOUSEKEEPING")},
                            ${department(DEPT_EVENTS, "EVENTS")}]}""",
                        )
                    }
                }.departmentIds()
            assertEquals(
                mapOf(DepartmentKey.RECEPTION to DEPT_RECEPTION, DepartmentKey.HOUSEKEEPING to DEPT_HOUSEKEEPING),
                ids,
            )
            assertEquals("/api/v1/departments", requests[0].url.encodedPath)
            assertEquals("200", requests[0].url.parameters["limit"])
            assertEquals("p2", requests[1].url.parameters["cursor"])
        }

    @Test
    fun shiftsAndEmployeesReadEveryPage() =
        runTest {
            val staff =
                gateway { request ->
                    val first = request.url.parameters["cursor"] == null
                    when (request.url.encodedPath) {
                        "/api/v1/shifts" -> {
                            json(
                                if (first) {
                                    """{"items":[${shift(SHIFT, "Manhã")}],"nextCursor":"p2"}"""
                                } else {
                                    """{"items":[${shift(SHIFT_2, "Noite")}]}"""
                                },
                            )
                        }

                        else -> {
                            json(
                                if (first) {
                                    """{"items":[${employee(EMPLOYEE, "Recepção da Demo", USER)}],"nextCursor":"p2"}"""
                                } else {
                                    """{"items":[$inactiveAna]}"""
                                },
                            )
                        }
                    }
                }
            assertEquals(
                listOf(ShiftFound(SHIFT, DEPT_RECEPTION, "Manhã"), ShiftFound(SHIFT_2, DEPT_RECEPTION, "Noite")),
                staff.shifts(),
            )
            assertEquals(
                listOf(
                    EmployeeFound(EMPLOYEE, "Recepção da Demo", USER),
                    EmployeeFound(EMPLOYEE_2, "Camareira Ana Demo", null, active = false),
                ),
                staff.employees(),
            )
            assertEquals("200", requests[0].url.parameters["limit"])
            assertEquals("p2", requests[1].url.parameters["cursor"])
            assertEquals("/api/v1/employees", requests[2].url.encodedPath)
            assertNull(requests[2].url.parameters["active"], "ativos e inativos: o vínculo vale para os dois")
            assertEquals("p2", requests[3].url.parameters["cursor"])
        }

    @Test
    fun createShiftSendsHoursAndMinutes() =
        runTest {
            val id =
                gateway { json(shift(SHIFT, "Noite"), HttpStatusCode.Created) }
                    .createShift(DEPT_RECEPTION, "Noite", LocalTime.of(23, 0), LocalTime.of(7, 0))
            assertEquals(SHIFT, id)
            assertEquals(HttpMethod.Post, requests.single().method)
            assertEquals("/api/v1/shifts", requests.single().url.encodedPath)
            assertEquals<Map<String, JsonElement>>(
                mapOf(
                    "departmentId" to JsonPrimitive(DEPT_RECEPTION),
                    "name" to JsonPrimitive("Noite"),
                    "start" to JsonPrimitive("23:00"),
                    "end" to JsonPrimitive("07:00"),
                ),
                body(0),
            )
        }

    @Test
    fun createEmployeeSendsNoContactAndTheUserOnlyWhenLinked() =
        runTest {
            val staff = gateway { json(employee(EMPLOYEE, "Fictício", null), HttpStatusCode.Created) }
            assertEquals(EMPLOYEE, staff.createEmployee(DEPT_RECEPTION, "Camareira Ana Demo", "Camareira", null))
            staff.createEmployee(DEPT_RECEPTION, "Recepção da Demo", "Recepcionista", USER)
            assertEquals("/api/v1/employees", requests[0].url.encodedPath)
            assertEquals<Map<String, JsonElement>>(
                mapOf(
                    "departmentId" to JsonPrimitive(DEPT_RECEPTION),
                    "name" to JsonPrimitive("Camareira Ana Demo"),
                    "position" to JsonPrimitive("Camareira"),
                ),
                body(0),
            )
            assertEquals(JsonPrimitive(USER), body(1)["userId"])
            listOf("email", "phone").forEach { assertFalse(body(1).containsKey(it), it) }
        }

    @Test
    fun recordEntriesSendsThePeriodAndTheShiftOnlyOnShifts() =
        runTest {
            val staff =
                gateway {
                    json("""{"items":[${entry("2026-11-27")},${entry("2026-11-28")}]}""", HttpStatusCode.Created)
                }
            val from = LocalDate.of(2026, 11, 27)
            assertEquals(2, staff.recordEntries(EMPLOYEE, from, from.plusDays(1), EntryKind.SHIFT, SHIFT))
            staff.recordEntries(EMPLOYEE, from, from, EntryKind.DAY_OFF, null)
            assertEquals("/api/v1/schedule/entries", requests[0].url.encodedPath)
            assertEquals<Map<String, JsonElement>>(
                mapOf(
                    "employeeId" to JsonPrimitive(EMPLOYEE),
                    "from" to JsonPrimitive("2026-11-27"),
                    "to" to JsonPrimitive("2026-11-28"),
                    "kind" to JsonPrimitive("SHIFT"),
                    "shiftId" to JsonPrimitive(SHIFT),
                ),
                body(0),
            )
            assertEquals(JsonPrimitive("DAY_OFF"), body(1)["kind"])
            assertFalse(body(1).containsKey("shiftId"), "folga não leva turno")
        }

    @Test
    fun refusalsSurfaceTyped() =
        runTest {
            val staff =
                gateway {
                    json("""{"code":"SHIFT_NAME_ALREADY_IN_USE","detail":"detalhe"}""", HttpStatusCode.Conflict)
                }
            val error =
                assertFailsWith<ApiError.Problem> {
                    staff.createShift(DEPT_RECEPTION, "Manhã", LocalTime.of(7, 0), LocalTime.of(15, 0))
                }
            assertEquals(409, error.status)
            assertEquals("SHIFT_NAME_ALREADY_IN_USE", error.code)
        }
}
