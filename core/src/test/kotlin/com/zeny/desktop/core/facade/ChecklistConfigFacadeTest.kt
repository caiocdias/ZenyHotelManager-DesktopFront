package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.json
import com.zeny.desktop.sdk.model.ApplicabilityRuleDto
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistRoutineResponse
import com.zeny.desktop.sdk.model.ChecklistSectionDto
import com.zeny.desktop.sdk.model.ChecklistSubjectDto
import com.zeny.desktop.sdk.model.ChecklistTemplateResponse
import com.zeny.desktop.sdk.model.ChoiceOptionDto
import com.zeny.desktop.sdk.model.ItemActionDto
import com.zeny.desktop.sdk.model.ItemConditionDto
import de.quati.kotlin.util.Option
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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.DayOfWeek
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.uuid.Uuid

private const val TEMPLATE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c21"
private const val ROOM_TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c11"
private const val STOCK = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c31"
private const val VERSION = "\"7\""
private const val VERSION_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c41"
private const val STAMP = "2026-11-12T10:00:00Z"
private const val ROUTINE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c51"
private const val DEPARTMENT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c61"
private const val AREA = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c71"

/** A fachada dos modelos de checklist contra o `MockEngine`. */
class ChecklistConfigFacadeTest {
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

    private fun MockRequestHandleScope.versioned(body: String): HttpResponseData =
        json(body, HttpStatusCode.OK, HttpHeaders.ETag to VERSION)

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    private fun item(
        key: String,
        type: ChecklistItemDto.Type,
        required: Boolean = false,
        options: List<ChoiceOptionDto> = emptyList(),
        actions: List<ItemActionDto> = emptyList(),
        visibleWhen: ItemConditionDto? = null,
    ) = ChecklistItemDto(
        actions = actions,
        key = key,
        label = "Rótulo $key",
        options = options,
        required = required,
        type = type,
        unit = Option.Some(null),
        visibleWhen = Option.Some(visibleWhen),
    )

    private fun input(
        sections: List<ChecklistSectionDto>,
        applicability: List<ApplicabilityRuleDto> = emptyList(),
    ) = ChecklistTemplateInput("Saída", ChecklistTemplateResponse.Context.HOUSEKEEPING, sections, applicability)

    @Test
    fun createTemplateSendsAllFieldsExplicitly() =
        runTest {
            val sections =
                listOf(
                    ChecklistSectionDto(
                        listOf(
                            item("foto", ChecklistItemDto.Type.PHOTO, required = true),
                            item(
                                "cor",
                                ChecklistItemDto.Type.SINGLE_CHOICE,
                                options = listOf(ChoiceOptionDto("A", "a")),
                            ),
                        ),
                        "Quarto",
                    ),
                )
            core { versioned(template) }.use { core ->
                val created = core.checklistConfig.createTemplate(input(sections))
                assertEquals(VERSION, created.etag)
            }
            assertEquals(HttpMethod.Post, requests.single().method)
            assertNull(requests.single().headers["Idempotency-Key"])
            val body = lastBody()
            assertEquals(setOf("context", "name", "applicability", "sections"), body.keys)
            assertEquals("HOUSEKEEPING", body.getValue("context").jsonPrimitive.content)
            assertEquals(JsonArray(emptyList()), body.getValue("applicability"))
            val first =
                body
                    .getValue("sections")
                    .jsonArray[0]
                    .jsonObject
                    .getValue("items")
                    .jsonArray[0]
                    .jsonObject
            assertEquals(
                setOf("key", "label", "type", "required", "options", "actions", "unit", "visibleWhen"),
                first.keys,
            )
            assertEquals("true", first.getValue("required").jsonPrimitive.content)
            assertEquals(JsonArray(emptyList()), first.getValue("actions"))
            assertEquals(JsonNull, first.getValue("unit"))
            assertEquals(JsonNull, first.getValue("visibleWhen"))
        }

    @Test
    fun updateSendsIfMatch() =
        runTest {
            core { versioned(template) }.use { core ->
                assertEquals(VERSION, core.checklistConfig.template(TEMPLATE).etag)
                core.checklistConfig.updateTemplate(TEMPLATE, "\"3\"", input(emptyList()))
            }
            assertEquals(HttpMethod.Put, requests.last().method)
            assertEquals("\"3\"", requests.last().headers[HttpHeaders.IfMatch])
            assertEquals("/api/v1/checklist-templates/$TEMPLATE", requests.last().url.encodedPath)
            assertEquals(setOf("name", "sections", "applicability"), lastBody().keys)
        }

