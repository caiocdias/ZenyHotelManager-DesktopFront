package com.zeny.desktop.core.http

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.downloadSignedOrDirect
import com.zeny.desktop.sdk.client.FilesApi
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.runBlocking
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.uuid.Uuid

/** A URL direta ao armazenamento com certificado inválido mostra a mensagem de certificado, sem vazar a URL. */
class HttpsStorageCertificateTest {
    private val certificateMessage =
        "O certificado do servidor não é válido para este endereço ou não é confiável. " +
            "Confira o endereço e a data e a hora deste computador."

    private fun refused(storageKeystore: Path): ApiError.Network {
        val engine = Java.create { config { sslContext(TestPki.contextTrustingOnlyTheTestCa()) } }
        val store = TestTlsServer(storageKeystore) { exchange, _ -> exchange.reply(200, "image/png", ByteArray(4)) }
        return store.use {
            val direct = "${store.baseUrl}/bucket/object?X-Sig=segredo-da-assinatura"
            val api =
                TestTlsServer(TestPki.valid) { exchange, _ ->
                    val body = """{"expiresAt":"2026-11-27T10:05:00Z","url":"$direct"}"""
                    exchange.reply(200, "application/json", body.toByteArray())
                }
            api.use {
                createCoreHttpClient(engine).use { http ->
                    createStorageHttpClient(engine).use { storage ->
                        val files = FilesApi(ogenBase(http, api.baseUrl))
                        runBlocking {
                            assertFailsWith<ApiError.Network> {
                                downloadSignedOrDirect(files, ApiExecutor(), storage, Uuid.random(), MAX_BYTES)
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun directStorageUrlForAnotherHostShowsTheCertificateMessage() {
        assertEquals(certificateMessage, refused(TestPki.otherHost).userMessage)
    }

    @Test
    fun directStorageUrlWithSelfSignedCertificateShowsTheCertificateMessageWithoutTheSignature() {
        val error = refused(TestPki.selfSigned)
        assertEquals(certificateMessage, error.userMessage)
        val texts = generateSequence<Throwable>(error) { it.cause }.flatMap { listOfNotNull(it.message, it.toString()) }
        assertFalse(texts.any { it.contains("segredo-da-assinatura") })
    }

    private companion object {
        const val MAX_BYTES = 1024L * 1024L
    }
}
