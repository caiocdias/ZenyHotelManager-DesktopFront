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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private const val TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val ROOM_TYPE_A = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c11"
private const val ROOM_TYPE_B = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c12"
private const val ROOM_TYPE_INACTIVE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c13"
private const val TEMPLATE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c21"
private const val SCHEDULE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val ROOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d11"
private const val AREA = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d12"
private const val VERSION = "\"7\""
private const val STAMP = "2026-11-12T10:00:00Z"

/** A fachada dos tipos de limpeza contra o `MockEngine`. */
class HousekeepingConfigFacadeTest {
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

    private val cleaningType =
        """{"active":true,"checklistTemplateId":"$TEMPLATE","code":"CHECKOUT","createdAt":"$STAMP",
        "credits":[{"credits":3,"roomTypeId":"$ROOM_TYPE_A"}],"defaultPriority":3,"id":"$TYPE","key":"CHECKOUT",
        "linenChangeEveryNights":null,"missingCreditRoomTypeIds":[],"name":"Saída","requiresInspection":true,
        "updatedAt":"$STAMP"}"""

    private fun MockRequestHandleScope.versioned(
        body: String,
        etag: String? = VERSION,
    ): HttpResponseData =
        if (etag == null) json(body, HttpStatusCode.OK) else json(body, HttpStatusCode.OK, HttpHeaders.ETag to etag)

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    private fun input(
        template: String? = null,
        linen: Int? = null,
        credits: List<CleaningCreditInput> =
            listOf(CleaningCreditInput(ROOM_TYPE_A, 3), CleaningCreditInput(ROOM_TYPE_B, 5)),
    ) = CleaningTypeInput("CHECKOUT", "Saída", 3, true, linen, template, credits)

    private fun summary(
        id: String,
        context: String = "HOUSEKEEPING",
        published: Int? = 1,
        active: Boolean = true,
    ) = """{"active":$active,"context":"$context","createdAt":"$STAMP","hasUnpublishedChanges":false,"id":"$id",
        "name":"Modelo $id","publishedVersion":${published ?: "null"},"updatedAt":"$STAMP","version":1}"""

    @Test
    fun createCleaningTypeSendsAllFieldsExplicitly() =
        runTest {
            core { versioned(cleaningType) }.use { core ->
                val created = core.housekeepingConfig.createCleaningType(input())
                assertEquals(VERSION, created.etag)
                assertEquals("CHECKOUT", created.value.code)
            }
            assertEquals(HttpMethod.Post, requests.single().method)
            assertNull(requests.single().headers["Idempotency-Key"])
            val body = lastBody()
            assertEquals(
                setOf(
                    "code",
                    "name",
                    "defaultPriority",
                    "requiresInspection",
                    "linenChangeEveryNights",
                    "checklistTemplateId",
                    "credits",
                ),
                body.keys,
            )
            assertEquals("3", body.getValue("defaultPriority").jsonPrimitive.content)
            assertEquals("true", body.getValue("requiresInspection").jsonPrimitive.content)
            assertEquals(JsonNull, body.getValue("linenChangeEveryNights"))
            assertEquals(JsonNull, body.getValue("checklistTemplateId"))
            val credits = body.getValue("credits").jsonArray
            assertEquals(2, credits.size)
            assertEquals(
                ROOM_TYPE_B,
                credits[1]
                    .jsonObject
                    .getValue("roomTypeId")
                    .jsonPrimitive.content,
            )
            assertEquals(
                "5",
                credits[1]
                    .jsonObject
                    .getValue("credits")
                    .jsonPrimitive.content,
            )
        }

    @Test
    fun noCreditsGoAsAnEmptyList() =
        runTest {
            core { versioned(cleaningType) }.use { core ->
                core.housekeepingConfig.createCleaningType(input(credits = emptyList()))
            }
            assertEquals(JsonArray(emptyList()), lastBody().getValue("credits"))
        }

    @Test
    fun updateWithoutTemplateSendsJsonNull() =
        runTest {
            core { versioned(cleaningType) }.use { core ->
                core.housekeepingConfig.updateCleaningType(TYPE, "\"3\"", input(template = null))
            }
            val body = lastBody()
            assertEquals(true, "checklistTemplateId" in body.keys, "o campo vai presente, não omitido")
            assertEquals(JsonNull, body.getValue("checklistTemplateId"))
        }

