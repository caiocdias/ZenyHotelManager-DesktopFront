package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

private const val LEAK = "zpw_vazou-no-erro-8812"

/** Ataques do testador à fachada de provedores: segredo no erro, limites do segredo e valores extensíveis. */
class PaymentProvidersFacadeAtaqueTest {
    private val bodies = CopyOnWriteArrayList<String>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun core(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { request ->
                bodies += request.body.toByteArray().decodeToString()
                handler(request)
            },
        )

    private fun update(secret: String?) = PaymentProviderUpdate(true, PaymentEnvironment.HOMOLOGATION, null, secret)

    private val settingsJson =
        """{"clientId":null,"code":"FAKE_PSP","enabled":true,"environment":"HOMOLOGATION","secretSet":true,"webhookSecretSet":false}"""

    @Test
    fun clientSecretAtTheLimitIsSentVerbatimAndOneOverIsRefused() =
        runTest {
            core { json(settingsJson, HttpStatusCode.OK, HttpHeaders.ETag to "\"2\"") }.use { core ->
                val padded = " " + "a".repeat(498) + " "
                core.paymentProviders.updateSettings("FAKE_PSP", update(padded), "\"1\"")
                val sent =
                    Json
                        .parseToJsonElement(bodies.single())
                        .jsonObject["clientSecret"]
                        ?.jsonPrimitive
                        ?.content
                assertEquals(padded, sent)
                assertFailsWith<LocalValidationException> {
                    core.paymentProviders.updateSettings("FAKE_PSP", update("a".repeat(501)), "\"1\"")
                }
                assertEquals(1, bodies.size)
            }
        }

    @Test
    fun malformedWebhookSecretResponseDoesNotLeakTheSecretInTheError() =
        runTest {
            core { json("""{"secret":"$LEAK","oops":""", HttpStatusCode.OK, HttpHeaders.ETag to "\"2\"") }.use { core ->
                val failure =
                    runCatching { core.paymentProviders.generateWebhookSecret("FAKE_PSP", "\"1\"") }.exceptionOrNull()
                val text = failure?.let { "$it ${it.message} ${it.cause} ${it.cause?.message}" }.orEmpty()
                assertFalse(text.contains(LEAK), "o erro vaza o segredo: $text")
            }
        }

    @Test
    fun unknownExtensibleValuesAndBlankCursorPassThrough() =
        runTest {
            @Suppress("MaxLineLength")
            val item =
                """{"attempts":1,"createdAt":"2026-11-10T12:00:00Z","id":"0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c31","inFlight":false,"intentId":"0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c32","lastFailure":"NOVO_MOTIVO","nextAttemptAt":"2026-11-10T12:05:00Z","operation":"NOVA_OPERACAO","provider":"FAKE_PSP","status":"ARCHIVED","updatedAt":"2026-11-10T12:01:00Z"}"""
            core { json("""{"items":[$item],"nextCursor":""}""", HttpStatusCode.OK) }.use { core ->
                val page = core.paymentProviders.requests(null, null)
                assertEquals("ARCHIVED", page.items.single().status)
                assertEquals("NOVA_OPERACAO", page.items.single().operation)
                assertEquals("NOVO_MOTIVO", page.items.single().lastFailure)
                assertNull(page.nextCursor)
            }
        }
}