    @Test
    fun updateResendsReadApplicabilityActionsAndConditions() =
        runTest {
            val rule =
                ApplicabilityRuleDto(emptyList(), emptyList(), emptyList(), listOf(Uuid.parse(ROOM_TYPE)))
            val action =
                ItemActionDto(
                    stockItemId = Option.Some(Uuid.parse(STOCK)),
                    type = ItemActionDto.Type.CONSUME_STOCK,
                )
            val sections =
                listOf(
                    ChecklistSectionDto(
                        listOf(
                            item("a", ChecklistItemDto.Type.CHECK, actions = listOf(action)),
                            item("b", ChecklistItemDto.Type.TEXT, visibleWhen = ItemConditionDto("true", "a")),
                        ),
                        "S",
                    ),
                )
            core { versioned(template) }.use {
                it.checklistConfig.updateTemplate(TEMPLATE, "\"3\"", input(sections, listOf(rule)))
            }
            val body = lastBody()
            assertEquals(
                ROOM_TYPE,
                body
                    .getValue("applicability")
                    .jsonArray[0]
                    .jsonObject
                    .getValue("roomTypeIds")
                    .jsonArray[0]
                    .jsonPrimitive.content,
            )
            val items =
                body
                    .getValue(
                        "sections",
                    ).jsonArray[0]
                    .jsonObject
                    .getValue("items")
                    .jsonArray
                    .map { it.jsonObject }
            assertEquals(
                "CONSUME_STOCK",
                items[0]
                    .getValue("actions")
                    .jsonArray[0]
                    .jsonObject
                    .getValue("type")
                    .jsonPrimitive.content,
            )
            assertEquals(
                "a",
                items[1]
                    .getValue("visibleWhen")
                    .jsonObject
                    .getValue("itemKey")
                    .jsonPrimitive.content,
            )
        }

