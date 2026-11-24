package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.json
import com.zeny.desktop.sdk.model.GuestResponse
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GUEST_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val FILE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val ETAG = "\"v9\""
private const val SECRET = "Fulana Fictícia"
private const val TWENTY_MB = 20 * 1024 * 1024

/** Direitos do titular (exportar e anonimizar) contra o `MockEngine`; só dados fictícios. */
class GuestRightsFacadeTest {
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

    private fun MockRequestHandleScope.raw(body: ByteArray): HttpResponseData =
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun attachment(extra: String = "") =
        """{"attachedAt":"2026-11-20T10:00:00Z","fileId":"$FILE_ID","guestId":"$GUEST_ID",
        "purpose":"guests.id-document-photo","uploadedAt":"2026-11-20T09:59:00Z"$extra}"""

    private fun pack(
        attachments: String = "",
        root: String = "",
        data: String = """{"fullName":"$SECRET"}""",
    ) = """{"attachments":[$attachments],"generatedAt":"2026-11-23T10:00:00Z","guestId":"$GUEST_ID",
        "guestIds":["$GUEST_ID"],"sections":[{"data":$data,"name":"guests"}]$root}"""

    private fun anonymized() =
        """{"createdAt":"2026-11-12T10:00:00Z","documents":[],"fullName":"","hasSensitiveData":false,
        "id":"$GUEST_ID","preferences":{},"status":"ANONYMIZED","updatedAt":"2026-11-23T10:00:00Z","vip":false}"""

    private fun MockRequestHandleScope.fail(
        status: HttpStatusCode,
        code: String,
        extra: String = "",
    ) = json("""{"code":"$code","detail":"detalhe"$extra}""", status)

    private val approvalRequired =
        ""","action":"guests.data.export","permission":"guests.data.export","resourceRef":"guest:$GUEST_ID""""

    private fun HttpRequestData.hasNoBody() =
        body is OutgoingContent.NoContent || (body as? OutgoingContent.ByteArrayContent)?.bytes()?.isEmpty() == true

    private suspend fun assertProblem(
        status: HttpStatusCode,
        code: String,
        call: suspend (ZenyCore) -> Unit,
    ) {
        core { fail(status, code) }.use { core ->
            val error = assertIs<ApiError.Problem>(assertFailsWith<ApiError>(code) { call(core) }, code)
            assertEquals(code, error.code)
            assertEquals(status.value, error.status)
            assertEquals(ErrorCatalog.userMessage(status.value, code, "detalhe"), error.message, code)
        }
    }

