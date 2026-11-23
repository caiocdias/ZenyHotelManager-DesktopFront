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
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val GUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a11"
private const val FILE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f11"
private const val PHOTO_PURPOSE = "guests.id-document-photo"
private const val ACCESS_TOKEN = "A-ATAQUE"
private const val SESSION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c11"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c12"
private val BYTES = "conteudo-ficticio-de-ataque".encodeToByteArray()

/**
 * Ataque à `GuestAttachmentsFacade`: o envio que dá certo e o vínculo que falha, o conflito do `clientFileId`, a URL
 * assinada inválida, o `401` do conteúdo público (que não encerra a sessão), a falha de rede sem o token e os tokens
 * com caracteres reservados. Só dados fictícios.
 */
class GuestAttachmentsFacadeAtaqueTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()
    private val bodies = CopyOnWriteArrayList<String>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-ataque"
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

    private val uploaded =
        """{"contentType":"image/png","createdAt":"2026-11-20T09:59:00Z","id":"$FILE","purpose":"$PHOTO_PURPOSE",
        "sensitive":true,"sizeBytes":27}"""

    private fun signed(url: String) = """{"expiresAt":"2026-11-20T10:05:00Z","url":"$url"}"""

    private fun MockRequestHandleScope.login(request: HttpRequestData): HttpResponseData? =
        when (request.url.encodedPath) {
            "/api/v1/auth/login" -> {
                json(
                    """{"accessToken":"$ACCESS_TOKEN","accessTokenExpiresAt":"2026-11-20T13:15:00Z",
                    "passwordChangeRequired":false,"refreshToken":"R-ATAQUE",
                    "refreshTokenExpiresAt":"2026-12-20T13:00:00Z","sessionId":"$SESSION",
                    "tokenType":"Bearer","userId":"$USER"}""",
                )
            }

            "/api/v1/auth/me" -> {
                json(
                    """{"login":"ana.teste","name":"Ana Teste","permissions":[],"roles":[],""" +
                        """"sessionId":"$SESSION","userId":"$USER"}""",
                )
            }

            else -> {
                null
            }
        }

    private fun MockRequestHandleScope.content(
        request: HttpRequestData,
        url: String,
    ): HttpResponseData =
        if (request.url.encodedPath.endsWith("/download-url")) {
            json(signed(url))
        } else {
            respond(BYTES, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))
        }

    private val clientFileIdPart = Regex("name=\"?clientFileId\"?\\r\\n(?:[^\\r\\n]+\\r\\n)*\\r\\n([^\\r\\n]*)\\r\\n")

    private fun clientFileIds(): List<String> =
        bodies
            .filterIndexed { i, _ -> requests[i].url.encodedPath == "/api/v1/files" }
            .map { body -> checkNotNull(clientFileIdPart.find(body)).groupValues[1] }

    @Test
    fun attachRefusedAfterASuccessfulUploadIsTypedAndTheRetryReusesTheClientFileId() =
        runTest {
            val attachAnswers =
                ArrayDeque(
                    listOf(
                        HttpStatusCode.UnprocessableEntity to "GUEST_ATTACHMENT_INVALID",
                        HttpStatusCode.Conflict to "GUEST_PROFILE_NOT_ACTIVE",
                    ),
                )
            core { request ->
                if (request.url.encodedPath == "/api/v1/files") {
                    json(uploaded)
                } else {
                    val (status, code) = attachAnswers.removeFirst()
                    problem(status, code)
                }
            }.use { core ->
                val intent = AttachmentIntent()
                val input = AttachmentUpload(PHOTO_PURPOSE, "png", BYTES)
                val invalid =
                    assertFailsWith<ApiError.Problem> { core.guestAttachments.upload(GUEST, input, intent) }
                assertEquals(422, invalid.status)
                assertEquals("GUEST_ATTACHMENT_INVALID", invalid.code)
                assertEquals("O anexo do hóspede é inválido.", invalid.userMessage)
                val conflict =
                    assertFailsWith<ApiError.Problem> { core.guestAttachments.upload(GUEST, input, intent) }
                assertEquals(409, conflict.status)
            }
            val ids = clientFileIds()
            assertEquals(2, ids.size)
            assertEquals(ids[0], ids[1], "a nova tentativa da mesma intenção reusa o clientFileId")
            assertEquals(4, requests.size, "cada tentativa envia e vincula")
        }

    @Test
    fun clientFileIdConflictIsTypedAndNothingIsAttached() =
        runTest {
            core { problem(HttpStatusCode.Conflict, "CLIENT_FILE_ID_CONFLICT") }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> {
                        core.guestAttachments.upload(
                            GUEST,
                            AttachmentUpload(PHOTO_PURPOSE, "jpg", BYTES),
                            AttachmentIntent(),
                        )
                    }
                assertEquals(409, error.status)
                assertEquals("CLIENT_FILE_ID_CONFLICT", error.code)
                assertEquals("Este identificador de arquivo já foi usado com outro conteúdo.", error.userMessage)
            }
            assertEquals(listOf("/api/v1/files"), requests.map { it.url.encodedPath }, "sem vínculo depois da recusa")
        }

    @Test
    fun invalidDownloadUrlIsTyped() =
        runTest {
            val url = "http://servidor.teste/api/v1/files/$FILE/content?token=abc"
            core { request ->
                if (request.url.encodedPath.endsWith("/download-url")) {
                    json(signed(url))
                } else {
                    problem(HttpStatusCode.Forbidden, "DOWNLOAD_URL_INVALID")
                }
            }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.guestAttachments.download(FILE) }
                assertEquals(403, error.status)
                assertEquals("DOWNLOAD_URL_INVALID", error.code)
                assertEquals("O link de download é inválido.", error.userMessage)
            }
        }

    @Test
    fun unauthorizedOnThePublicContentDoesNotEndTheSession() =
        runTest {
            val url = "http://servidor.teste/api/v1/files/$FILE/content?token=abc"
            core { request ->
                login(request) ?: if (request.url.encodedPath.endsWith("/download-url")) {
                    json(signed(url))
                } else {
                    problem(HttpStatusCode.Unauthorized, "UNAUTHENTICATED")
                }
            }.use { core ->
                core.session.login("ana.teste", "senha-longa-123")
                val error = assertFailsWith<ApiError> { core.guestAttachments.download(FILE) }
                assertFalse(error is ApiError.SessionEnded, "o conteúdo público não tem sessão para encerrar: $error")
                assertIs<ApiError.Problem>(error)
                assertTrue(
                    requests.none { it.url.encodedPath.startsWith("/api/v1/auth/refresh") },
                    "o 401 do conteúdo não tenta renovar a sessão",
                )
            }
        }

    @Test
    fun connectionFailureOnTheContentKeepsTheTokenOut() =
        runTest {
            val secret = "TOKEN-ATAQUE-SECRETO"
            val url = "http://servidor.teste/api/v1/files/$FILE/content?token=$secret"
            core { request ->
                if (request.url.encodedPath.endsWith("/download-url")) {
                    json(signed(url))
                } else {
                    throw IOException("falha ao ler ${request.url}")
                }
            }.use { core ->
                val error = assertFailsWith<ApiError.Network> { core.guestAttachments.download(FILE) }
                val texts = mutableListOf(error.toString(), error.userMessage)
                var cause: Throwable? = error
                while (cause != null) {
                    texts += listOfNotNull(cause.message, cause.toString())
                    cause.stackTrace.forEach { texts += it.toString() }
                    cause = cause.cause
                }
                assertTrue(texts.none { secret in it || "token=" in it }, "$texts")
            }
        }

    @Test
    fun reservedCharactersInTheTokenAreDecodedOnceAndSentAsASingleParameter() =
        runTest {
            // O token original é `x&y=z%`: decodificado duas vezes ou partido no `&`, chegaria errado ao servidor.
            val url = "http://outro.teste/api/v1/files/$FILE/content?a=1&token=x%26y%3Dz%25&b=2#token=fragmento"
            core { content(it, url) }.use { core -> core.guestAttachments.download(FILE) }
            val download = requests.last()
            assertEquals("servidor.teste", download.url.host)
            assertEquals(listOf("x&y=z%"), download.url.parameters.getAll("token"))
            assertEquals(setOf("token"), download.url.parameters.names(), "nada além do token vai ao conteúdo")
        }

    @Test
    fun theFirstTokenWinsAndALookalikeParameterIsIgnored() =
        runTest {
            val url = "http://servidor.teste/api/v1/files/$FILE/content?xtoken=falso&token=certo&token=segundo"
            core { content(it, url) }.use { core -> core.guestAttachments.download(FILE) }
            val parameters = requests.last().url.parameters
            assertEquals(listOf("certo"), parameters.getAll("token"))
        }

    @Test
    fun aSignedUrlThatOnlyMentionsTheFileInTheQueryIsIncompatible() =
        runTest {
            val other = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f99"
            val urls =
                listOf(
                    "http://servidor.teste/api/v1/files/$other/content?p=/files/$FILE/content&token=abc",
                    "http://servidor.teste/api/v1/files/$FILE/content/?token=abc",
                    "http://servidor.teste/api/v1/files/$FILE/content#token=abc",
                )
            for (url in urls) {
                requests.clear()
                core { content(it, url) }.use { core ->
                    assertFailsWith<ApiError.IncompatibleResponse>(url) { core.guestAttachments.download(FILE) }
                }
                assertEquals(1, requests.size, "sem pedir o conteúdo: $url")
            }
        }
}
