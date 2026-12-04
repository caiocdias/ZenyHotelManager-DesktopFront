package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.checklist.ChecklistSeeder
import com.zeny.desktop.seed.checklist.ChecklistTemplateContext
import com.zeny.desktop.seed.checklist.TemplateFound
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private const val TEMPLATE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val OTHER_TEMPLATE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"
private const val VERSION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d03"

/** Os modelos de checklist sobre o `sdk`, com o `MockEngine`. */
class SdkChecklistGatewayTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()
    private val bodies = CopyOnWriteArrayList<String>()

    private fun gateway(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        SdkChecklistGateway(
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
        etag: String? = null,
    ): HttpResponseData {
        val headers =
            listOfNotNull(
                HttpHeaders.ContentType to listOf("application/json"),
                etag?.let {
                    HttpHeaders.ETag to
                        listOf(it)
                },
            )
        return respond(body, status, headersOf(*headers.toTypedArray()))
    }

    private fun summary(
        id: String,
        name: String,
        published: Int?,
    ) = """{"active":true,"context":"OTHER","createdAt":"2026-11-26T10:00:00Z","hasUnpublishedChanges":false,
        "id":"$id","name":"$name",${published?.let { """"publishedVersion":$it,""" }.orEmpty()}
        "updatedAt":"2026-11-26T10:00:00Z","version":2}"""

    private val template =
        """{"active":true,"applicability":[],"context":"OTHER","createdAt":"2026-11-26T10:00:00Z",
        "hasUnpublishedChanges":true,"id":"$TEMPLATE","name":"Vistoria da UH","sections":[],
        "updatedAt":"2026-11-26T10:00:00Z"}"""

    private val version =
        """{"applicability":[],"context":"OTHER","id":"$VERSION","name":"Vistoria da UH","number":1,
        "publishedAt":"2026-11-26T10:00:00Z","sections":[],"templateId":"$TEMPLATE"}"""

    @Test
    fun taskTemplateGoesWithItsContextAndTheCheckoutType() =
        runTest {
            val type = "0190f000-0000-7000-8000-00000000d001"
            gateway { json(template, HttpStatusCode.Created, etag = "\"0\"") }
                .createTemplate(ChecklistSeeder.INSPECTION_TEMPLATE, listOf(type))
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals("INSPECTION", body["context"]!!.jsonPrimitive.content)
            val rule = body["applicability"]!!.jsonArray.single().jsonObject
            assertEquals(listOf(type), rule["cleaningTypeIds"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(JsonArray(emptyList()), rule["roomTypeIds"])
        }

    @Test
    fun activeTemplateSearchesInTheContextOfTheTemplate() =
        runTest {
            gateway {
                json(
                    """{"items":[]}""",
                )
            }.activeTemplate("Limpeza da UH (demo)", ChecklistTemplateContext.HOUSEKEEPING)
            assertEquals("HOUSEKEEPING", requests.single().url.parameters["context"])
        }

    @Test
    fun activeTemplateReadsAllPagesOfActiveOtherTemplates() =
        runTest {
            val found =
                gateway { request ->
                    if (request.url.parameters["cursor"] == null) {
                        json("""{"items":[${summary(OTHER_TEMPLATE, "Outro", 1)}],"nextCursor":"p2"}""")
                    } else {
                        json("""{"items":[${summary(TEMPLATE, "Vistoria da UH", null)}]}""")
                    }
                }.activeTemplate("Vistoria da UH")
            assertEquals(TemplateFound(TEMPLATE, published = false), found)
            assertEquals(2, requests.size)
            for (request in requests) {
                assertEquals("/api/v1/checklist-templates", request.url.encodedPath)
                assertEquals("OTHER", request.url.parameters["context"])
                assertEquals("true", request.url.parameters["active"])
            }
            assertEquals("p2", requests[1].url.parameters["cursor"])
            requests.clear()
            val none =
                gateway {
                    json("""{"items":[${summary(OTHER_TEMPLATE, "Vistoria", 1)}]}""")
                }.activeTemplate("Vistoria da UH")
            assertNull(none, "o nome precisa ser igual")
        }

    @Test
    fun createSendsOtherWithExplicitEmptyApplicabilityAndTheItems() =
        runTest {
            val created =
                gateway { json(template, HttpStatusCode.Created, etag = "\"0\"") }
                    .createTemplate(ChecklistSeeder.ROOM_INSPECTION)
            assertEquals(TEMPLATE, created.id)
            assertEquals("\"0\"", created.etag)
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/checklist-templates", request.url.encodedPath)
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals("OTHER", body["context"]!!.jsonPrimitive.content)
            assertEquals("Vistoria da UH", body["name"]!!.jsonPrimitive.content)
            assertEquals(JsonArray(emptyList()), body["applicability"], "applicability explícita e vazia")
            val section = body["sections"]!!.jsonArray.single().jsonObject
            assertEquals("Quarto", section["title"]!!.jsonPrimitive.content)
            val items = section["items"]!!.jsonArray.map { it.jsonObject }
            assertEquals(listOf("bed", "minibar", "damage_note", "photo"), items.map { it.text("key") })
            assertEquals(listOf("CHECK", "QUANTITY", "TEXT", "PHOTO"), items.map { it.text("type") })
            assertEquals(listOf("true", "false", "false", "true"), items.map { it.text("required") })
            assertEquals(
                listOf("Cama arrumada", "Itens do frigobar", "Descreva o dano", "Foto do quarto"),
                items.map { it.text("label") },
            )
            assertEquals("un", items[1].text("unit"))
            assertEquals(listOf(null, "un", null, null), items.map { it["unit"]?.jsonPrimitive?.content })
            val condition = items[2]["visibleWhen"]!!.jsonObject
            assertEquals("bed", condition.text("itemKey"))
            assertEquals("NOT_OK", condition.text("answer"))
            assertEquals(listOf(false, false, true, false), items.map { "visibleWhen" in it })
            for (item in items) {
                assertEquals(JsonArray(emptyList()), item["actions"])
                assertEquals(JsonArray(emptyList()), item["options"])
            }
        }

    @Test
    fun createWithoutEtagFailsBeforePublishing() =
        runTest {
            val gateway = gateway { json(template, HttpStatusCode.Created) }
            val error = assertFailsWith<ApiError.Problem> { gateway.createTemplate(ChecklistSeeder.ROOM_INSPECTION) }
            assertEquals("PRECONDITION_REQUIRED", error.code)
        }

    @Test
    fun publishSendsIfMatchAndEtagComesFromTheTemplate() =
        runTest {
            val gateway =
                gateway { request ->
                    if (request.method ==
                        HttpMethod.Get
                    ) {
                        json(template, etag = "\"7\"")
                    } else {
                        json(version, HttpStatusCode.Created)
                    }
                }
            assertEquals("\"7\"", gateway.templateEtag(TEMPLATE))
            gateway.publish(TEMPLATE, "\"7\"")
            assertEquals("/api/v1/checklist-templates/$TEMPLATE", requests[0].url.encodedPath)
            assertEquals(HttpMethod.Post, requests[1].method)
            assertEquals("/api/v1/checklist-templates/$TEMPLATE/publish", requests[1].url.encodedPath)
            assertEquals("\"7\"", requests[1].headers[HttpHeaders.IfMatch])
            requests.clear()
            val noEtag = gateway { json(template) }
            assertEquals(
                "PRECONDITION_REQUIRED",
                assertFailsWith<ApiError.Problem> { noEtag.templateEtag(TEMPLATE) }.code,
            )
        }

    @Test
    fun activeTemplateWithPublishedVersionIsFoundPublished() =
        runTest {
            val published =
                gateway { json("""{"items":[${summary(TEMPLATE, "Vistoria da UH", 3)}]}""") }
                    .activeTemplate("Vistoria da UH")
            assertEquals(TemplateFound(TEMPLATE, published = true), published, "publishedVersion presente é publicado")
            val explicitNull =
                summary(
                    TEMPLATE,
                    "Vistoria da UH",
                    null,
                ).replace("\"id\"", "\"publishedVersion\":null,\"id\"")
            val draft = gateway { json("""{"items":[$explicitNull]}""") }.activeTemplate("Vistoria da UH")
            assertEquals(TemplateFound(TEMPLATE, published = false), draft, "publishedVersion nulo é rascunho")
        }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content
}
