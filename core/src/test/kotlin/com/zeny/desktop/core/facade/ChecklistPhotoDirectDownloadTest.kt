package com.zeny.desktop.core.facade

import com.zeny.desktop.core.FakeZenyServer
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PHOTO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"
private const val SIGNATURE = "assinatura-sigilosa"
private const val TWENTY_MB = 20 * 1024 * 1024
private const val STORAGE_HOST = "armazenamento.teste"

/** A URL S3 assinada como o servidor a emite, com a credencial codificada (`%2F`) que a assinatura cobre. */
private const val DIRECT =
    "http://armazenamento.teste:9000/zeny-files/fotos/$PHOTO?X-Amz-Algorithm=AWS4-HMAC-SHA256" +
        "&X-Amz-Credential=AKIA%2F20261127%2Fus-east-1%2Fs3%2Faws4_request&X-Amz-Date=20261127T100000Z" +
        "&X-Amz-Expires=300&X-Amz-SignedHeaders=host&X-Amz-Signature=$SIGNATURE"

/**
 * O download da foto do checklist pela URL direta ao armazenamento (finalidade não sensível): aceita http ou https
 * de qualquer host, sem userinfo; pede a URL como veio, sem o `Authorization` da sessão nem outro cabeçalho do
 * `core`, sem seguir redirecionamento, com teto de 20 MB; a URL nunca aparece em mensagem, causa nem `toString`.
 */
class ChecklistPhotoDirectDownloadTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun signed(url: String) = """{"expiresAt":"2026-11-27T10:05:00Z","url":"$url"}"""

    private fun MockRequestHandleScope.png(size: Int): HttpResponseData =
        respond(ByteArray(size) { 7 }, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))

    /** O servidor devolve [url] no `download-url`; o resto (o armazenamento) responde [storage]. */
    private fun core(
        url: String = DIRECT,
        storage: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { png(4) },
    ): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { request ->
                requests += request
                if (request.url.encodedPath.endsWith("/download-url")) json(signed(url)) else storage(request)
            },
        )

    private fun storageRequests() = requests.filterNot { it.url.encodedPath.endsWith("/download-url") }

    private fun textsOf(error: Throwable): List<String> =
        generateSequence(error) { it.cause }.flatMap { listOfNotNull(it.message, it.toString()) }.toList()

    @Test
    fun aDirectUrlFromAnyHostIsRequestedExactlyAsItCame() =
        runTest {
            val https = DIRECT.replace("http://armazenamento.teste:9000", "https://outro-armazenamento.teste")
            for (url in listOf(DIRECT, https)) {
                requests.clear()
                core(url).use { core ->
                    assertContentEquals(ByteArray(4) { 7 }, core.checklists.downloadPhoto(PHOTO))
                }
                val storage = storageRequests().single()
                assertEquals(url, storage.url.toString(), "a URL assinada foi alterada")
                assertEquals(HttpMethod.Get, storage.method)
            }
        }

    @Test
    fun theStorageGetsNoSessionHeaders() =
        runTest {
            val server = FakeZenyServer()
            server.routes = { json(signed(DIRECT)) }
            val serverHandler =
                server.engine.config.requestHandlers
                    .single()
            val engine =
                MockEngine { request ->
                    if (request.url.host == STORAGE_HOST) {
                        requests += request
                        png(4)
                    } else {
                        serverHandler(request)
                    }
                }
            ZenyCore(checkNotNull(ServerUrl.parse("http://servidor.teste")), MemorySettings(), engine).use { core ->
                core.session.login("maria", "segredo")
                core.checklists.downloadPhoto(PHOTO)
            }

            val downloadUrl = server.requests.single { it.url.encodedPath.endsWith("/download-url") }
            assertNotNull(server.authorizationOf(downloadUrl), "o download-url saiu sem a sessão")
            val storage = requests.single()
            assertNull(storage.headers[HttpHeaders.Authorization], "o Authorization da sessão foi ao armazenamento")
            for (name in listOf("X-Approval-Token", "Idempotency-Key")) assertNull(storage.headers[name], name)
            assertFalse(
                storage.headers
                    .getAll(HttpHeaders.Accept)
                    .orEmpty()
                    .any { "json" in it },
                "o Accept do core foi ao armazenamento",
            )
        }

    @Test
    fun aRedirectIsNotFollowed() =
        runTest {
            core(storage = { request ->
                if (request.url.host == STORAGE_HOST) {
                    respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "http://outro.teste/foto"))
                } else {
                    png(4)
                }
            }).use { core ->
                assertFailsWith<ApiError> { core.checklists.downloadPhoto(PHOTO) }
            }

            assertEquals(listOf(STORAGE_HOST), storageRequests().map { it.url.host }, "o 3xx foi seguido")
        }

    @Test
    fun theBodyIsCappedAtTwentyMegabytes() =
        runTest {
            core(storage = { png(TWENTY_MB) }).use { core ->
                assertEquals(TWENTY_MB, core.checklists.downloadPhoto(PHOTO).size, "teto de 20 MB, inclusivo")
            }
            core(storage = { png(TWENTY_MB + 1) }).use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.checklists.downloadPhoto(PHOTO) }
            }
        }

    @Test
    fun anUnacceptableUrlIsIncompatibleWithoutTheUrl() =
        runTest {
            val refused =
                listOf(
                    "ftp://armazenamento.teste/zeny-files/$PHOTO?X-Amz-Signature=$SIGNATURE",
                    "file:///etc/zeny-files/$PHOTO?X-Amz-Signature=$SIGNATURE",
                    "http://usuario:senha@armazenamento.teste/zeny-files/$PHOTO?X-Amz-Signature=$SIGNATURE",
                    "http://[armazenamento/zeny-files/$PHOTO?X-Amz-Signature=$SIGNATURE",
                    "/zeny-files/$PHOTO?X-Amz-Signature=$SIGNATURE",
                    "http:///zeny-files/$PHOTO?X-Amz-Signature=$SIGNATURE",
                )
            for (url in refused) {
                requests.clear()
                core(url).use { core ->
                    val error =
                        assertFailsWith<ApiError.IncompatibleResponse>(url) { core.checklists.downloadPhoto(PHOTO) }
                    val texts = textsOf(error)
                    assertTrue(texts.none { SIGNATURE in it || "X-Amz" in it || "senha" in it }, "$texts")
                }
                assertTrue(storageRequests().isEmpty(), "pediu a URL recusada: $url")
            }
        }

    @Test
    fun aStorageFailureKeepsOnlyTheClassName() =
        runTest {
            core(storage = { request -> throw HttpRequestTimeoutException(request.url.toString(), 1L) }).use { core ->
                val error = assertFailsWith<ApiError.Network> { core.checklists.downloadPhoto(PHOTO) }
                val texts = textsOf(error)
                assertTrue(texts.none { SIGNATURE in it || "X-Amz" in it || STORAGE_HOST in it }, "$texts")
            }
        }

    /** Os anexos de hóspede (sensíveis) continuam só com a `…/content?token=`: a URL direta é recusada. */
    @Test
    fun guestAttachmentsStillRefuseTheDirectUrl() =
        runTest {
            core().use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.guestAttachments.download(PHOTO) }
            }
            assertTrue(storageRequests().isEmpty(), "o anexo de hóspede baixou pela URL direta")
        }
}
