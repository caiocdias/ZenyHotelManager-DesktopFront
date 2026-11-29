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
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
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
import kotlin.test.assertFalse
import kotlin.test.assertIs

private const val DEPARTMENT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val SHIFT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e11"
private const val EMPLOYEE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e21"
private const val PATTERN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e31"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e41"
private const val STAMP = "2026-11-12T10:00:00Z"

/** O ataque à fachada de pessoal: `412` e `403` nas escritas, dado pessoal fora dos erros e horários sem segundos. */
class StaffConfigFacadeAtaqueTest {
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

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    private val shift =
        """{"createdAt":"$STAMP","crossesMidnight":false,"departmentId":"$DEPARTMENT","end":"08:00","id":"$SHIFT",
        "name":"Manhã","start":"08:00","updatedAt":"$STAMP"}"""

    private suspend fun ZenyCore.everyUpdate(): List<suspend () -> Unit> =
        listOf(
            { staffConfig.updateDepartment(DEPARTMENT, "\"1\"", "Portaria").let { } },
            {
                staffConfig
                    .updateShift(SHIFT, "\"1\"", ShiftUpdateInput("M", LocalTime.of(6, 0), LocalTime.of(14, 0)))
                    .let { }
            },
            {
                staffConfig
                    .updateEmployee(EMPLOYEE, "\"1\"", EmployeeInput(DEPARTMENT, "Ana", "G", null, null, USER))
                    .let { }
            },
            {
                staffConfig
                    .updateSchedulePattern(
                        PATTERN,
                        "\"1\"",
                        SchedulePatternUpdateInput(
                            PatternKind.FIXED,
                            SHIFT,
                            LocalDate.of(2026, 12, 1),
                            null,
                            emptySet(),
                        ),
                    ).let { }
            },
        )

    @Test
    fun preconditionFailedOnEveryPutIsTypedAndSentOnlyOnce() =
        runTest {
            val stale = """{"detail":"versão antiga","status":412}"""
            core { json(stale, HttpStatusCode.PreconditionFailed) }.use { core ->
                core.everyUpdate().forEachIndexed { index, call ->
                    val before = requests.size
                    assertFailsWith<ApiError.PreconditionFailed>("PUT $index") { call() }
                    assertEquals(1, requests.size - before, "o 412 não é repetido sozinho (PUT $index)")
                }
            }
        }

    @Test
    fun forbiddenOnEveryWriteShowsAPortugueseMessageWithoutRetry() =
        runTest {
            core { json("""{"code":"FORBIDDEN","status":403}""", HttpStatusCode.Forbidden) }.use { core ->
                val calls =
                    core.everyUpdate() +
                        listOf<suspend () -> Unit>(
                            { core.staffConfig.createDepartment("X").let { } },
                            { core.staffConfig.deactivateEmployee(EMPLOYEE).let { } },
                            { core.staffConfig.reactivateEmployee(EMPLOYEE).let { } },
                            { core.staffConfig.deactivateSchedulePattern(PATTERN).let { } },
                            {
                                core.staffConfig
                                    .generateSchedule(
                                        GenerateInput(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2), null, null),
                                    ).let { }
                            },
                            {
                                core.staffConfig
                                    .recordEntries(
                                        RecordEntriesInput(
                                            EMPLOYEE,
                                            ScheduleKind.DAY_OFF,
                                            null,
                                            LocalDate.of(2026, 12, 1),
                                            null,
                                            null,
                                        ),
                                    ).let { }
                            },
                        )
                calls.forEachIndexed { index, call ->
                    val before = requests.size
                    val failure = assertFailsWith<ApiError.Problem>("escrita $index") { call() }
                    assertEquals(403, failure.status)
                    assertFalse(failure.userMessage.isBlank(), "escrita $index")
                    assertFalse(failure.userMessage.contains("FORBIDDEN"), failure.userMessage)
                    assertEquals(1, requests.size - before, "escrita $index")
                }
            }
        }

    @Test
    fun personalDataNeverLeaksIntoTheErrorsTheFacadeThrows() =
        runTest {
            core { json("""{"code":"UNKNOWN_USER","status":422}""", HttpStatusCode.UnprocessableEntity) }.use { core ->
                val input =
                    EmployeeInput(DEPARTMENT, "Maria Segredo", "Gerente", "maria@segredo.test", "+55 11 90000", USER)
                val failure = assertFailsWith<ApiError> { core.staffConfig.createEmployee(input) }
                val note = "nota sigilosa"
                val failure2 =
                    assertFailsWith<ApiError> {
                        core.staffConfig.recordEntries(
                            RecordEntriesInput(
                                EMPLOYEE,
                                ScheduleKind.ABSENCE,
                                null,
                                LocalDate.of(2026, 12, 1),
                                null,
                                note,
                            ),
                        )
                    }
                listOf(failure, failure2).forEach { error ->
                    val text = error.toString() + error.message + error.userMessage + error.cause
                    listOf("Maria Segredo", "maria@segredo.test", "+55 11 90000", note).forEach {
                        assertFalse(text.contains(it), "$it em $text")
                    }
                }
                assertIs<ApiError.Problem>(failure)
            }
        }

    @Test
    fun shiftTimesGoAsHourAndMinuteEvenWithSecondsOrEqualEnds() =
        runTest {
            core { json(shift, HttpStatusCode.OK, io.ktor.http.HttpHeaders.ETag to "\"2\"") }.use { core ->
                core.staffConfig.createShift(
                    ShiftInput(DEPARTMENT, "Meia-noite", LocalTime.of(0, 0, 59), LocalTime.of(23, 59, 59, 999_000_000)),
                )
                assertEquals("00:00", lastBody().getValue("start").jsonPrimitive.content)
                assertEquals("23:59", lastBody().getValue("end").jsonPrimitive.content)
                core.staffConfig.updateShift(
                    SHIFT,
                    "\"1\"",
                    ShiftUpdateInput("Igual", LocalTime.of(8, 0), LocalTime.of(8, 0)),
                )
                assertEquals("08:00", lastBody().getValue("start").jsonPrimitive.content)
                assertEquals("08:00", lastBody().getValue("end").jsonPrimitive.content)
            }
        }

    @Test
    fun fixedPatternSendsEveryChosenWeekdayByItsContractName() =
        runTest {
            val pattern =
                """{"active":true,"createdAt":"$STAMP","employeeId":"$EMPLOYEE","endsOn":null,"id":"$PATTERN",
                "kind":"FIXED","shiftId":"$SHIFT","startsOn":"2026-12-01","updatedAt":"$STAMP",
                "weekdays":["MONDAY"]}"""
            core { json(pattern, HttpStatusCode.OK, io.ktor.http.HttpHeaders.ETag to "\"2\"") }.use { core ->
                core.staffConfig.createSchedulePattern(
                    SchedulePatternInput(
                        EMPLOYEE,
                        PatternKind.FIXED,
                        SHIFT,
                        LocalDate.of(2026, 12, 1),
                        LocalDate.of(2026, 12, 31),
                        DayOfWeek.entries.toSet(),
                    ),
                )
                val sent =
                    lastBody()
                        .getValue("weekdays")
                        .let { Json.decodeFromString<List<String>>(it.toString()) }
                assertEquals(DayOfWeek.entries.map { it.name }.toSet(), sent.toSet())
                assertEquals(7, sent.size)
                assertEquals("2026-12-31", lastBody().getValue("endsOn").jsonPrimitive.content)
            }
        }
}