    @Test
    fun updateSendsIfMatch() =
        runTest {
            core { versioned(cleaningType) }.use { core ->
                assertEquals(VERSION, core.housekeepingConfig.cleaningType(TYPE).etag)
                core.housekeepingConfig.updateCleaningType(TYPE, "\"3\"", input(template = TEMPLATE, linen = 4))
            }
            assertEquals(HttpMethod.Put, requests.last().method)
            assertEquals("\"3\"", requests.last().headers[HttpHeaders.IfMatch])
            assertEquals("/api/v1/cleaning-types/$TYPE", requests.last().url.encodedPath)
            assertEquals(TEMPLATE, lastBody().getValue("checklistTemplateId").jsonPrimitive.content)
            assertEquals("4", lastBody().getValue("linenChangeEveryNights").jsonPrimitive.content)
        }

    @Test
    fun updateResendsReadCreditsAndTemplate() =
        runTest {
            val read =
                input(
                    template = TEMPLATE,
                    credits =
                        listOf(CleaningCreditInput(ROOM_TYPE_A, 3), CleaningCreditInput(ROOM_TYPE_INACTIVE, 9)),
                )
            core { versioned(cleaningType) }.use { it.housekeepingConfig.updateCleaningType(TYPE, "\"3\"", read) }
            val credits = lastBody().getValue("credits").jsonArray.map { it.jsonObject }
            assertEquals(
                listOf(ROOM_TYPE_A, ROOM_TYPE_INACTIVE),
                credits.map { it.getValue("roomTypeId").jsonPrimitive.content },
            )
            assertEquals("9", credits[1].getValue("credits").jsonPrimitive.content)
            assertEquals(TEMPLATE, lastBody().getValue("checklistTemplateId").jsonPrimitive.content)
            assertEquals(false, "key" in lastBody().keys, "a chave estável nunca vai no corpo")
        }

    @Test
    fun listsReadEveryPageWithInactiveAndOnlyActiveOnRequest() =
        runTest {
            core {
                val next = if (it.url.parameters["cursor"] == null) ""","nextCursor":"c2"""" else ""
                json("""{"items":[$cleaningType]$next}""", HttpStatusCode.OK)
            }.use { core ->
                assertEquals(2, core.housekeepingConfig.cleaningTypes().size)
                assertNull(requests.first().url.parameters["active"])
                requests.clear()
                assertEquals(2, core.housekeepingConfig.cleaningTypes(activeOnly = true).size)
                assertEquals("true", requests.first().url.parameters["active"])
            }
        }

    @Test
    fun housekeepingTemplatesKeepOnlyPublishedHousekeepingOnes() =
        runTest {
            val other = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c22"
            val draft = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c23"
            val inactive = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c25"
            val maintenance = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c24"
            core {
                val items =
                    listOf(
                        summary(TEMPLATE),
                        summary(draft, published = null),
                        summary(maintenance, context = "MAINTENANCE"),
                        summary(other),
                        summary(inactive, active = false),
                    )
                json("""{"items":[${items.joinToString(",")}]}""", HttpStatusCode.OK)
            }.use { core ->
                val ids = core.housekeepingConfig.housekeepingTemplates().map { it.id.toString() }
                assertEquals(listOf(TEMPLATE, other), ids)
            }
            assertEquals("true", requests.first().url.parameters["active"])
        }

    @Test
    fun deactivateAndReactivateUseThePaths() =
        runTest {
            core { json(cleaningType) }.use { core ->
                core.housekeepingConfig.deactivateCleaningType(TYPE)
                core.housekeepingConfig.reactivateCleaningType(TYPE)
            }
            assertEquals(
                listOf("/api/v1/cleaning-types/$TYPE/deactivate", "/api/v1/cleaning-types/$TYPE/reactivate"),
                requests.map { it.url.encodedPath },
            )
        }