    @Test
    fun invalidIdOrEtagFailsBeforeTheNetwork() =
        runTest {
            core { versioned(template) }.use { core ->
                assertFailsWith<IllegalArgumentException> { core.checklistConfig.template("x") }
                assertFailsWith<IllegalArgumentException> {
                    core.checklistConfig.updateTemplate(TEMPLATE, " ", input(emptyList()))
                }
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun listReadsAllPagesWithoutFilters() =
        runTest {
            val summary =
                """{"active":false,"context":"OTHER","createdAt":"$STAMP","hasUnpublishedChanges":false,"id":"$TEMPLATE",
                "name":"N","publishedVersion":null,"updatedAt":"$STAMP","version":1}"""
            core { request ->
                if (request.url.parameters["cursor"] == null) {
                    json("""{"items":[$summary],"nextCursor":"c2"}""", HttpStatusCode.OK)
                } else {
                    json("""{"items":[$summary]}""", HttpStatusCode.OK)
                }
            }.use { assertEquals(2, it.checklistConfig.templates().size) }
            assertEquals(null, requests.first().url.parameters["context"])
            assertEquals(null, requests.first().url.parameters["active"])
        }

    @Test
    fun deactivateAndReactivateUseTheirPaths() =
        runTest {
            core { json(template, HttpStatusCode.OK) }.use {
                it.checklistConfig.deactivateTemplate(TEMPLATE)
                it.checklistConfig.reactivateTemplate(TEMPLATE)
            }
            assertEquals(
                listOf(
                    "/api/v1/checklist-templates/$TEMPLATE/deactivate",
                    "/api/v1/checklist-templates/$TEMPLATE/reactivate",
                ),
                requests.map { it.url.encodedPath },
            )
        }

    private val versionBody =
        """{"applicability":[],"context":"HOUSEKEEPING","id":"$VERSION_ID","name":"Saída","number":3,
        "publishedAt":"$STAMP","publishedBy":null,"templateId":"$TEMPLATE",
        "sections":[{"title":"Quarto","items":[{"key":"a","label":"Limpo","type":"CHECK","required":true,
        "options":[],"actions":[],"unit":null,"visibleWhen":null}]}]}"""

    @Test
    fun publishSendsIfMatchAndReturnsTheVersion() =
        runTest {
            val published =
                core { json(versionBody, HttpStatusCode.Created) }.use {
                    it.checklistConfig.publishTemplate(TEMPLATE, "\"5\"")
                }
            assertEquals(3, published.number)
            assertEquals(HttpMethod.Post, requests.single().method)
            assertEquals("/api/v1/checklist-templates/$TEMPLATE/publish", requests.single().url.encodedPath)
            assertEquals("\"5\"", requests.single().headers[HttpHeaders.IfMatch])
            assertNull(requests.single().headers["Idempotency-Key"])
        }

    @Test
    fun publishRejectsBlankEtagAndBadIdBeforeTheNetwork() =
        runTest {
            core { json(versionBody, HttpStatusCode.Created) }.use { core ->
                assertFailsWith<IllegalArgumentException> { core.checklistConfig.publishTemplate(TEMPLATE, " ") }
                assertFailsWith<IllegalArgumentException> { core.checklistConfig.publishTemplate("x", "\"1\"") }
                assertFailsWith<IllegalArgumentException> { core.checklistConfig.version("x", 1) }
                assertFailsWith<IllegalArgumentException> { core.checklistConfig.versions("x") }
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun versionsReadAllPagesNewestFirst() =
        runTest {
            fun summary(number: Int) =
                """{"id":"$VERSION_ID","name":"N$number","number":$number,"publishedAt":"$STAMP"}"""
            val all =
                core { request ->
                    if (request.url.parameters["cursor"] == null) {
                        json("""{"items":[${summary(3)},${summary(2)}],"nextCursor":"c2"}""", HttpStatusCode.OK)
                    } else {
                        json("""{"items":[${summary(1)}]}""", HttpStatusCode.OK)
                    }
                }.use { it.checklistConfig.versions(TEMPLATE) }
            assertEquals(listOf(3, 2, 1), all.map { it.number })
            assertEquals(2, requests.size)
            assertEquals("/api/v1/checklist-templates/$TEMPLATE/versions", requests.first().url.encodedPath)
        }

    @Test
    fun versionReadsTheFrozenContent() =
        runTest {
            val read = core { json(versionBody, HttpStatusCode.OK) }.use { it.checklistConfig.version(TEMPLATE, 3) }
            assertEquals("/api/v1/checklist-templates/$TEMPLATE/versions/3", requests.single().url.encodedPath)
            assertEquals(
                "Limpo",
                read.sections
                    .single()
                    .items
                    .single()
                    .label,
            )
        }

    private val routine =
        """{"active":true,"createdAt":"$STAMP","departmentId":"$DEPARTMENT","dueAt":"06:00",
        "frequency":"WEEKLY","id":"$ROUTINE","location":null,"name":"Rotina","templateId":"$TEMPLATE",
        "updatedAt":"$STAMP","version":1,"weekdays":["MONDAY","FRIDAY"]}"""

    private fun routineInput(
        frequency: ChecklistRoutineResponse.Frequency = ChecklistRoutineResponse.Frequency.WEEKLY,
        weekdays: List<DayOfWeek> = listOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
        location: ChecklistSubjectDto? = null,
    ) = ChecklistRoutineInput("Rotina", TEMPLATE, DEPARTMENT, frequency, weekdays, "06:00", location)

    @Test
    fun createRoutineSendsAllFieldsExplicitly() =
        runTest {
            core { versioned(routine) }.use { core ->
                assertEquals(VERSION, core.checklistConfig.createRoutine(routineInput()).etag)
                core.checklistConfig.createRoutine(
                    routineInput(location = ChecklistSubjectDto(Uuid.parse(AREA), "rooms.area")),
                )
                core.checklistConfig.createRoutine(
                    routineInput(ChecklistRoutineResponse.Frequency.DAILY, emptyList()),
                )
            }
            assertEquals(HttpMethod.Post, requests.first().method)
            assertNull(requests.first().headers["Idempotency-Key"])
            val first = Json.parseToJsonElement(bodies[0]).jsonObject
            assertEquals(
                setOf("name", "templateId", "departmentId", "frequency", "weekdays", "dueAt", "location"),
                first.keys,
            )
            assertEquals("06:00", first.getValue("dueAt").jsonPrimitive.content)
            assertEquals("WEEKLY", first.getValue("frequency").jsonPrimitive.content)
            assertEquals(
                listOf("MONDAY", "FRIDAY"),
                first.getValue("weekdays").jsonArray.map { it.jsonPrimitive.content },
            )
            assertEquals(JsonNull, first.getValue("location"))
            val withArea =
                Json
                    .parseToJsonElement(bodies[1])
                    .jsonObject
                    .getValue("location")
                    .jsonObject
            assertEquals("rooms.area", withArea.getValue("type").jsonPrimitive.content)
            assertEquals(AREA, withArea.getValue("id").jsonPrimitive.content)
            assertEquals(JsonArray(emptyList()), Json.parseToJsonElement(bodies[2]).jsonObject.getValue("weekdays"))
        }

    @Test
    fun updateRoutineSendsIfMatch() =
        runTest {
            core { versioned(routine) }.use { core ->
                assertEquals(VERSION, core.checklistConfig.routine(ROUTINE).etag)
                core.checklistConfig.updateRoutine(ROUTINE, "\"3\"", routineInput())
            }
            assertEquals(HttpMethod.Put, requests.last().method)
            assertEquals("\"3\"", requests.last().headers[HttpHeaders.IfMatch])
            assertEquals("/api/v1/checklist-routines/$ROUTINE", requests.last().url.encodedPath)
            assertEquals(7, lastBody().size)
        }

    @Test
    fun routinesReadAllPagesAndToggle() =
        runTest {
            core { request ->
                when {
                    request.method == HttpMethod.Post -> {
                        json(routine, HttpStatusCode.OK)
                    }

                    request.url.parameters["cursor"] == null -> {
                        json("""{"items":[$routine],"nextCursor":"c2"}""", HttpStatusCode.OK)
                    }

                    else -> {
                        json("""{"items":[$routine]}""", HttpStatusCode.OK)
                    }
                }
            }.use { core ->
                assertEquals(2, core.checklistConfig.routines().size)
                assertEquals(
                    ROUTINE,
                    core.checklistConfig
                        .deactivateRoutine(ROUTINE)
                        .id
                        .toString(),
                )
                core.checklistConfig.reactivateRoutine(ROUTINE)
            }
            assertEquals("/api/v1/checklist-routines/$ROUTINE/deactivate", requests[2].url.encodedPath)
            assertEquals("/api/v1/checklist-routines/$ROUTINE/reactivate", requests[3].url.encodedPath)
        }
}
