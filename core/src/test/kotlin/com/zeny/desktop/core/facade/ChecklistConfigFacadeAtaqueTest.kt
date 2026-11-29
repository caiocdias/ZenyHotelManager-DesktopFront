package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistRoutineResponse
import com.zeny.desktop.sdk.model.ChecklistSectionDto
import com.zeny.desktop.sdk.model.ChecklistTemplateResponse
import com.zeny.desktop.sdk.model.ItemConditionDto
import de.quati.kotlin.util.Option
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private const val TEMPLATE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c21"
private const val ROUTINE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c51"
private const val DEPARTMENT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c61"
private const val STAMP = "2026-11-12T10:00:00Z"

/** Ataque da M7 E08 à fachada: o `412` em cada escrita com `If-Match`, ADR 0014 em itens sem valor e na diária. */
class ChecklistConfigFacadeAtaqueTest {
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

    private val template =
        """{"active":true,"applicability":[],"context":"HOUSEKEEPING","createdAt":"$STAMP",
        "hasUnpublishedChanges":true,"id":"$TEMPLATE","name":"Saída","publishedVersion":null,
        "sections":[],"updatedAt":"$STAMP"}"""

    private val routine =
        """{"active":true,"createdAt":"$STAMP","departmentId":"$DEPARTMENT","dueAt":"06:00",
        "frequency":"DAILY","id":"$ROUTINE","location":null,"name":"Rotina","templateId":"$TEMPLATE",
        "updatedAt":"$STAMP","version":1,"weekdays":[]}"""

    private fun itemOf(
        key: String,
        unit: Option<String?>,
        visibleWhen: Option<ItemConditionDto?>,
        type: ChecklistItemDto.Type = ChecklistItemDto.Type.QUANTITY,
    ) = ChecklistItemDto(emptyList(), key, "Rótulo", emptyList(), false, type, unit, visibleWhen)

    private fun input(vararg items: ChecklistItemDto) =
        ChecklistTemplateInput(
            "Saída",
            ChecklistTemplateResponse.Context.HOUSEKEEPING,
            listOf(ChecklistSectionDto(items.toList(), "S")),
            emptyList(),
        )

    private fun routineInput() =
        ChecklistRoutineInput(
            "Rotina",
            TEMPLATE,
            DEPARTMENT,
            ChecklistRoutineResponse.Frequency.DAILY,
            emptyList(),
            "06:00",
            null,
        )

    @Test
    fun publishPreconditionFailedIsTyped() =
        runTest {
            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> { core.checklistConfig.publishTemplate(TEMPLATE, "\"1\"") }
            }
            assertEquals("\"1\"", requests.single().headers[HttpHeaders.IfMatch])
        }

    @Test
    fun updateTemplateAndRoutinePreconditionFailedAreTyped() =
        runTest {
            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> {
                    core.checklistConfig.updateTemplate(TEMPLATE, "\"1\"", input())
                }
                assertFailsWith<ApiError.PreconditionFailed> {
                    core.checklistConfig.updateRoutine(ROUTINE, "\"1\"", routineInput())
                }
            }
            assertEquals(2, requests.size)
            assertNull(requests.first().headers["Idempotency-Key"])
            assertNull(requests.last().headers["Idempotency-Key"])
        }

    @Test
    fun updateSendsNullForAbsentOrBlankUnitAndAbsentCondition() =
        runTest {
            core { json(template, HttpStatusCode.OK, HttpHeaders.ETag to "\"7\"") }.use { core ->
                core.checklistConfig.updateTemplate(
                    TEMPLATE,
                    "\"3\"",
                    input(
                        itemOf("a", Option.Undefined, Option.Undefined),
                        itemOf("b", Option.Some("   "), Option.Some(null)),
                        itemOf("c", Option.Some(""), Option.Undefined),
                    ),
                )
            }
            val items =
                Json
                    .parseToJsonElement(bodies.last())
                    .jsonObject
                    .getValue("sections")
                    .jsonArray
                    .single()
                    .jsonObject
                    .getValue("items")
                    .jsonArray
                    .map { it.jsonObject }
            assertEquals(3, items.size)
            items.forEach {
                assertEquals(JsonNull, it["unit"], "ADR 0014: unit vai null, nunca \"\" nem ausente")
                assertEquals(JsonNull, it["visibleWhen"], "ADR 0014: visibleWhen vai null explícito")
                assertEquals(JsonArray(emptyList()), it["actions"])
                assertEquals(JsonArray(emptyList()), it["options"])
            }
        }

    @Test
    fun updateRoutineDailyWithoutLocationSendsEmptyWeekdaysAndNullLocation() =
        runTest {
            core { json(routine, HttpStatusCode.OK, HttpHeaders.ETag to "\"7\"") }.use { core ->
                core.checklistConfig.updateRoutine(ROUTINE, "\"3\"", routineInput())
            }
            val body = Json.parseToJsonElement(bodies.last()).jsonObject
            assertEquals(JsonArray(emptyList()), body["weekdays"])
            assertEquals(JsonNull, body["location"])
        }
}
