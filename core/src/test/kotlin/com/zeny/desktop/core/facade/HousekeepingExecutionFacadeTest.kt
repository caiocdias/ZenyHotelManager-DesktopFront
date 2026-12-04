package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val TASK = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val ROOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c11"
private const val TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c21"
private const val EXECUTION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c31"
private const val INSPECTION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c41"
private const val INSPECTOR = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c51"
private const val BASE = "/api/v1/housekeeping-tasks/$TASK"

/** A execução e a inspeção das tarefas de governança contra o `MockEngine`; dados fictícios. */
@Suppress("LargeClass") // uma regra por ação da execução e da inspeção
class HousekeepingExecutionFacadeTest {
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
                bodies += String(request.body.toByteArray())
                handler(request)
            },
        )

    private fun action(
        status: String = "IN_PROGRESS",
        checklist: String? = EXECUTION,
        refusal: String? = null,
    ) = """{"id":"$TASK","date":"2026-11-27","roomId":"$ROOM","areaId":null,"cleaningTypeId":"$TYPE",
        "status":"$status","source":"CHECKOUT","priority":4,"credits":3,"arrivalExpected":false,
        "assignedEmployeeId":null,"assignmentPosition":null,"checklistExecutionId":${checklist.quoted()},
        "refusalReason":${refusal.quoted()},"hasConflict":false,"createdAt":"2026-11-27T09:00:00Z",
        "updatedAt":"2026-11-27T10:00:00Z","startedAt":"2026-11-27T10:00:00Z","finishedAt":null,"workedSeconds":0}"""

    private fun inspection(
        status: String = "IN_PROGRESS",
        result: String? = null,
        rejected: String = "[]",
        checklist: String? = EXECUTION,
    ) = """{"id":"$INSPECTION","taskId":"$TASK","roomId":"$ROOM","inspectorId":"$INSPECTOR","status":"$status",
        "result":${result.quoted()},"rejectedItems":$rejected,"checklistExecutionId":${checklist.quoted()},
        "startedAt":"2026-11-27T11:00:00Z","completedAt":null}"""

    private fun String?.quoted() = this?.let { "\"$it\"" } ?: "null"

    private fun MockRequestHandleScope.versioned(
        body: String,
        version: Long = 8,
    ) = json(body, HttpStatusCode.OK, HttpHeaders.ETag to "\"$version\"")

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    @Test
    fun actionsSendIfMatchAndReadTheNewVersion() =
        runTest {
            core { versioned(action()) }.use { core ->
                val facade = core.housekeepingExecution
                val calls =
                    listOf<Pair<String, suspend () -> HousekeepingTask>>(
                        "start" to { facade.start(TASK, 7) },
                        "pause" to { facade.pause(TASK, 7) },
                        "resume" to { facade.resume(TASK, 7) },
                        "retry" to { facade.retry(TASK, 7) },
                        "refuse" to { facade.refuse(TASK, 7, RefusalReason.DO_NOT_DISTURB) },
                        "complete" to { facade.complete(TASK, 7, TaskCompletion(null, null, null)) },
                    )
                for ((path, call) in calls) {
                    val task = call()
                    val request = requests.last()
                    assertEquals(HttpMethod.Post, request.method, path)
                    assertEquals("$BASE/$path", request.url.encodedPath, path)
                    assertEquals("\"7\"", request.headers[HttpHeaders.IfMatch], path)
                    assertEquals(8L, task.version, path)
                    assertEquals("IN_PROGRESS", task.status)
                    assertEquals(EXECUTION, task.checklistExecutionId)
                }
            }
        }

    @Test
    fun actionResponseHasNoNotes() =
        runTest {
            core { versioned(action()) }.use { core ->
                val task = core.housekeepingExecution.start(TASK, 1)
                assertNull(task.notes)
                assertTrue(task.rejectedItems.isEmpty())
            }
        }

    @Test
    fun missingOrWeakEtagIsIncompatible() =
        runTest {
            for (etag in listOf(null, "W/\"8\"", "\"oito\"")) {
                core {
                    if (etag == null) json(action()) else json(action(), HttpStatusCode.OK, HttpHeaders.ETag to etag)
                }.use { core ->
                    assertFailsWith<ApiError.IncompatibleResponse> { core.housekeepingExecution.pause(TASK, 1) }
                }
            }
        }

    @Test
    fun refuseSendsTheReason() =
        runTest {
            core { versioned(action("REFUSED", refusal = "GUEST_REFUSED")) }.use { core ->
                val task = core.housekeepingExecution.refuse(TASK, 3, RefusalReason.GUEST_REFUSED)
                assertEquals("GUEST_REFUSED", lastBody()["reason"]?.jsonPrimitive?.content)
                assertEquals("GUEST_REFUSED", task.refusalReason)
            }
        }

    @Test
    fun completeSendsOnlyWhatIsSet() =
        runTest {
            core { versioned(action("AWAITING_INSPECTION")) }.use { core ->
                val facade = core.housekeepingExecution
                facade.complete(TASK, 1, TaskCompletion(null, null, null))
                assertEquals(emptySet(), lastBody().keys)

                val answers =
                    listOf(
                        ChecklistAnswer("bed", check = ChecklistCheck.OK),
                        ChecklistAnswer("towels", quantity = BigDecimal("2")),
                    )
                facade.complete(TASK, 1, TaskCompletion(answers, FoundOccupancy.OCCUPIED, 2))
                val body = lastBody()
                assertEquals("OCCUPIED", body["foundOccupancy"]?.jsonPrimitive?.content)
                assertEquals("2", body["foundGuestCount"]?.jsonPrimitive?.content)
                val sent = body["answers"]!!.jsonArray
                assertEquals("bed", sent[0].jsonObject["itemKey"]?.jsonPrimitive?.content)
                assertEquals("OK", sent[0].jsonObject["check"]?.jsonPrimitive?.content)
                assertFalse("quantity" in sent[0].jsonObject)
                assertEquals(
                    2.0,
                    sent[1]
                        .jsonObject["quantity"]
                        ?.jsonPrimitive
                        ?.content
                        ?.toDouble(),
                )

                facade.complete(TASK, 1, TaskCompletion(null, FoundOccupancy.VACANT, null))
                assertEquals(setOf("foundOccupancy"), lastBody().keys)
            }
        }

    @Test
    fun completeRefusesBadGuestCountsBeforeTheNetwork() =
        runTest {
            core { versioned(action()) }.use { core ->
                val facade = core.housekeepingExecution
                for (count in listOf(0, 41)) {
                    val error =
                        assertFailsWith<LocalValidationException> {
                            facade.complete(TASK, 1, TaskCompletion(null, FoundOccupancy.OCCUPIED, count))
                        }
                    assertFalse(error.message.orEmpty().contains(count.toString()))
                }
                assertFailsWith<LocalValidationException> {
                    facade.complete(TASK, 1, TaskCompletion(null, FoundOccupancy.VACANT, 2))
                }
                assertFailsWith<LocalValidationException> {
                    facade.complete(TASK, 1, TaskCompletion(null, null, 2))
                }
                assertTrue(requests.isEmpty())
            }
        }

    @Test
    fun idOutsideUuidIsRefusedBeforeTheNetwork() =
        runTest {
            core { versioned(action()) }.use { core ->
                assertFailsWith<LocalValidationException> { core.housekeepingExecution.start("x", 1) }
                assertFailsWith<LocalValidationException> { core.housekeepingExecution.inspectRoom("x") }
                assertTrue(requests.isEmpty())
            }
        }

    @Test
    fun refusalsAreTyped() =
        runTest {
            var answer: MockRequestHandleScope.() -> HttpResponseData = { versioned(action()) }
            core { answer() }.use { core ->
                val facade = core.housekeepingExecution
                answer = { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }
                assertFailsWith<ApiError.PreconditionFailed> { facade.pause(TASK, 1) }

                answer = { problem(HttpStatusCode.Conflict, "HOUSEKEEPING_TASK_TRANSITION_NOT_ALLOWED") }
                val transition = assertFailsWith<ApiError.Problem> { facade.resume(TASK, 1) }
                assertEquals("HOUSEKEEPING_TASK_TRANSITION_NOT_ALLOWED", transition.code)

                answer = {
                    json(
                        """{"code":"CHECKLIST_REQUIRED_ITEMS_MISSING","detail":"d",
                        "missingItems":["bed","bathroom"]}""",
                        HttpStatusCode.UnprocessableEntity,
                    )
                }
                val missing =
                    assertFailsWith<ChecklistItemsMissing> {
                        facade.complete(TASK, 1, TaskCompletion(listOf(ChecklistAnswer("towels")), null, null))
                    }
                assertEquals(listOf("bed", "bathroom"), missing.keys)

                answer = {
                    json(
                        """{"code":"VALIDATION_FAILED","detail":"d",
                        "errors":[{"field":"answers[1].quantity","code":"OUT_OF_RANGE","message":"m"}]}""",
                        HttpStatusCode.BadRequest,
                    )
                }
                val sent = listOf(ChecklistAnswer("bed"), ChecklistAnswer("towels"))
                val rejected =
                    assertFailsWith<ChecklistAnswersRejected> {
                        facade.complete(TASK, 1, TaskCompletion(sent, null, null))
                    }
                assertEquals(setOf("towels"), rejected.byItemKey.keys)

                answer = {
                    json(
                        """{"code":"VALIDATION_FAILED","detail":"d",
                        "errors":[{"field":"foundOccupancy","code":"REQUIRED","message":"m"}]}""",
                        HttpStatusCode.BadRequest,
                    )
                }
                val occupancy =
                    assertFailsWith<ApiError.Problem> { facade.complete(TASK, 1, TaskCompletion(sent, null, null)) }
                assertEquals("foundOccupancy", occupancy.fieldErrors.single().field)
            }
        }

    @Test
    fun startInspectionReadsTheInspectionAndTheTask() =
        runTest {
            core {
                versioned("""{"inspection":${inspection()},"task":${action("AWAITING_INSPECTION")}}""", 9)
            }.use { core ->
                val outcome = core.housekeepingExecution.startInspection(TASK, 8)
                assertEquals("$BASE/inspection/start", requests.last().url.encodedPath)
                assertEquals("\"8\"", requests.last().headers[HttpHeaders.IfMatch])
                assertEquals(INSPECTION, outcome.inspection.id)
                assertEquals(EXECUTION, outcome.inspection.checklistExecutionId)
                assertEquals("IN_PROGRESS", outcome.inspection.status)
                assertEquals(9L, outcome.task.version)
                assertNull(outcome.roomChanged)
            }
        }

    @Test
    fun completeInspectionSendsTheResultAndOnlyTheRejectedItems() =
        runTest {
            var response = """{"inspection":${inspection("COMPLETED", "APPROVED")},"task":${action("DONE")}}"""
            core { versioned(response, 10) }.use { core ->
                val facade = core.housekeepingExecution
                facade.completeInspection(TASK, 9, InspectionCompletion(InspectionResult.APPROVED, null, listOf("bed")))
                assertEquals("$BASE/inspection/complete", requests.last().url.encodedPath)
                assertEquals(mapOf("result" to "APPROVED"), lastBody().mapValues { it.value.jsonPrimitive.content })

                response =
                    """{"inspection":${inspection("COMPLETED", "REJECTED", "[\"bed\"]")},
                    "task":${action("REJECTED")},"roomChanged":true}"""
                val answers = listOf(ChecklistAnswer("bed", check = ChecklistCheck.NOT_OK))
                val outcome =
                    facade.completeInspection(
                        TASK,
                        9,
                        InspectionCompletion(InspectionResult.REJECTED, answers, listOf("bed")),
                    )
                val body = lastBody()
                assertEquals("REJECTED", body["result"]?.jsonPrimitive?.content)
                assertEquals(listOf("bed"), body["rejectedItems"]!!.jsonArray.map { it.jsonPrimitive.content })
                assertEquals(1, body["answers"]!!.jsonArray.size)
                assertEquals("REJECTED", outcome.task.status)
                assertEquals(listOf("bed"), outcome.task.rejectedItems)
                assertEquals(listOf("bed"), outcome.inspection.rejectedItems)
                assertEquals(true, outcome.roomChanged)
            }
        }

    @Test
    fun rejectedItemKeyOutsideThePatternIsRefusedBeforeTheNetwork() =
        runTest {
            core { versioned(action()) }.use { core ->
                for (key in listOf("Bed", "", "a".repeat(41), "x y")) {
                    assertFailsWith<LocalValidationException> {
                        core.housekeepingExecution.completeInspection(
                            TASK,
                            1,
                            InspectionCompletion(InspectionResult.REJECTED, null, listOf(key)),
                        )
                    }
                }
                assertTrue(requests.isEmpty())
            }
        }

    @Test
    fun inspectionRefusalsAreTyped() =
        runTest {
            var code = "HOUSEKEEPING_INSPECTION_ALREADY_OPEN"
            core { problem(HttpStatusCode.Conflict, code) }.use { core ->
                val facade = core.housekeepingExecution
                assertEquals(code, assertFailsWith<ApiError.Problem> { facade.startInspection(TASK, 1) }.code)
                code = "HOUSEKEEPING_INSPECTION_NOT_STARTED"
                val completion = InspectionCompletion(InspectionResult.APPROVED, null, emptyList())
                assertEquals(
                    code,
                    assertFailsWith<ApiError.Problem> { facade.completeInspection(TASK, 1, completion) }.code,
                )
            }
        }

    @Test
    fun unknownInspectionStatusAndResultAreKeptAsText() =
        runTest {
            core {
                versioned("""{"inspection":${inspection("PAUSADA", "TALVEZ", checklist = null)},"task":${action()}}""")
            }.use { core ->
                val outcome = core.housekeepingExecution.startInspection(TASK, 1)
                assertEquals("PAUSADA", outcome.inspection.status)
                assertEquals("TALVEZ", outcome.inspection.result)
                assertNull(outcome.inspection.checklistExecutionId)
            }
        }

    @Test
    fun inspectRoomPostsTheRoom() =
        runTest {
            var answer: MockRequestHandleScope.() -> HttpResponseData = {
                json("""{"inspection":${inspection("COMPLETED", "APPROVED", checklist = null)}}""")
            }
            core { answer() }.use { core ->
                val inspection = core.housekeepingExecution.inspectRoom(ROOM)
                assertEquals("/api/v1/room-inspections", requests.last().url.encodedPath)
                assertEquals(ROOM, lastBody()["roomId"]?.jsonPrimitive?.content)
                assertEquals("APPROVED", inspection.result)

                for (code in listOf("HOUSEKEEPING_INSPECTION_USE_TASK", "HOUSEKEEPING_ROOM_NOT_CLEAN")) {
                    answer = { problem(HttpStatusCode.Conflict, code) }
                    val error = assertFailsWith<ApiError.Problem> { core.housekeepingExecution.inspectRoom(ROOM) }
                    assertEquals(code, error.code)
                }
            }
        }

    @Test
    fun completionsHideTheAnswersInToString() {
        val answers = listOf(ChecklistAnswer("bed", text = "SIGILO"))
        assertFalse("SIGILO" in TaskCompletion(answers, null, null).toString())
        assertFalse("SIGILO" in InspectionCompletion(InspectionResult.REJECTED, answers, listOf("bed")).toString())
    }
}
