package com.zeny.desktop.core.http

import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.downloadSignedOrDirect
import com.zeny.desktop.core.realtime.ConnectionItem
import com.zeny.desktop.core.realtime.StreamConnection
import com.zeny.desktop.sdk.client.FilesApi
import com.zeny.desktop.sdk.client.MetaApi
import com.zeny.desktop.sdk.client.StreamApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.java.Java
import io.ktor.client.plugins.DefaultRequest
import io.ktor.client.request.header
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** Ataques ao contrato de TLS da M7 E16: redirecionamento, URL direta ao armazenamento, SSE, mensagem e `http://`. */
class HttpsConnectionAtaqueTest {
    private val certificateMessage =
        "O certificado do servidor não é válido para este endereço ou não é confiável. " +
            "Confira o endereço e a data e a hora deste computador."
    private val networkMessage = "Não foi possível falar com o servidor. Confira o endereço e a rede."

    private fun trustingEngine(): HttpClientEngine =
        Java.create { config { sslContext(TestPki.contextTrustingOnlyTheTestCa()) } }

    private fun <T> run(block: suspend () -> T): T = runBlocking { withTimeout(TIMEOUT_MILLIS) { block() } }

    /** API válida cuja URL de download aponta (fora de `/files/<id>/content`) para [target]. */
    private fun apiPointingTo(target: String): TestTlsServer =
        TestTlsServer(TestPki.valid) { exchange, _ ->
            if (exchange.requestURI.path.endsWith("/download-url")) {
                val body = """{"expiresAt":"2026-11-27T10:05:00Z","url":"$target/blob/pdf?X-Sig=segredo-assinatura"}"""
                exchange.reply(200, "application/json", body.toByteArray())
            } else {
                exchange.reply(404, "text/plain", ByteArray(0))
            }
        }

    private fun directDownload(
        target: TestTlsServer,
        engine: HttpClientEngine,
    ): Result<*> =
        apiPointingTo(target.baseUrl).use { api ->
            createCoreHttpClient(engine).use { http ->
                createStorageHttpClient(engine).use { storage ->
                    run {
                        runCatching {
                            downloadSignedOrDirect(
                                FilesApi(ogenBase(http, api.baseUrl)),
                                ApiExecutor(),
                                storage,
                                Uuid.random(),
                                MAX_BYTES,
                            )
                        }
                    }
                }
            }
        }

    private suspend fun fetchVersion(
        http: HttpClient,
        base: String,
    ) = ApiExecutor().execute { MetaApi(ogenBase(http, base)).getServerVersion(it.headers) }

    @Test
    fun directStorageUrlOverHttpsWithValidCertificateReachesTheStorage() {
        zenyTlsServer(TestPki.valid).use { storageServer ->
            // /blob/pdf cai no 404 do servidor de teste: o pedido chegou ao armazenamento por TLS, sem erro de rede
            val error = directDownload(storageServer, trustingEngine()).exceptionOrNull()
            assertFalse(error is ApiError.Network, "falha de rede/TLS com certificado válido: $error")
        }
    }

    @Test
    fun directStorageUrlWithSelfSignedCertificateIsRefusedWithoutLeakingTheSignature() {
        zenyTlsServer(TestPki.selfSigned).use { storageServer ->
            val error = directDownload(storageServer, trustingEngine()).exceptionOrNull()
            assertTrue(error is ApiError.Network, "esperava Network, veio $error")
            val texts = generateSequence<Throwable>(error) { it.cause }.joinToString { it.toString() }
            assertFalse("segredo-assinatura" in texts, "a assinatura vazou: $texts")
        }
    }

    @Test
    fun directStorageUrlForAnotherHostIsRefused() {
        zenyTlsServer(TestPki.otherHost).use { storageServer ->
            val error = directDownload(storageServer, trustingEngine()).exceptionOrNull()
            assertTrue(error is ApiError.Network, "esperava Network, veio $error")
        }
    }

    @Test
    fun sseOverSelfSignedCertificateNeverDeliversAnEvent() {
        zenyTlsServer(TestPki.selfSigned).use { server ->
            createCoreHttpClient(Java.create()).use { http ->
                val item =
                    run {
                        StreamConnection(StreamApi(ogenBase(http, server.baseUrl)), setOf("rooms"), null)
                            .run()
                            .first()
                    }
                assertFalse(item is ConnectionItem.Event, "evento recebido por canal sem certificado válido: $item")
            }
        }
    }