    @Test
    fun exportReturnsTheServerBytes() =
        runTest {
            val sent = pack(attachments = attachment()).encodeToByteArray()
            core { raw(sent) }.use { core ->
                val response = core.guestRights.export(GUEST_ID).run(null)
                assertContentEquals(sent, response.value.json)
                assertTrue(response.value.hasAttachments)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/guests/$GUEST_ID/export", request.url.encodedPath)
            assertNull(request.headers["Idempotency-Key"])
            assertNull(request.headers["X-Approval-Token"])
            assertTrue(request.hasNoBody())
            core { raw(pack().encodeToByteArray()) }.use {
                assertFalse(
                    it.guestRights
                        .export(GUEST_ID)
                        .run(null)
                        .value.hasAttachments,
                )
            }
        }

    @Test
    fun unknownFieldsReachTheBytesUntouched() =
        runTest {
            val sent =
                pack(
                    attachments = attachment() + "," + attachment(""","contentType":null,"sizeBytes":null"""),
                    root = ""","futuro":{"x":[1,2]}""",
                    data = """{"campoNovo":  1.50 ,"nested":{"a":null}}""",
                ).encodeToByteArray()
            core { raw(sent) }.use { core ->
                assertContentEquals(
                    sent,
                    core.guestRights
                        .export(GUEST_ID)
                        .run(null)
                        .value.json,
                )
            }
        }

    @Test
    fun packageOverTheCapIsIncompatible() =
        runTest {
            val big = ByteArray(TWENTY_MB + 1) { 'a'.code.toByte() }
            core { raw(big) }.use { core ->
                val error =
                    assertFailsWith<ApiError.IncompatibleResponse> { core.guestRights.export(GUEST_ID).run(null) }
                assertFalse("aaaa" in error.stackTraceToString())
            }
        }

    @Test
    fun bodyThatIsNotThePackageIsIncompatible() =
        runTest {
            val bodies = listOf("", "[]", "null", "\"texto\"", "{}", """{"guestId":1}""", "nao-json $SECRET")
            for (sent in bodies) {
                core { raw(sent.encodeToByteArray()) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.IncompatibleResponse>(sent) {
                            core.guestRights.export(GUEST_ID).run(null)
                        }
                    assertFalse(SECRET in error.stackTraceToString(), sent)
                }
            }
        }

    @Test
    fun exportWithApprovalTokenSendsOnlyTheToken() =
        runTest {
            core { raw(pack().encodeToByteArray()) }.use { core ->
                core.guestRights.export(GUEST_ID).run("tok")
            }
            val request = requests.single()
            assertEquals("tok", request.headers["X-Approval-Token"])
            assertNull(request.headers["Idempotency-Key"])
        }

    @Test
    fun exportTypedErrors() =
        runTest {
            core { fail(HttpStatusCode.Forbidden, "APPROVAL_REQUIRED", approvalRequired) }.use { core ->
                val error = assertFailsWith<ApiError.ApprovalRequired> { core.guestRights.export(GUEST_ID).run(null) }
                assertEquals("guests.data.export", error.action)
                assertEquals("guests.data.export", error.permission)
                assertEquals("guest:$GUEST_ID", error.resourceRef)
            }
            assertProblem(HttpStatusCode.Conflict, "GUEST_ALREADY_MERGED") { it.guestRights.export(GUEST_ID).run(null) }
            assertProblem(HttpStatusCode.NotFound, "GUEST_NOT_FOUND") { it.guestRights.export(GUEST_ID).run(null) }
        }

    @Test
    fun anonymizeReturnsTheNewVersion() =
        runTest {
            core { json(anonymized(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                val first = core.guestRights.anonymize(GUEST_ID).run(null)
                assertEquals(ETAG, first.etag)
                assertEquals(GuestResponse.Status.ANONYMIZED, first.value.guest.status)
                assertEquals(
                    GUEST_ID,
                    first.value.guest.id
                        .toString(),
                )
                assertEquals(ETAG, first.value.etag)
                core.guestRights.anonymize(GUEST_ID).run("tok")
            }
            assertEquals(2, requests.size)
            requests.forEach {
                assertEquals(HttpMethod.Post, it.method)
                assertEquals("/api/v1/guests/$GUEST_ID/anonymize", it.url.encodedPath)
                assertNull(it.headers["Idempotency-Key"])
                assertNull(it.headers["If-Match"])
                assertTrue(it.hasNoBody())
            }
            assertNull(requests[0].headers["X-Approval-Token"])
            assertEquals("tok", requests[1].headers["X-Approval-Token"])
            core { json(anonymized()) }.use { core ->
                assertEquals(
                    "",
                    core.guestRights
                        .anonymize(GUEST_ID)
                        .run(null)
                        .value.etag,
                )
            }
        }

    @Test
    fun anonymizeTypedErrors() =
        runTest {
            for (code in listOf("GUEST_HAS_ACTIVE_STAY", "GUEST_ANONYMIZED", "GUEST_ALREADY_MERGED")) {
                assertProblem(HttpStatusCode.Conflict, code) { it.guestRights.anonymize(GUEST_ID).run(null) }
            }
            core { fail(HttpStatusCode.Forbidden, "APPROVAL_REQUIRED", approvalRequired) }.use { core ->
                assertFailsWith<ApiError.ApprovalRequired> { core.guestRights.anonymize(GUEST_ID).run(null) }
            }
        }

    @Test
    fun invalidIdIsRefusedBeforeTheNetwork() =
        runTest {
            core { raw(pack().encodeToByteArray()) }.use { core ->
                val export = assertFailsWith<LocalValidationException> { core.guestRights.export("nao-uuid-$SECRET") }
                val anonymize =
                    assertFailsWith<LocalValidationException> { core.guestRights.anonymize("nao-uuid-$SECRET") }
                assertFalse(SECRET in export.message.orEmpty())
                assertFalse(SECRET in anonymize.message.orEmpty())
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun toStringHidesThePackage() {
        val text = GuestDataExport(pack().encodeToByteArray(), true).toString()
        assertFalse(SECRET in text)
        assertFalse(GUEST_ID in text)
        assertFalse("fullName" in text)
    }
}
