package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.load.ApplicabilityWrite
import com.zeny.desktop.seed.load.ChecklistItemLoad
import com.zeny.desktop.seed.load.ChecklistSectionLoad
import com.zeny.desktop.seed.load.ChoiceOptionLoad
import com.zeny.desktop.seed.load.CleaningTypeWrite
import com.zeny.desktop.seed.load.CreditFound
import com.zeny.desktop.seed.load.TemplateWrite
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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private const val TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val ROOM_TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e02"
private const val TEMPLATE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e03"

/** A porta da carga sobre o `sdk`, com o `MockEngine`: corpo do `PUT`, `If-Match`, listagens com inativos. */
class SdkLoadGatewayTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()
    private val bodies = CopyOnWriteArrayList<String>()

    private fun gateway(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        SdkLoadGateway(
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
        return respond(body, HttpStatusCode.OK, headersOf(*headers.toTypedArray()))
    }

    private fun type(active: Boolean = true) =
        """{"active":$active,"code":"CHECKOUT","createdAt":"2026-11-26T10:00:00Z",
        "credits":[{"credits":3,"roomTypeId":"$ROOM_TYPE"}],"defaultPriority":2,"id":"$TYPE","key":"CHECKOUT",
        "missingCreditRoomTypeIds":[],"name":"Limpeza de saída","requiresInspection":false,
        "updatedAt":"2026-11-26T10:00:00Z"}"""

    @Test
    fun cleaningTypesListAllPagesWithInactiveOnes() =
        runTest {
            val found =
                gateway { request ->
                    if (request.url.parameters["cursor"] == null) {
                        json("""{"items":[${type()}],"nextCursor":"p2"}""")
                    } else {
                        json("""{"items":[${type(active = false)}]}""")
                    }
                }.cleaningTypes()
            assertEquals(listOf(true, false), found.map { it.active })
            assertEquals(listOf(CreditFound(ROOM_TYPE, 3)), found[0].credits)
            assertNull(found[0].checklistTemplateId)
            for (request in requests) {
                assertEquals("/api/v1/cleaning-types", request.url.encodedPath)
                assertNull(request.url.parameters["active"], "lê ativos e inativos")
            }
        }

    @Test
    fun cleaningTypeWithoutEtagFails() =
        runTest {
            assertFailsWith<ApiError.IncompatibleResponse> { gateway { json(type()) }.cleaningType(TYPE) }
            assertEquals("\"4\"", gateway { json(type(), etag = "\"4\"") }.cleaningType(TYPE).etag)
        }

    @Test
    fun updateSendsTheWholeBodyWithIfMatchAndAnExplicitNullTemplate() =
        runTest {
            val write =
                CleaningTypeWrite(
                    code = "CHECKOUT",
                    name = "Limpeza de saída",
                    defaultPriority = 2,
                    requiresInspection = false,
                    linenChangeEveryNights = null,
                    checklistTemplateId = null,
                    credits = listOf(CreditFound(ROOM_TYPE, 4)),
                )
            gateway { json(type(), etag = "\"5\"") }.updateCleaningType(TYPE, "\"4\"", write)
            val request = requests.single()
            assertEquals(HttpMethod.Put, request.method)
            assertEquals("/api/v1/cleaning-types/$TYPE", request.url.encodedPath)
            assertEquals("\"4\"", request.headers[HttpHeaders.IfMatch])
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals(JsonNull, body["checklistTemplateId"], "o vínculo lido vai explícito, nunca \"\"")
            assertEquals(JsonNull, body["linenChangeEveryNights"])
            assertEquals("CHECKOUT", body["code"]!!.jsonPrimitive.content)
            assertNull(body["key"], "a key do servidor não vai no corpo")
            val credit = body["credits"]!!.jsonArray.single().jsonObject
            assertEquals(ROOM_TYPE, credit["roomTypeId"]!!.jsonPrimitive.content)
            assertEquals("4", credit["credits"]!!.jsonPrimitive.content)
        }

    @Test
    fun createTemplateSendsContextApplicabilityAndItems() =
        runTest {
            val template =
                """{"active":true,"applicability":[],"context":"HOUSEKEEPING","createdAt":"2026-11-26T10:00:00Z",
                "hasUnpublishedChanges":true,"id":"$TEMPLATE","name":"Saída","sections":[],
                "updatedAt":"2026-11-26T10:00:00Z"}"""
            val write =
                TemplateWrite(
                    name = "Saída",
                    context = "HOUSEKEEPING",
                    applicability = listOf(ApplicabilityWrite(listOf(ROOM_TYPE), listOf(TYPE), emptyList())),
                    sections =
                        listOf(
                            ChecklistSectionLoad(
                                "Banheiro",
                                listOf(
                                    ChecklistItemLoad("towels", "Toalhas", "CHECK", true, null, emptyList()),
                                    ChecklistItemLoad(
                                        "state",
                                        "Estado",
                                        "SINGLE_CHOICE",
                                        false,
                                        null,
                                        listOf(ChoiceOptionLoad("ok", "Bom"), ChoiceOptionLoad("bad", "Ruim")),
                                    ),
                                ),
                            ),
                        ),
                )
            val draft = gateway { json(template, etag = "\"0\"") }.createChecklistTemplate(write)
            assertEquals(TEMPLATE, draft.id)
            assertEquals("\"0\"", draft.etag)
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals("HOUSEKEEPING", body["context"]!!.jsonPrimitive.content)
            val rule = body["applicability"]!!.jsonArray.single().jsonObject
            assertEquals(listOf(ROOM_TYPE), rule["roomTypeIds"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(listOf(TYPE), rule["cleaningTypeIds"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(0, rule["assetIds"]!!.jsonArray.size)
            val items =
                body["sections"]!!
                    .jsonArray
                    .single()
                    .jsonObject["items"]!!
                    .jsonArray
                    .map { it.jsonObject }
            assertEquals(listOf("CHECK", "SINGLE_CHOICE"), items.map { it["type"]!!.jsonPrimitive.content })
            assertEquals(2, items[1]["options"]!!.jsonArray.size)
        }
}
