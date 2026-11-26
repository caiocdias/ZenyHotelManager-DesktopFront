package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.data.GuestCareCatalog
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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9101"
private const val FILE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val ECHO_DETAIL = "hóspede Maria Aparecida Sigilosa, CPF 123.456.789-09"
private val UUID_V7 = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

/** O cuidado com o cadastro sobre o `sdk`, com o `MockEngine`. */
class SdkGuestCareGatewayTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()
    private val bodies = CopyOnWriteArrayList<ByteArray>()
    private val spec = GuestCareCatalog.build()

    private fun gateway(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        SdkGuestCareGateway(
            SeedCore(
                SERVER_A,
                MockEngine { request ->
                    requests += request
                    bodies += request.body.toByteArray()
                    handler(request)
                },
            ),
        )

    private fun MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        contentType: String = "application/json",
    ) = respond(body, status, headersOf(HttpHeaders.ContentType, contentType))

    private fun guest(restriction: String? = null) =
        """{"createdAt":"2026-11-19T10:00:00Z","documents":[],"fullName":"Hóspede Fictício","hasSensitiveData":false,
           |"id":"$GUEST","preferences":{},"status":"ACTIVE","updatedAt":"2026-11-19T10:00:00Z","vip":false
           |${restriction?.let { ""","restriction":$it""" }.orEmpty()}}
        """.trimMargin()

    private fun text(index: Int) = bodies[index].decodeToString()

    @Test
    fun createGuestSendsOnlyFictitiousData() =
        runTest {
            val gateway = gateway { json(guest(), HttpStatusCode.Created) }
            assertEquals(GUEST, gateway.createGuest(spec.restricted))
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/guests", request.url.encodedPath)
            val body = Json.parseToJsonElement(text(0)).jsonObject
            val profile = body.getValue("profile").jsonObject
            assertEquals(spec.restricted.fullName, profile.getValue("fullName").jsonPrimitive.content)
            assertEquals("BR", profile.getValue("nationality").jsonPrimitive.content)
            assertTrue(spec.restricted.fullName.startsWith("Hóspede Fictício"))
            assertTrue(spec.restricted.cpf in text(0))
            assertTrue("email" !in profile, "sem e-mail nem telefone")
        }

    @Test
    fun guestIdSearchesByCpf() =
        runTest {
            val gateway = gateway { json("""{"items":[${guest()}]}""") }
            assertEquals(GUEST, gateway.guestId(spec.restricted.cpf))
            assertEquals("/api/v1/guests/search-by-document", requests.single().url.encodedPath)
        }

    @Test
    fun isRestrictedReadsTheProfile() =
        runTest {
            val withRestriction = """{"reason":"r","since":"2026-11-19T10:00:00Z"}"""
            assertTrue(gateway { json(guest(withRestriction)) }.isRestricted(GUEST))
            assertEquals(false, gateway { json(guest()) }.isRestricted(GUEST))
            assertEquals("/api/v1/guests/$GUEST", requests.first().url.encodedPath)
        }

    @Test
    fun restrictSendsTheReason() =
        runTest {
            val gateway = gateway { json(guest()) }
            gateway.restrict(GUEST, spec.restrictionReason)
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/guests/$GUEST/restrict", request.url.encodedPath)
            val body = Json.parseToJsonElement(text(0)).jsonObject
            assertEquals(spec.restrictionReason, body.getValue("reason").jsonPrimitive.content)
        }

    @Test
    fun attachUploadsWithAUuidV7ClientFileIdAndTheNeutralName() =
        runTest {
            val gateway =
                gateway { request ->
                    if (request.url.encodedPath == "/api/v1/files") {
                        json(
                            """{"contentType":"image/png","createdAt":"2026-11-19T10:00:00Z","id":"$FILE",
                            |"purpose":"guests.id-document-photo","sensitive":true,"sizeBytes":3}
                            """.trimMargin(),
                            HttpStatusCode.Created,
                        )
                    } else {
                        json(
                            """{"attachedAt":"2026-11-19T10:00:00Z","contentType":"image/png","fileId":"$FILE",
                            |"guestId":"$GUEST","purpose":"guests.id-document-photo","sizeBytes":3,
                            |"uploadedAt":"2026-11-19T10:00:00Z"}
                            """.trimMargin(),
                            HttpStatusCode.Created,
                        )
                    }
                }
            gateway.attach(GUEST, "guests.id-document-photo", "png", byteArrayOf(1, 2, 3))
            val upload = requests[0]
            assertEquals("/api/v1/files", upload.url.encodedPath)
            val multipart = text(0)
            assertTrue("filename=anexo.png" in multipart || "filename=\"anexo.png\"" in multipart, multipart)
            assertTrue("guests.id-document-photo" in multipart)
            val idPattern = Regex("clientFileId[\\s\\S]*?([0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12})")
            val clientFileId = idPattern.find(multipart)
            assertTrue(clientFileId != null && UUID_V7.matches(clientFileId.groupValues[1]), multipart)
            val link = requests[1]
            assertEquals("/api/v1/guests/$GUEST/attachments", link.url.encodedPath)
            assertEquals(
                FILE,
                Json
                    .parseToJsonElement(text(1))
                    .jsonObject
                    .getValue("fileId")
                    .jsonPrimitive.content,
            )
        }

    @Test
    fun attachmentCountReadsTheList() =
        runTest {
            val gateway = gateway { json("""{"items":[]}""") }
            assertEquals(0, gateway.attachmentCount(GUEST))
            assertEquals("/api/v1/guests/$GUEST/attachments", requests.single().url.encodedPath)
        }

    @Test
    fun serverDetailIsRedacted() =
        runTest {
            val body = """{"code":"FORBIDDEN","title":"T","status":403,"detail":"$ECHO_DETAIL"}"""
            val gateway = gateway { json(body, HttpStatusCode.Forbidden, "application/problem+json") }
            val calls: List<suspend () -> Any?> =
                listOf(
                    { gateway.guestId(spec.restricted.cpf) },
                    { gateway.createGuest(spec.restricted) },
                    { gateway.isRestricted(GUEST) },
                    { gateway.restrict(GUEST, spec.restrictionReason) },
                    { gateway.attachmentCount(GUEST) },
                    { gateway.attach(GUEST, "guests.id-document-photo", "png", byteArrayOf(1)) },
                )
            for (call in calls) {
                val error = assertFailsWith<ApiError.Problem> { call() }
                assertEquals(403, error.status)
                assertEquals("FORBIDDEN", error.code)
                assertNull(error.detail)
                val chain = generateSequence<Throwable>(error) { it.cause }
                val texts = chain.flatMap { sequenceOf(it.message, it.toString()) }.filterNotNull().toList()
                assertTrue(texts.none { "Sigilosa" in it || "123.456" in it }, texts.toString())
            }
        }
}