    @Test
    fun missingEtagIsIncompatibleAndBadInputNeverReachesTheNetwork() =
        runTest {
            core { versioned(cleaningType, etag = null) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.housekeepingConfig.cleaningType(TYPE) }
                requests.clear()
                assertFailsWith<IllegalArgumentException> { core.housekeepingConfig.cleaningType("x") }
                assertFailsWith<IllegalArgumentException> { core.housekeepingConfig.deactivateCleaningType("x") }
                assertFailsWith<IllegalArgumentException> {
                    core.housekeepingConfig.updateCleaningType(TYPE, " ", input())
                }
                assertFailsWith<IllegalArgumentException> {
                    core.housekeepingConfig.createCleaningType(input(credits = listOf(CleaningCreditInput("x", 1))))
                }
            }
            assertEquals(0, requests.size)
        }

    private val schedule =
        """{"active":true,"areaId":null,"cleaningTypeId":"$TYPE","createdAt":"$STAMP","frequencyDays":7,"id":"$SCHEDULE",
        "lastDoneOn":"2026-11-10","nextDueOn":"2026-11-17","roomId":"$ROOM","updatedAt":"$STAMP"}"""

    @Test
    fun createScheduledCleaningSendsExactlyOneLocation() =
        runTest {
            core { versioned(schedule) }.use { core ->
                val room =
                    ScheduledCleaningInput(CleaningLocation.Room(ROOM), TYPE, 7, LocalDate.parse("2026-11-10"))
                assertEquals(VERSION, core.housekeepingConfig.createScheduledCleaning(room).etag)
                val body = lastBody()
                assertEquals(setOf("roomId", "areaId", "cleaningTypeId", "frequencyDays", "lastDoneOn"), body.keys)
                assertEquals(ROOM, body.getValue("roomId").jsonPrimitive.content)
                assertEquals(JsonNull, body.getValue("areaId"))
                assertEquals("2026-11-10", body.getValue("lastDoneOn").jsonPrimitive.content)
                core.housekeepingConfig.createScheduledCleaning(
                    ScheduledCleaningInput(CleaningLocation.Area(AREA), TYPE, 30, null),
                )
                val area = lastBody()
                assertEquals(JsonNull, area.getValue("roomId"))
                assertEquals(AREA, area.getValue("areaId").jsonPrimitive.content)
                assertEquals(JsonNull, area.getValue("lastDoneOn"))
                assertEquals("30", area.getValue("frequencyDays").jsonPrimitive.content)
            }
            assertNull(requests.first().headers["Idempotency-Key"])
            assertEquals("/api/v1/scheduled-cleanings", requests.first().url.encodedPath)
        }

    @Test
    fun updateScheduledCleaningSendsOnlyTypeAndFrequency() =
        runTest {
            core { versioned(schedule) }.use { core ->
                val input = ScheduledCleaningUpdateInput(TYPE, 14)
                core.housekeepingConfig.updateScheduledCleaning(SCHEDULE, "\"3\"", input)
            }
            assertEquals(HttpMethod.Put, requests.single().method)
            assertEquals("\"3\"", requests.single().headers[HttpHeaders.IfMatch])
            assertEquals("/api/v1/scheduled-cleanings/$SCHEDULE", requests.single().url.encodedPath)
            assertEquals(setOf("cleaningTypeId", "frequencyDays"), lastBody().keys)
            assertEquals("14", lastBody().getValue("frequencyDays").jsonPrimitive.content)
        }

    @Test
    fun scheduledCleaningsReadEveryPageAndOneWithItsEtag() =
        runTest {
            core {
                if (it.url.encodedPath.endsWith(SCHEDULE)) {
                    versioned(schedule)
                } else {
                    val next = if (it.url.parameters["cursor"] == null) ""","nextCursor":"c2"""" else ""
                    json("""{"items":[$schedule]$next}""", HttpStatusCode.OK)
                }
            }.use { core ->
                assertEquals(2, core.housekeepingConfig.scheduledCleanings().size)
                assertNull(requests.first().url.parameters["active"])
                assertEquals(VERSION, core.housekeepingConfig.scheduledCleaning(SCHEDULE).etag)
            }
        }

    @Test
    fun deactivateAndReactivateScheduledCleaningUseThePaths() =
        runTest {
            core { json(schedule) }.use { core ->
                core.housekeepingConfig.deactivateScheduledCleaning(SCHEDULE)
                core.housekeepingConfig.reactivateScheduledCleaning(SCHEDULE)
            }
            assertEquals(
                listOf(
                    "/api/v1/scheduled-cleanings/$SCHEDULE/deactivate",
                    "/api/v1/scheduled-cleanings/$SCHEDULE/reactivate",
                ),
                requests.map { it.url.encodedPath },
            )
        }

    @Test
    fun badScheduledCleaningInputNeverReachesTheNetwork() =
        runTest {
            core { versioned(schedule) }.use { core ->
                assertFailsWith<IllegalArgumentException> { core.housekeepingConfig.scheduledCleaning("x") }
                assertFailsWith<IllegalArgumentException> {
                    val input = ScheduledCleaningUpdateInput(TYPE, 7)
                    core.housekeepingConfig.updateScheduledCleaning(SCHEDULE, " ", input)
                }
                assertFailsWith<IllegalArgumentException> {
                    core.housekeepingConfig.createScheduledCleaning(
                        ScheduledCleaningInput(CleaningLocation.Room("x"), TYPE, 7, null),
                    )
                }
            }
            assertEquals(0, requests.size)
        }
}
