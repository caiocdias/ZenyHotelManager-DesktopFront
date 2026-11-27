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
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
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
private const val EMPLOYEE_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b32"
private const val PLAN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b41"
private const val PLAN_PATH = "/api/v1/assignment-plans/2026-11-27"
private const val NOTES = "Notas SIGILO do pedido"

/** As tarefas de governança, os tipos de limpeza, as áreas e o plano do dia contra o `MockEngine`; dados fictícios. */
@Suppress("LargeClass") // uma regra por operação das tarefas e do plano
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

    private suspend fun bodyOf(request: HttpRequestData): JsonObject =
        Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject

    @Test
    fun requestSendsExactlyOneLocationAndExplicitDate() =
        runTest {
            core { json(task(status = "PENDING"), HttpStatusCode.Created, HttpHeaders.ETag to "\"1\"") }.use { core ->
                val created = core.housekeeping.request(TaskRequest(TYPE, ROOM, null, day, "  $NOTES  "))
                core.housekeeping.request(TaskRequest(TYPE, null, AREA, day, "   "))

                assertEquals(TASK, created.id)
                assertEquals(1L, created.version)
                requests.forEach {
                    assertEquals(HttpMethod.Post, it.method)
                    assertEquals("/api/v1/housekeeping-tasks", it.url.encodedPath)
                    assertNull(it.headers["Idempotency-Key"], "o contrato da avulsa não tem Idempotency-Key")
                }
                val inRoom = bodyOf(requests[0])
                assertEquals(setOf("cleaningTypeId", "roomId", "date", "notes"), inRoom.keys)
                assertEquals(TYPE, inRoom.getValue("cleaningTypeId").jsonPrimitive.content)
                assertEquals(ROOM, inRoom.getValue("roomId").jsonPrimitive.content)
                assertEquals("2026-11-27", inRoom.getValue("date").jsonPrimitive.content)
                assertEquals(NOTES, inRoom.getValue("notes").jsonPrimitive.content, "as notas vão aparadas")
                val inArea = bodyOf(requests[1])
                assertEquals(setOf("cleaningTypeId", "areaId", "date"), inArea.keys, "notas vazias ficam ausentes")
                assertEquals(AREA, inArea.getValue("areaId").jsonPrimitive.content)
            }
        }

    @Test
    fun requestRefusalsAreTyped() =
        runTest {
            val refusals =
                mapOf(
                    "HOUSEKEEPING_TASK_ALREADY_EXISTS" to
                        (409 to "Já existe uma tarefa igual para este local e esta data."),
                    "HOUSEKEEPING_TASK_DATE_INVALID" to (422 to "A data da tarefa está fora do período permitido."),
                    "HOUSEKEEPING_TASK_LOCATION_INACTIVE" to (422 to "O local da tarefa está desativado."),
                    "CLEANING_TYPE_INACTIVE" to (422 to "O tipo de limpeza está desativado."),
                )
            refusals.forEach { (code, expected) ->
                val (status, message) = expected
                core {
                    json("""{"code":"$code","detail":"detalhe"}""", HttpStatusCode.fromValue(status))
                }.use { core ->
                    val error =
                        assertFailsWith<ApiError.Problem> {
                            core.housekeeping.request(TaskRequest(TYPE, ROOM, null, day, null))
                        }
                    assertEquals(status, error.status)
                    assertEquals(code, error.code)
                    assertEquals(message, error.userMessage)
                }
            }
        }

    @Test
    fun requestRefusesLocallyBeforeTheNetwork() =
        runTest {
            core { error("não deveria chamar o servidor") }.use { core ->
                val longNotes = "SIGILO" + "x".repeat(495)
                listOf(
                    TaskRequest(TYPE, ROOM, AREA, day, null),
                    TaskRequest(TYPE, null, null, day, null),
                    TaskRequest(TYPE, ROOM, null, day, longNotes),
                    TaskRequest("tipo-SIGILO", ROOM, null, day, null),
                    TaskRequest(TYPE, "uh-SIGILO", null, day, null),
                ).forEach { input ->
                    val error = assertFailsWith<LocalValidationException> { core.housekeeping.request(input) }
                    assertFalse("SIGILO" in error.message.orEmpty(), error.message)
                }
            }
            assertTrue(requests.isEmpty())
            val notes500 = "  " + "x".repeat(500) + "  "
            core { json(task(), HttpStatusCode.Created, HttpHeaders.ETag to "\"1\"") }.use { core ->
                core.housekeeping.request(TaskRequest(TYPE, ROOM, null, day, notes500))
            }
            assertEquals(1, requests.size, "500 caracteres depois de aparar cabem")
        }

    @Test
    fun taskRequestToStringHidesTheNotes() {
        val input = TaskRequest(TYPE, ROOM, null, day, NOTES)

        assertFalse("SIGILO" in input.toString(), input.toString())
        assertTrue(TYPE in input.toString())
    }

    private fun planJson(status: String = "DRAFT") =
        """{"id":"$PLAN","date":"2026-11-27","status":"$status","items":[
        {"taskId":"$TASK","employeeId":"$EMPLOYEE","position":1},{"taskId":"$TASK_2","employeeId":"$EMPLOYEE","position":2}],
        "unassigned":["$TASK_3"]}"""

    @Test
    fun planReadsWithItsEtagAndMissingIsTyped() =
        runTest {
            core { json(planJson(), HttpStatusCode.OK, HttpHeaders.ETag to "\"4\"") }.use { core ->
                val plan = assertNotNull(core.housekeepingPlan.plan(day))

                assertEquals(PLAN, plan.id)
                assertEquals(day, plan.date)
                assertEquals("DRAFT", plan.status)
                assertEquals(listOf(PlanItem(TASK, EMPLOYEE, 1), PlanItem(TASK_2, EMPLOYEE, 2)), plan.items)
                assertEquals(listOf(TASK_3), plan.unassigned)
                assertEquals(4L, plan.version)
                assertEquals(HttpMethod.Get, requests.single().method)
                assertEquals(PLAN_PATH, requests.single().url.encodedPath)
            }
            core { problem(HttpStatusCode.NotFound, "ASSIGNMENT_PLAN_NOT_FOUND") }.use { core ->
                assertNull(core.housekeepingPlan.plan(day), "sem plano não é erro")
            }
            core { problem(HttpStatusCode.UnprocessableEntity, "ASSIGNMENT_PLAN_DATE_INVALID") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.housekeepingPlan.plan(day) }
                assertEquals("ASSIGNMENT_PLAN_DATE_INVALID", error.code)
            }
            core { json(planJson()) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse>("sem a versão") { core.housekeepingPlan.plan(day) }
            }
        }

    @Test
    fun suggestSendsIfMatchOnlyWithAnExistingPlan() =
        runTest {
            core { json(planJson(), HttpStatusCode.OK, HttpHeaders.ETag to "\"5\"") }.use { core ->
                val created = core.housekeepingPlan.suggest(day, null)
                core.housekeepingPlan.suggest(day, 4)

                assertEquals(5L, created.version)
                requests.forEach {
                    assertEquals(HttpMethod.Post, it.method)
                    assertEquals("$PLAN_PATH/suggest", it.url.encodedPath)
                    assertEquals(emptySet(), bodyOf(it).keys, "sem employeeIds: todas as escaladas")
                }
                assertNull(requests[0].headers[HttpHeaders.IfMatch], "sem plano, sem If-Match")
                assertEquals("\"4\"", requests[1].headers[HttpHeaders.IfMatch])
            }
        }

    @Test
    fun adjustSendsOnlyTheChange() =
        runTest {
            core { json(planJson(), HttpStatusCode.OK, HttpHeaders.ETag to "\"6\"") }.use { core ->
                val adjusted = core.housekeepingPlan.adjust(day, 5, PlanChange.Move(TASK, EMPLOYEE_2, 2))
                core.housekeepingPlan.adjust(day, 6, PlanChange.Move(TASK_2, null, 3))
                core.housekeepingPlan.adjust(day, 7, PlanChange.Remove(TASK_3))

                assertEquals(6L, adjusted.version)
                requests.forEach {
                    assertEquals(HttpMethod.Patch, it.method)
                    assertEquals(PLAN_PATH, it.url.encodedPath)
                }
                assertEquals(listOf("\"5\"", "\"6\"", "\"7\""), requests.map { it.headers[HttpHeaders.IfMatch] })
                val move = bodyOf(requests[0])
                assertEquals(setOf("items"), move.keys)
                val moved =
                    move
                        .getValue("items")
                        .jsonArray
                        .single()
                        .jsonObject
                assertEquals(setOf("taskId", "employeeId", "position"), moved.keys)
                assertEquals(TASK, moved.getValue("taskId").jsonPrimitive.content)
                assertEquals(EMPLOYEE_2, moved.getValue("employeeId").jsonPrimitive.content)
                assertEquals(2, moved.getValue("position").jsonPrimitive.int)
                val unassigned =
                    bodyOf(requests[1])
                        .getValue("items")
                        .jsonArray
                        .single()
                        .jsonObject
                assertEquals(setOf("taskId", "employeeId", "position"), unassigned.keys, "o nulo vai explícito")
                assertEquals(JsonNull, unassigned.getValue("employeeId"))
                assertEquals(3, unassigned.getValue("position").jsonPrimitive.int)
                val remove = bodyOf(requests[2])
                assertEquals(setOf("remove"), remove.keys)
                assertEquals(
                    TASK_3,
                    remove
                        .getValue("remove")
                        .jsonArray
                        .single()
                        .jsonPrimitive.content,
                )
            }
            requests.clear()
            core { error("não deveria chamar o servidor") }.use { core ->
                listOf(
                    PlanChange.Move(TASK, EMPLOYEE, 0),
                    PlanChange.Move(TASK, EMPLOYEE, 1001),
                    PlanChange.Move("tarefa-SIGILO", EMPLOYEE, 1),
                    PlanChange.Move(TASK, "camareira-SIGILO", 1),
                    PlanChange.Remove("tarefa-SIGILO"),
                ).forEach { change ->
                    val error =
                        assertFailsWith<LocalValidationException> { core.housekeepingPlan.adjust(day, 1, change) }
                    assertFalse("SIGILO" in error.message.orEmpty(), error.message)
                }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun publishSendsIfMatchAndReadsThePublication() =
        runTest {
            val publication =
                """{"id":"$PLAN","date":"2026-11-27","status":"PUBLISHED","version":9,"notified":1,
                "notNotified":[{"employeeId":"$EMPLOYEE_2","reason":"NO_USER"}]}"""
            core { json(publication, HttpStatusCode.OK, HttpHeaders.ETag to "\"9\"") }.use { core ->
                val published = core.housekeepingPlan.publish(day, 8)

                assertEquals(
                    PlanPublication(PLAN, day, "PUBLISHED", 9, 1, listOf(NotNotified(EMPLOYEE_2, "NO_USER"))),
                    published,
                )
                val request = requests.single()
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("$PLAN_PATH/publish", request.url.encodedPath)
                assertEquals("\"8\"", request.headers[HttpHeaders.IfMatch])
            }
        }

    @Test
    fun staleVersionIsTyped() =
        runTest {
            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> { core.housekeepingPlan.suggest(day, 1) }
                assertFailsWith<ApiError.PreconditionFailed> {
                    core.housekeepingPlan.adjust(day, 1, PlanChange.Remove(TASK))
                }
                assertFailsWith<ApiError.PreconditionFailed> { core.housekeepingPlan.publish(day, 1) }
            }
            core { problem(HttpStatusCode.PreconditionRequired, "PRECONDITION_REQUIRED") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.housekeepingPlan.suggest(day, null) }
                assertEquals(428, error.status)
            }
        }

    @Test
    fun notAssignableExposesTheTaskIds() =
        runTest {
            val body =
                """{"code":"ASSIGNMENT_TASK_NOT_ASSIGNABLE","detail":"detalhe","errors":[
                {"field":"$TASK","code":"ASSIGNMENT_TASK_NOT_ASSIGNABLE","message":"já andou"},
                {"field":"$TASK_2","code":"ASSIGNMENT_TASK_NOT_ASSIGNABLE","message":"já andou"},
                {"field":"items[0]","code":"ASSIGNMENT_TASK_NOT_ASSIGNABLE","message":"fora de UUID"}]}"""
            core { json(body, HttpStatusCode.UnprocessableEntity) }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.housekeepingPlan.publish(day, 3) }

                assertEquals("Esta tarefa não pode ser atribuída no estado em que está.", error.userMessage)
                assertEquals(listOf(TASK, TASK_2), notAssignableTaskIds(error))
            }
            core { problem(HttpStatusCode.UnprocessableEntity, "ASSIGNMENT_EMPLOYEE_NOT_SCHEDULED") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.housekeepingPlan.publish(day, 3) }
                assertEquals(emptyList(), notAssignableTaskIds(error))
            }
            assertEquals(emptyList(), notAssignableTaskIds(ApiError.Network(IllegalStateException("rede"))))
        }
}
