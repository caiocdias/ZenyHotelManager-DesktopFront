package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpRequestTimeoutException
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
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GUEST_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val FILE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val OTHER_FILE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"
private const val PHOTO = "guests.id-document-photo"
private const val ACCESS = "A-TESTE"
private const val SESSION_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val USER_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val TWENTY_MB = 20 * 1024 * 1024
private val CONTENT = "conteudo-fictício-do-anexo".encodeToByteArray()

/** Anexos do hóspede contra o `MockEngine`; só dados fictícios. */
class GuestAttachmentsFacadeTest {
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

    private fun attachment(
        fileId: String = FILE_ID,
        purpose: String = PHOTO,
    ) = """{"attachedAt":"2026-11-20T10:00:00Z","contentType":"image/jpeg","fileId":"$fileId",
        "guestId":"$GUEST_ID","purpose":"$purpose","sizeBytes":1234,"uploadedAt":"2026-11-20T09:59:00Z"}"""

    private fun file(purpose: String = PHOTO) =
        """{"contentType":"image/jpeg","createdAt":"2026-11-20T09:59:00Z","id":"$FILE_ID","purpose":"$purpose",
        "sensitive":true,"sizeBytes":1234}"""

    /** O login e o `/auth/me` de uma sessão fictícia com o access [ACCESS]; `null` para as outras rotas. */
    private fun MockRequestHandleScope.session(request: HttpRequestData): HttpResponseData? =
        when (request.url.encodedPath) {
            "/api/v1/auth/login" -> {
                json(
                    """{"accessToken":"$ACCESS","accessTokenExpiresAt":"2026-11-20T13:15:00Z",
                    "passwordChangeRequired":false,"refreshToken":"R-TESTE",
                    "refreshTokenExpiresAt":"2026-12-20T13:00:00Z","sessionId":"$SESSION_ID",
                    "tokenType":"Bearer","userId":"$USER_ID"}""",
                )
            }

            "/api/v1/auth/me" -> {
                json(
                    """{"login":"maria.silva","name":"Maria Silva","permissions":[],"roles":[],""" +
                        """"sessionId":"$SESSION_ID","userId":"$USER_ID"}""",
                )
            }

            else -> {
                null
            }
        }

    private fun signed(url: String) = """{"expiresAt":"2026-11-20T10:05:00Z","url":"$url"}"""