    @Test
    fun redirectToAnotherHostIsNotFollowedAndAuthorizationDoesNotLeak() {
        val seenByTarget = CopyOnWriteArrayList<String?>()
        TestTlsServer(TestPki.valid) { exchange, _ ->
            seenByTarget += exchange.requestHeaders.getFirst("Authorization")
            exchange.reply(200, "application/json", "{}".toByteArray())
        }.use { target ->
            TestTlsServer(TestPki.valid) { exchange, _ ->
                exchange.responseHeaders.add("Location", "${target.baseUrl}/api/v1/meta/version")
                exchange.sendResponseHeaders(302, -1)
            }.use { origin ->
                createCoreHttpClient(trustingEngine()) {
                    install(DefaultRequest) { header("Authorization", "Bearer token-secreto") }
                }.use { http ->
                    run {
                        assertFailsWith<ApiError> {
                            fetchVersion(http, origin.baseUrl)
                        }
                    }
                }
            }
        }
        assertEquals(emptyList(), seenByTarget, "o redirecionamento foi seguido")
    }

    @Test
    fun redirectFromHttpsToPlainHttpIsNotFollowed() {
        val plainHits = CopyOnWriteArrayList<String?>()
        val plain = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        plain.createContext("/") { ex ->
            plainHits += ex.requestHeaders.getFirst("Authorization")
            ex.sendResponseHeaders(200, -1)
            ex.close()
        }
        plain.start()
        try {
            TestTlsServer(TestPki.valid) { exchange, _ ->
                exchange.responseHeaders.add("Location", "http://127.0.0.1:${plain.address.port}/x")
                exchange.sendResponseHeaders(301, -1)
            }.use { origin ->
                createCoreHttpClient(trustingEngine()) {
                    install(DefaultRequest) { header("Authorization", "Bearer token-secreto") }
                }.use { http ->
                    run {
                        assertFailsWith<ApiError> {
                            fetchVersion(http, origin.baseUrl)
                        }
                    }
                }
            }
        } finally {
            plain.stop(0)
        }
        assertEquals(emptyList(), plainHits, "o downgrade https->http foi seguido")
    }

    @Test
    fun sseAndSignedDownloadFailuresNeverEchoUrlOrTokenInUserFacingText() {
        zenyTlsServer(TestPki.selfSigned).use { server ->
            val port = server.baseUrl.substringAfterLast(':')
            createCoreHttpClient(Java.create()).use { http ->
                val items =
                    run {
                        StreamConnection(StreamApi(ogenBase(http, server.baseUrl)), setOf("rooms"), null)
                            .run()
                            .take(2)
                            .toList()
                    }
                val failure =
                    run {
                        runCatching {
                            com.zeny.desktop.core.facade.downloadSigned(
                                FilesApi(ogenBase(http, server.baseUrl)),
                                ApiExecutor(),
                                Uuid.random(),
                                MAX_BYTES,
                            )
                        }.exceptionOrNull()
                    }
                val texts = items.map { it.toString() } + listOf(failure?.message.orEmpty(), failure.toString())
                texts.forEach { text ->
                    assertFalse("127.0.0.1" in text || ":$port" in text || "token" in text, "eco de URL/token: $text")
                    assertFalse("PKIX" in text || "unable to find" in text, "eco da causa do TLS: $text")
                }
            }
        }
    }

    @Test
    fun plainHttpStillWorks() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val body = """{"apiVersion":"v1","application":"zeny-hotel-manager","version":"9.9.9"}""".toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            createCoreHttpClient(Java.create()).use { http ->
                val base = "http://127.0.0.1:${server.address.port}"
                val version =
                    run { fetchVersion(http, base).value.version }
                assertEquals("9.9.9", version)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun certificateMessageNeverCarriesTheCauseText() {
        val leaky = SSLHandshakeException("PKIX path building failed: segredo.interno.exemplo CN=Zeny senha=abc")
        val error = ApiError.Network(leaky)
        assertEquals(certificateMessage, error.userMessage)
        assertFalse("segredo" in error.message.orEmpty() || "PKIX" in error.message.orEmpty())
    }

    @Test
    fun certificateFailureDeepInTheCauseChainIsRecognised() {
        val wrapped = RuntimeException("a", IllegalStateException("b", SSLHandshakeException("c")))
        assertEquals(certificateMessage, ApiError.Network(wrapped).userMessage)
    }

    @Test
    fun plainConnectionFailureKeepsTheNetworkMessage() {
        assertEquals(networkMessage, ApiError.Network(java.net.ConnectException("refused")).userMessage)
        assertEquals(networkMessage, ApiError.Network(SSLException("Connection reset")).userMessage)
    }

    @Test
    fun selfReferencingCauseChainTerminates() {
        val loop =
            object : Exception("laco") {
                override val cause: Throwable get() = this
            }
        assertEquals(networkMessage, ApiError.Network(loop).userMessage)
    }

    private companion object {
        const val TIMEOUT_MILLIS = 30_000L
        const val MAX_BYTES = 1024L * 1024L
    }
}
