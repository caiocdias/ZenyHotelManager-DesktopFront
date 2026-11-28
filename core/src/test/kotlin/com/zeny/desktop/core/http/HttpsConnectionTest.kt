package com.zeny.desktop.core.http

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.downloadSigned
import com.zeny.desktop.core.realtime.ConnectionItem
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.realtime.StreamConnection
import com.zeny.desktop.sdk.client.FilesApi
import com.zeny.desktop.sdk.client.MetaApi
import com.zeny.desktop.sdk.client.StreamApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.uuid.Uuid

/**
 * O núcleo HTTP, o SSE e o download de PDF contra um servidor TLS de teste em `127.0.0.1`. Os casos "confiável" injetam
 * um `SSLContext` que confia só na CA de teste; os de recusa usam o engine `Java` sem configuração, como a produção.
 */
class HttpsConnectionTest {
    private val certificateMessage =
        "O certificado do servidor não é válido para este endereço ou não é confiável. " +
            "Confira o endereço e a data e a hora deste computador."

    private fun trustingEngine(): HttpClientEngine =
        Java.create { config { sslContext(TestPki.contextTrustingOnlyTheTestCa()) } }

    private fun <T> withServer(
        keystore: Path,
        engine: HttpClientEngine,
        block: suspend (server: TestTlsServer, http: HttpClient) -> T,
    ): T =
        zenyTlsServer(keystore).use { server ->
            createCoreHttpClient(engine).use { http ->
                runBlocking { withTimeout(TIMEOUT_MILLIS) { block(server, http) } }
            }
        }

    private suspend fun version(
        server: TestTlsServer,
        http: HttpClient,
    ) = ApiExecutor().execute { MetaApi(ogenBase(http, server.baseUrl)).getServerVersion(it.headers) }.value

    private fun assertRefused(
        keystore: Path,
        engine: HttpClientEngine,
    ) = withServer(keystore, engine) { server, http ->
        val error = assertFailsWith<ApiError.Network> { version(server, http) }
        assertEquals(certificateMessage, error.userMessage)
    }

    @Test
    fun apiCallWorksOverHttps() {
        withServer(TestPki.valid, trustingEngine()) { server, http ->
            assertEquals("1.4.2", version(server, http).version)
        }
    }

    @Test
    fun sseEventArrivesOverHttps() {
        withServer(TestPki.valid, trustingEngine()) { server, http ->
            val stream = StreamApi(ogenBase(http, server.baseUrl))
            val message =
                StreamConnection(stream, setOf("rooms"), null)
                    .run()
                    .first { it is ConnectionItem.Event && it.event is RealtimeEvent.Message }
            assertEquals(
                RealtimeEvent.Message("rooms", "rooms.room-status", "r-1", 3),
                (message as ConnectionItem.Event).event,
            )
        }
    }

    @Test
    fun pdfDownloadWorksOverHttps() {
        withServer(TestPki.valid, trustingEngine()) { server, http ->
            val files = FilesApi(ogenBase(http, server.baseUrl))
            val response = downloadSigned(files, ApiExecutor(), Uuid.random(), MAX_PDF_BYTES)
            assertEquals("%PDF-", String(response.bytes.copyOf(5)))
            assertEquals(PDF_BYTES.toList(), response.bytes.toList())
        }
    }

    @Test
    fun selfSignedCertificateIsRefusedByTheDefaultChain() {
        assertRefused(TestPki.selfSigned, Java.create())
    }

    @Test
    fun certificateForAnotherHostIsRefused() {
        assertRefused(TestPki.otherHost, trustingEngine())
    }

    @Test
    fun expiredCertificateIsRefusedWithTheCertificateMessage() {
        assertRefused(TestPki.expired, trustingEngine())
    }

    private companion object {
        const val TIMEOUT_MILLIS = 30_000L
        const val MAX_PDF_BYTES = 1024L * 1024L
    }
}
