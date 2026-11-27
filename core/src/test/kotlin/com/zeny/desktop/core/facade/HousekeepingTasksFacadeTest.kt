package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.types.BusinessDate
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val TASK = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
private const val TASK_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b02"
private const val TASK_3 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b03"
private const val ROOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b11"
private const val AREA = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b12"
private const val TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b21"
private const val TYPE_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b22"
private const val EMPLOYEE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b31"
private const val NOTES = "Notas SIGILO do pedido"

/** As tarefas de governança, os tipos de limpeza e as áreas contra o `MockEngine`; só dados fictícios. */
class HousekeepingTasksFacadeTest {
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

    private val day = BusinessDate(LocalDate.of(2026, 11, 27))

    @Suppress("LongParameterList") // os campos da tarefa que os testes variam
    private fun task(
        id: String = TASK,
        room: String? = ROOM,
        area: String? = null,
        status: String = "ASSIGNED",
        arrival: Boolean = true,
        notes: String? = NOTES,
    ) = """{"id":"$id","date":"2026-11-27","roomId":${room.quoted()},"areaId":${area.quoted()},
        "cleaningTypeId":"$TYPE","status":"$status","source":"CHECKOUT","priority":4,"credits":3,
        "arrivalExpected":$arrival,"assignedEmployeeId":"$EMPLOYEE","assignmentPosition":2,
        "notes":${notes.quoted()},"refusalReason":"DO_NOT_DISTURB","hasConflict":true,
        "rejectedItems":[],"createdAt":"2026-11-27T09:00:00Z","updatedAt":"2026-11-27T10:00:00Z",
        "startedAt":"2026-11-27T10:00:00Z","finishedAt":null,"workedSeconds":120}"""

    private fun String?.quoted() = this?.let { "\"$it\"" } ?: "null"

    private fun cleaningType(
        id: String,
        name: String,
        key: String?,
        active: Boolean,
    ) = """{"id":"$id","code":"C-$name","name":"$name","key":${key.quoted()},"active":$active,
        "defaultPriority":3,"requiresInspection":false,"credits":[],"missingCreditRoomTypeIds":[],
        "createdAt":"2026-11-01T00:00:00Z","updatedAt":"2026-11-01T00:00:00Z"}"""

    private fun area(
        id: String,
        name: String,
        active: Boolean,
    ) = """{"id":"$id","kind":"LOBBY","name":"$name","active":$active,"description":null,
        "createdAt":"2026-11-01T00:00:00Z","updatedAt":"2026-11-01T00:00:00Z"}"""

    @Test
    fun tasksOfReadsEveryPageInServerOrder() =
        runTest {
            core { request ->
                if (request.url.parameters["cursor"] == null) {
                    json("""{"items":[${task(TASK_3)},${task(TASK, arrival = false)}],"nextCursor":"c2"}""")
                } else {
                    json("""{"items":[${task(TASK_2, room = null, area = AREA, notes = null)}],"nextCursor":null}""")
                }
            }.use { core ->
                val first = core.housekeeping.tasksOf(day, null, 50)
                val second = core.housekeeping.tasksOf(day, first.nextCursor, 50)

                assertEquals(listOf(TASK_3, TASK), first.items.map { it.id })
                assertEquals("c2", first.nextCursor)
                assertEquals(listOf(TASK_2), second.items.map { it.id })
                assertNull(second.nextCursor)
                requests.forEach {
                    assertEquals(HttpMethod.Get, it.method)
                    assertEquals("/api/v1/housekeeping-tasks", it.url.encodedPath)
                    assertEquals("2026-11-27", it.url.parameters["date"])
                    assertEquals("50", it.url.parameters["limit"])
                }
                assertEquals("c2", requests[1].url.parameters["cursor"])
                val row = first.items.first()
                assertEquals(day, row.date)
                assertEquals(ROOM, row.roomId)
                assertNull(row.areaId)
                assertEquals(TYPE, row.cleaningTypeId)
                assertEquals("ASSIGNED", row.status)
                assertEquals("CHECKOUT", row.source)
                assertEquals(4, row.priority)
                assertEquals(3, row.credits)
                assertTrue(row.arrivalExpected)
                assertEquals(EMPLOYEE, row.assignedEmployeeId)
                assertEquals(2, row.assignmentPosition)
                assertEquals(NOTES, row.notes)
                assertEquals("DO_NOT_DISTURB", row.refusalReason)
                assertTrue(row.hasConflict)
                assertEquals(Instant.parse("2026-11-27T09:00:00Z"), row.createdAt)
                assertEquals(Instant.parse("2026-11-27T10:00:00Z"), row.startedAt)
                assertNull(row.finishedAt)
                assertNull(row.version, "a lista não tem versão por item")
                val inArea = second.items.single()
                assertNull(inArea.roomId)
                assertEquals(AREA, inArea.areaId)
                assertNull(inArea.notes)
            }
        }

