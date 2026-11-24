package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.close
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val GUEST_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val SECRET = "Fulana Fictícia"

/** Ataque ao pacote exportado: formas do corpo que o `hasAttachments` e a validação não podem confundir. */
class GuestRightsFacadeAtaqueTest {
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

    private fun MockRequestHandleScope.raw(body: String): HttpResponseData =
        respond(body.encodeToByteArray(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))

    private suspend fun export(body: String): GuestDataExport =
        core { raw(body) }.use { core ->
            val action = core.guestRights.export(GUEST_ID)
            action.run(null).value
        }

    @Test
    fun hasAttachmentsIsFalseWhenAttachmentsIsAbsentOrNotAnArray() =
        runTest {
            val bodies =
                listOf(
                    """{"guestId":"$GUEST_ID"}""",
                    """{"guestId":"$GUEST_ID","attachments":null}""",
                    """{"guestId":"$GUEST_ID","attachments":"x"}""",
                    """{"guestId":"$GUEST_ID","attachments":{"a":1}}""",
                    """{"guestId":"$GUEST_ID","attachments":[]}""",
                )
            for (body in bodies) {
                val result = export(body)
                assertFalse(result.hasAttachments, body)
                assertContentEquals(body.encodeToByteArray(), result.json, body)
            }
        }

    @Test
    fun hasAttachmentsIsTrueForANonEmptyArray() =
        runTest {
            assertTrue(export("""{"guestId":"$GUEST_ID","attachments":[{"fileId":"x"}]}""").hasAttachments)
        }

    @Test
    fun nullOrNonStringGuestIdIsIncompatible() =
        runTest {
            val bodies =
                listOf(
                    """{"guestId":null,"x":"$SECRET"}""",
                    """{"guestId":true}""",
                    """{"guestId":["a"]}""",
                    """{"guestId":{"a":1}}""",
                    """{"guestid":"$GUEST_ID"}""",
                )
            for (body in bodies) {
                val error = assertFailsWith<ApiError.IncompatibleResponse>(body) { export(body) }
                assertFalse(SECRET in error.stackTraceToString(), body)
            }
        }

    @Test
    fun deeplyNestedBodyIsIncompatibleOrKeptButNeverCrashes() =
        runTest {
            val body = """{"guestId":"$GUEST_ID","a":""" + "[".repeat(200_000) + "]".repeat(200_000) + "}"
            val outcome = runCatching { export(body) }
            outcome.exceptionOrNull()?.let { assertIs<ApiError.IncompatibleResponse>(it) }
        }

    @Test
    fun connectionDroppedMidBodyIsNetworkNeverPartialBytes() =
        runTest {
            val channel = ByteChannel()
            channel.writeFully("""{"guestId":"$GUEST_ID","sections":[{"data":"$SECRET""".encodeToByteArray())
            channel.flush()
            channel.close(IOException("conexao caiu $SECRET"))
            core { respond(channel, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) }
                .use { core ->
                    val error = assertFailsWith<ApiError.Network> { core.guestRights.export(GUEST_ID).run(null) }
                    assertFalse(SECRET in error.userMessage)
                }
        }

    @Test
    fun unauthorizedOnTheBytesPathIsATypedErrorWithoutTheBody() =
        runTest {
            core {
                respond(
                    """{"code":"UNAUTHENTICATED","detail":"$SECRET"}""",
                    HttpStatusCode.Unauthorized,
                    headersOf(HttpHeaders.ContentType, "application/problem+json"),
                )
            }.use { core ->
                val error = assertFailsWith<ApiError> { core.guestRights.export(GUEST_ID).run("tok-secreto") }
                assertFalse(error is ApiError.IncompatibleResponse || error is ApiError.Network, "$error")
                assertFalse("tok-secreto" in error.stackTraceToString())
                assertEquals(1, requests.size, "repetiu sozinha a exportação")
            }
        }
}