    private fun MockRequestHandleScope.binary(
        body: ByteArray,
        contentType: String = "image/png",
    ): HttpResponseData = respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, contentType))

    /** Serve a URL assinada [url] e o conteúdo; o conteúdo só vem pelo caminho do servidor configurado. */
    private fun MockRequestHandleScope.downloadFlow(
        request: HttpRequestData,
        url: String,
    ): HttpResponseData =
        if (request.url.encodedPath.endsWith("/download-url")) {
            json(signed(url))
        } else {
            binary(CONTENT)
        }

    @Test
    fun listDecodesTheAttachments() =
        runTest {
            core { json("""{"items":[${attachment()},${attachment(OTHER_FILE_ID, "guests.futuro")}]}""") }
                .use { core ->
                    val items = core.guestAttachments.attachments(GUEST_ID)
                    assertEquals(2, items.size)
                    val first = items[0]
                    assertEquals(FILE_ID, first.fileId.toString())
                    assertEquals(PHOTO, first.purpose)
                    assertEquals("image/jpeg", first.contentType)
                    assertEquals(1234L, first.sizeBytes)
                    assertEquals("2026-11-20T10:00:00Z", first.attachedAt)
                    assertEquals("guests.futuro", items[1].purpose, "finalidade desconhecida chega como texto")
                    assertFailsWith<IllegalArgumentException> { core.guestAttachments.attachments("nao-uuid") }
                }
            assertEquals(1, requests.size)
            assertEquals(HttpMethod.Get, requests.single().method)
            assertEquals("/api/v1/guests/$GUEST_ID/attachments", requests.single().url.encodedPath)
        }

    @Test
    fun uploadThenAttachReusesTheIntentClientFileId() =
        runTest {
            core { request ->
                if (request.url.encodedPath == "/api/v1/files") json(file()) else json(attachment())
            }.use { core ->
                val intent = AttachmentIntent()
                val input = AttachmentUpload(PHOTO, "JPG", CONTENT)
                val result = core.guestAttachments.upload(GUEST_ID, input, intent)
                assertEquals(FILE_ID, result.fileId.toString())
                core.guestAttachments.upload(GUEST_ID, input, intent)
                core.guestAttachments.upload(GUEST_ID, input, AttachmentIntent())
            }
            assertEquals(6, requests.size)
            val uploads = requests.indices.filter { requests[it].url.encodedPath == "/api/v1/files" }
            val attaches = requests.indices.filter { it !in uploads }
            assertEquals(listOf(0, 2, 4), uploads, "o envio vem antes do vínculo")
            assertTrue(requests.all { it.method == HttpMethod.Post })
            assertTrue(requests.all { it.headers["Idempotency-Key"] == null })
            for (i in attaches) {
                assertEquals("/api/v1/guests/$GUEST_ID/attachments", requests[i].url.encodedPath)
                val fileId =
                    Json
                        .parseToJsonElement(bodies[i])
                        .jsonObject["fileId"]!!
                        .jsonPrimitive.content
                assertEquals(FILE_ID, fileId, "o vínculo usa o fileId devolvido pelo envio")
            }
            val ids = uploads.map { part(bodies[it], "clientFileId") }
            assertEquals(ids[0], ids[1], "a mesma intenção manda o mesmo clientFileId")
            assertNotEquals(ids[0], ids[2], "intenção nova, id novo")
            for (id in ids) {
                val uuid = UUID.fromString(id)
                assertEquals(id, uuid.toString(), "UUID canônico")
                assertEquals(7, uuid.version(), "UUIDv7")
                assertEquals(2, uuid.variant(), "variante RFC 9562 (10)")
            }
            for (i in uploads) {
                val body = bodies[i]
                assertEquals(PHOTO, part(body, "purpose"))
                assertTrue("filename=\"anexo.jpg\"" in body, "nome neutro com a extensão em minúsculas")
                assertEquals(1, Regex("filename=").findAll(body).count())
                assertTrue(CONTENT.decodeToString() in body)
            }
        }

    @Test
    fun uploadNameIsNeutralForEveryAcceptedExtension() =
        runTest {
            core { request ->
                if (request.url.encodedPath == "/api/v1/files") json(file()) else json(attachment())
            }.use { core ->
                val cases =
                    listOf(
                        "guests.id-document-photo" to "jpeg",
                        "guests.minor-authorization-photo" to "Png",
                        "guests.document-pdf" to "pdf",
                    )
                for ((purpose, extension) in cases) {
                    core.guestAttachments.upload(
                        GUEST_ID,
                        AttachmentUpload(purpose, extension, CONTENT),
                        AttachmentIntent(),
                    )
                }
            }
            val names = bodies.filterIndexed { i, _ -> requests[i].url.encodedPath == "/api/v1/files" }
            assertTrue("filename=\"anexo.jpeg\"" in names[0])
            assertTrue("filename=\"anexo.png\"" in names[1])
            assertTrue("filename=\"anexo.pdf\"" in names[2])
        }

    @Test
    fun uploadRefusesPurposeOrExtensionBeforeTheNetwork() =
        runTest {
            core { json(file()) }.use { core ->
                val bad =
                    listOf(
                        AttachmentUpload("hotel.logo", "jpg", CONTENT),
                        AttachmentUpload("", "jpg", CONTENT),
                        AttachmentUpload(PHOTO, "gif", CONTENT),
                        AttachmentUpload(PHOTO, "jpg\"; x=\"", CONTENT),
                        AttachmentUpload(PHOTO, "../pdf", CONTENT),
                        AttachmentUpload(PHOTO, "", CONTENT),
                    )
                for (input in bad) {
                    assertFailsWith<IllegalArgumentException> {
                        core.guestAttachments.upload(GUEST_ID, input, AttachmentIntent())
                    }
                }
                assertFailsWith<IllegalArgumentException> {
                    core.guestAttachments.upload(
                        "nao-uuid",
                        AttachmentUpload(PHOTO, "jpg", CONTENT),
                        AttachmentIntent(),
                    )
                }
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun uploadRefusesAnExtensionThatDoesNotMatchThePurposeBeforeTheNetwork() =
        runTest {
            core { json(file()) }.use { core ->
                val mismatched =
                    listOf(
                        "guests.id-document-photo" to "pdf",
                        "guests.minor-authorization-photo" to "PDF",
                        "guests.document-pdf" to "jpg",
                        "guests.document-pdf" to "jpeg",
                        "guests.document-pdf" to "png",
                    )
                for ((purpose, extension) in mismatched) {
                    assertFailsWith<IllegalArgumentException>("$purpose/$extension") {
                        core.guestAttachments.upload(
                            GUEST_ID,
                            AttachmentUpload(purpose, extension, CONTENT),
                            AttachmentIntent(),
                        )
                    }
                }
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun removeCallsTheRemoveEndpoint() =
        runTest {
            core { respond(ByteArray(0), HttpStatusCode.NoContent) }.use { core ->
                core.guestAttachments.remove(GUEST_ID, FILE_ID)
                assertFailsWith<IllegalArgumentException> { core.guestAttachments.remove(GUEST_ID, "nao-uuid") }
                assertFailsWith<IllegalArgumentException> { core.guestAttachments.remove("nao-uuid", FILE_ID) }
            }
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/guests/$GUEST_ID/attachments/$FILE_ID/remove", request.url.encodedPath)
            assertNull(request.headers["Idempotency-Key"])
        }

    @Test
    fun removeOfAnUnlinkedAttachmentIsTyped() =
        runTest {
            core { problem(HttpStatusCode.NotFound, "GUEST_ATTACHMENT_NOT_FOUND") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.guestAttachments.remove(GUEST_ID, FILE_ID) }
                assertEquals(404, error.status)
                assertEquals("GUEST_ATTACHMENT_NOT_FOUND", error.code)
                assertEquals("O anexo do hóspede não foi encontrado.", error.userMessage)
            }
        }

    @Test
    fun downloadNeverFollowsTheSignedUrlHost() =
        runTest {
            // O token original é `a+b/c=%41`: na URL vem codificado uma vez; decodificar duas vezes daria `A`.
            val url = "https://outro.host.teste:9443/ctx/api/v1/files/$FILE_ID/content?token=a%2Bb%2Fc%3D%2541"
            core { downloadFlow(it, url) }.use { core ->
                val content = core.guestAttachments.download(FILE_ID)
                assertContentEquals(CONTENT, content.bytes)
                assertEquals("image/png", content.contentType)
            }
            assertEquals(2, requests.size)
            val (issue, download) = requests
            assertEquals("/api/v1/files/$FILE_ID/download-url", issue.url.encodedPath)
            assertTrue(requests.all { it.url.host == "servidor.teste" }, "nada vai ao host da URL assinada")
            assertEquals(HttpMethod.Get, download.method)
            assertEquals("/api/v1/files/$FILE_ID/content", download.url.encodedPath)
            assertEquals("a+b/c=%41", download.url.parameters["token"])
        }

    @Test
    fun downloadUrlCarriesTheSessionAndTheContentDoesNot() =
        runTest {
            val url = "http://servidor.teste/api/v1/files/$FILE_ID/content?token=abc"
            core { session(it) ?: downloadFlow(it, url) }.use { core ->
                core.session.login("maria.silva", "senha-longa-123")
                core.guestAttachments.download(FILE_ID)
            }
            val issue = requests.single { it.url.encodedPath == "/api/v1/files/$FILE_ID/download-url" }
            val content = requests.single { it.url.encodedPath == "/api/v1/files/$FILE_ID/content" }
            assertEquals("Bearer $ACCESS", issue.headers[HttpHeaders.Authorization], "a URL assinada exige a sessão")
            assertNull(content.headers[HttpHeaders.Authorization], "o conteúdo é público: o token autoriza")
        }

    @Test
    fun downloadTimeoutKeepsTheTokenAndUrlOutOfTheError() =
        runTest {
            val secret = "TOKEN-SECRETO"
            val url = "http://servidor.teste/api/v1/files/$FILE_ID/content?token=$secret"
            core { request ->
                if (request.url.encodedPath.endsWith("/download-url")) {
                    json(signed(url))
                } else {
                    throw HttpRequestTimeoutException(request.url.toString(), 1L)
                }
            }.use { core ->
                val error = assertFailsWith<ApiError.Network> { core.guestAttachments.download(FILE_ID) }
                val texts = mutableListOf(error.toString(), error.userMessage)
                var cause: Throwable? = error
                while (cause != null) {
                    texts += listOfNotNull(cause.message, cause.toString())
                    cause = cause.cause
                }
                assertTrue(texts.none { secret in it || "servidor.teste" in it || "/content" in it }, "$texts")
            }
        }

    @Test
    fun downloadUrlWithoutTokenOrForAnotherFileIsIncompatible() =
        runTest {
            val secret = "TOKEN-SECRETO"
            val urls =
                listOf(
                    "http://servidor.teste/api/v1/files/$FILE_ID/content",
                    "http://servidor.teste/api/v1/files/$FILE_ID/content?token=",
                    "http://servidor.teste/api/v1/files/$FILE_ID/content?outro=$secret",
                    "http://servidor.teste/api/v1/files/$OTHER_FILE_ID/content?token=$secret",
                    "http://servidor.teste/api/v1/files/$FILE_ID/outra-coisa?token=$secret",
                    "http://servidor.teste/api/v1/files/$FILE_ID/content?token=$secret%ZZ",
                    "não é uma url $secret",
                )
            for (url in urls) {
                requests.clear()
                core { downloadFlow(it, url) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.IncompatibleResponse>(url) { core.guestAttachments.download(FILE_ID) }
                    val texts = listOfNotNull(error.message, error.userMessage, error.cause?.message, error.toString())
                    assertTrue(texts.none { secret in it || "servidor.teste" in it }, "$texts")
                }
                assertEquals(1, requests.size, "sem seguir a URL: $url")
            }
            assertFailsWith<IllegalArgumentException> {
                core { downloadFlow(it, "") }.use { it.guestAttachments.download("nao-uuid") }
            }
        }

    @Test
    fun downloadOverTwentyMegabytesIsIncompatible() =
        runTest {
            val url = "http://servidor.teste/api/v1/files/$FILE_ID/content?token=abc"
            core { request ->
                if (request.url.encodedPath.endsWith("/download-url")) {
                    json(signed(url))
                } else {
                    binary(
                        ByteArray(TWENTY_MB + 1),
                    )
                }
            }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.guestAttachments.download(FILE_ID) }
            }
            core { request ->
                if (request.url.encodedPath.endsWith(
                        "/download-url",
                    )
                ) {
                    json(signed(url))
                } else {
                    binary(ByteArray(TWENTY_MB))
                }
            }.use { core ->
                assertEquals(
                    TWENTY_MB,
                    core.guestAttachments
                        .download(FILE_ID)
                        .bytes.size,
                    "o teto é inclusivo",
                )
            }
        }

    @Test
    fun expiredDownloadUrlIsTyped() =
        runTest {
            val url = "http://servidor.teste/api/v1/files/$FILE_ID/content?token=abc"
            core { request ->
                if (request.url.encodedPath.endsWith("/download-url")) {
                    json(signed(url))
                } else {
                    problem(HttpStatusCode.Forbidden, "DOWNLOAD_URL_EXPIRED")
                }
            }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.guestAttachments.download(FILE_ID) }
                assertEquals(403, error.status)
                assertEquals("DOWNLOAD_URL_EXPIRED", error.code)
                assertEquals("O link de download expirou. Peça um novo.", error.userMessage)
            }
        }

    @Test
    fun toStringHidesBytesAndIds() {
        val bytes = "SEGREDO-DO-ARQUIVO".encodeToByteArray()
        val intent = AttachmentIntent()
        val texts =
            listOf(
                AttachmentUpload(PHOTO, "jpg", bytes).toString(),
                intent.toString(),
                AttachmentContent(bytes, "image/png").toString(),
            )
        for (text in texts) {
            assertFalse("SEGREDO" in text, text)
            assertFalse(intent.clientFileId in text, text)
            assertFalse(bytes.contentToString() in text, text)
        }
    }

    /** O valor do campo [name] do multipart. */
    private fun part(
        body: String,
        name: String,
    ): String {
        val match = Regex("name=\"?$name\"?\\r\\n(?:[^\\r\\n]+\\r\\n)*\\r\\n([^\\r\\n]*)\\r\\n").find(body)
        return checkNotNull(match) { "campo $name ausente" }.groupValues[1]
    }
}