    @Test
    fun taskReadsOneWithItsVersion() =
        runTest {
            core { json(task(status = "IN_PROGRESS"), HttpStatusCode.OK, HttpHeaders.ETag to "\"7\"") }.use { core ->
                val read = core.housekeeping.task(TASK)

                assertEquals(TASK, read.id)
                assertEquals("IN_PROGRESS", read.status)
                assertEquals(7L, read.version)
                assertEquals("/api/v1/housekeeping-tasks/$TASK", requests.single().url.encodedPath)
            }
            listOf<String?>(null, "W/\"7\"", "\"sete\"").forEach { etag ->
                core {
                    if (etag == null) json(task()) else json(task(), HttpStatusCode.OK, HttpHeaders.ETag to etag)
                }.use { core -> assertFailsWith<ApiError.IncompatibleResponse> { core.housekeeping.task(TASK) } }
            }
            core {
                json("""{"code":"HOUSEKEEPING_TASK_NOT_FOUND","detail":"detalhe"}""", HttpStatusCode.NotFound)
            }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.housekeeping.task(TASK) }
                assertEquals(404, error.status)
                assertEquals("HOUSEKEEPING_TASK_NOT_FOUND", error.code)
                assertEquals("A tarefa de governança não foi encontrada.", error.userMessage)
            }
            requests.clear()
            core { error("não deveria chamar o servidor") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.housekeeping.task("tarefa-1") }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun cleaningTypesAndAreasReadEveryPage() =
        runTest {
            core { request ->
                val second = request.url.parameters["cursor"] == "c2"
                when (request.url.encodedPath) {
                    "/api/v1/cleaning-types" -> {
                        if (second) {
                            json("""{"items":[${cleaningType(TYPE_2, "Retoque", null, false)}],"nextCursor":""}""")
                        } else {
                            json(
                                """{"items":[${cleaningType(TYPE, "Saída", "CHECKOUT_CLEANING", true)}],
                                "nextCursor":"c2"}""",
                            )
                        }
                    }

                    "/api/v1/areas" -> {
                        if (second) {
                            json("""{"items":[${area(AREA, "Piscina", false)}]}""")
                        } else {
                            json("""{"items":[${area(ROOM, "Lobby", true)}],"nextCursor":"c2"}""")
                        }
                    }

                    else -> {
                        error("rota inesperada")
                    }
                }
            }.use { core ->
                assertEquals(
                    listOf(
                        CleaningType(TYPE, "Saída", "CHECKOUT_CLEANING", true),
                        CleaningType(TYPE_2, "Retoque", null, false),
                    ),
                    core.housekeeping.cleaningTypes(),
                )
                assertEquals(
                    listOf(CommonArea(ROOM, "Lobby", true), CommonArea(AREA, "Piscina", false)),
                    core.housekeeping.areas(),
                )
            }
            assertEquals(4, requests.size)
            requests.forEach {
                assertNull(it.url.parameters["active"], "lê todos; a tela escolhe")
                assertEquals("200", it.url.parameters["limit"])
            }
        }

    @Test
    fun taskToStringHidesTheNotes() {
        val task =
            HousekeepingTask(
                id = TASK,
                date = day,
                roomId = ROOM,
                areaId = null,
                cleaningTypeId = TYPE,
                status = "PENDING",
                source = "AD_HOC",
                priority = 3,
                credits = 1,
                arrivalExpected = false,
                assignedEmployeeId = null,
                assignmentPosition = null,
                notes = NOTES,
                refusalReason = null,
                hasConflict = false,
                createdAt = Instant.parse("2026-11-27T09:00:00Z"),
                startedAt = null,
                finishedAt = null,
                version = 2,
            )

        assertFalse("SIGILO" in task.toString(), task.toString())
        assertTrue(TASK in task.toString())
    }
}
