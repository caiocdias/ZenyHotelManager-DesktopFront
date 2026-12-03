package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ENVIRONMENT_CHANGE = "PAYMENT_PROVIDER_SECRET_REQUIRED_FOR_ENVIRONMENT_CHANGE"
private const val ETAG = "\"3\""
private const val NEW_ETAG = "\"4\""
private const val CLIENT_SECRET = "Marcador#Cliente-7741"
private const val WEBHOOK_SECRET = "zpw_segredo-que-nunca-aparece"
private const val REQUEST_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c31"
private const val SETTINGS_JSON =
    """{"clientId":"cli-1","code":"FAKE_PSP","enabled":true,"environment":"HOMOLOGATION","secretSet":true,"webhookSecretSet":false}"""
private const val STATUS_JSON =
    """{"configured":true,"enabled":true,"environment":"HOMOLOGATION","lastFailureAt":"2026-11-10T13:00:00Z","lastFailureOutcome":"UNAVAILABLE","lastSuccessAt":null,"requests":{"dismissed":1,"failed":2,"inFlight":0,"pending":3,"sent":4}}"""
private const val REQUEST_JSON =
    """{"attempts":2,"createdAt":"2026-11-10T12:00:00Z","id":"$REQUEST_ID","inFlight":false,"intentId":"0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c32","lastFailure":"UNAVAILABLE","nextAttemptAt":"2026-11-10T12:05:00Z","operation":"CREATE_PIX_CHARGE","provider":"FAKE_PSP","status":"FAILED","updatedAt":"2026-11-10T12:01:00Z"}"""

private const val AUTH_REQUEST_JSON =
    """{"attempts":1,"authorizationId":"0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c33","createdAt":"2026-11-10T12:00:00Z","id":"$REQUEST_ID","inFlight":true,"lastFailure":"VALIDATION","nextAttemptAt":"2026-11-10T12:05:00Z","operation":"START_TERMINAL_AUTHORIZATION","provider":"FAKE_PSP","status":"FAILED","updatedAt":"2026-11-10T12:01:00Z"}"""

/** A fachada de provedores de pagamento contra o `MockEngine`. */
class PaymentProvidersFacadeTest {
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

    private fun body(index: Int) = Json.parseToJsonElement(bodies[index]).jsonObject

    private fun update(secret: String? = null) =
        PaymentProviderUpdate(true, PaymentEnvironment.HOMOLOGATION, "cli-1", secret)

    @Test
    fun settingsReturnsETagAndNeverASecret() =
        runTest {
            core { json(SETTINGS_JSON, HttpStatusCode.OK, HttpHeaders.ETag to ETAG) }.use { core ->
                val read = core.paymentProviders.settings("FAKE_PSP")
                assertEquals(ETAG, read.etag)
                val expected = PaymentProviderSettings("FAKE_PSP", true, "HOMOLOGATION", "cli-1", true, false)
                assertEquals(expected, read.value)
            }
            assertEquals(HttpMethod.Get, requests.single().method)
            assertEquals("/api/v1/payment-providers/FAKE_PSP/settings", requests.single().url.encodedPath)
        }

    @Test
    fun updateWithNullClientIdSendsExplicitNull() =
        runTest {
            core { json(SETTINGS_JSON, HttpStatusCode.OK, HttpHeaders.ETag to NEW_ETAG) }.use { core ->
                core.paymentProviders.updateSettings(
                    "FAKE_PSP",
                    PaymentProviderUpdate(true, PaymentEnvironment.HOMOLOGATION, null, null),
                    ETAG,
                )
            }
            assertEquals(JsonNull, body(0).getValue("clientId"))
            assertFalse("clientSecret" in bodies.single())
        }

    @Test
    fun updateWithoutSecretOmitsTheKey() =
        runTest {
            core { json(SETTINGS_JSON, HttpStatusCode.OK, HttpHeaders.ETag to NEW_ETAG) }.use { core ->
                core.paymentProviders.updateSettings("FAKE_PSP", update(), ETAG)
            }
            assertEquals(setOf("clientId", "enabled", "environment"), body(0).keys)
            assertFalse("clientSecret" in bodies.single())
        }

    @Test
    fun updateWithSecretSendsIt() =
        runTest {
            core { json(SETTINGS_JSON, HttpStatusCode.OK, HttpHeaders.ETag to NEW_ETAG) }.use { core ->
                core.paymentProviders.updateSettings("FAKE_PSP", update(CLIENT_SECRET), ETAG)
            }
            assertEquals(CLIENT_SECRET, body(0).getValue("clientSecret").jsonPrimitive.content)
            assertEquals("HOMOLOGATION", body(0).getValue("environment").jsonPrimitive.content)
        }

    @Test
    fun updateSendsIfMatch() =
        runTest {
            core { json(SETTINGS_JSON, HttpStatusCode.OK, HttpHeaders.ETag to NEW_ETAG) }.use { core ->
                val saved = core.paymentProviders.updateSettings("FAKE_PSP", update(), ETAG)
                assertEquals(NEW_ETAG, saved.etag)
            }
            assertEquals(HttpMethod.Put, requests.single().method)
            assertEquals(ETAG, requests.single().headers[HttpHeaders.IfMatch])
        }

    @Test
    fun clearAndWebhookSecretSendIfMatch() =
        runTest {
            core { request ->
                if (request.url.encodedPath.endsWith("webhook-secret")) {
                    json("""{"secret":"$WEBHOOK_SECRET"}""", HttpStatusCode.Created, HttpHeaders.ETag to NEW_ETAG)
                } else {
                    json(SETTINGS_JSON, HttpStatusCode.OK, HttpHeaders.ETag to NEW_ETAG)
                }
            }.use { core ->
                core.paymentProviders.clearCredentials("FAKE_PSP", ETAG)
                core.paymentProviders.generateWebhookSecret("FAKE_PSP", ETAG)
            }
            assertEquals("/api/v1/payment-providers/FAKE_PSP/settings/clear-credentials", requests[0].url.encodedPath)
            assertEquals("/api/v1/payment-providers/FAKE_PSP/settings/webhook-secret", requests[1].url.encodedPath)
            assertEquals(listOf(HttpMethod.Post, HttpMethod.Post), requests.map { it.method })
            requests.forEach {
                assertEquals(ETAG, it.headers[HttpHeaders.IfMatch])
                assertNull(it.headers["Idempotency-Key"])
            }
        }

    @Test
    fun webhookSecretReturnsTheNewETag() =
        runTest {
            core { json("""{"secret":"$WEBHOOK_SECRET"}""", HttpStatusCode.Created, HttpHeaders.ETag to NEW_ETAG) }
                .use { core ->
                    val issued = core.paymentProviders.generateWebhookSecret("FAKE_PSP", ETAG)
                    assertEquals(WEBHOOK_SECRET, issued.secret)
                    assertEquals(NEW_ETAG, issued.etag)
                }
        }

    @Test
    fun webhookSecretWithoutETagStillReturnsTheSecret() =
        runTest {
            core { json("""{"secret":"$WEBHOOK_SECRET"}""", HttpStatusCode.Created) }.use { core ->
                val issued = core.paymentProviders.generateWebhookSecret("FAKE_PSP", ETAG)
                assertEquals(WEBHOOK_SECRET, issued.secret)
                assertNull(issued.etag, "sem ETag na resposta, quem recebe relê a versão")
            }
        }

    @Test
    fun requestsFilterAndCursorGoInTheQuery() =
        runTest {
            core { json("""{"items":[$REQUEST_JSON],"nextCursor":"c2"}""") }.use { core ->
                val page = core.paymentProviders.requests(PaymentRequestStatus.FAILED, "c1")
                assertEquals("c2", page.nextCursor)
                assertEquals("UNAVAILABLE", page.items.single().lastFailure)
                assertEquals("CREATE_PIX_CHARGE", page.items.single().operation)
                core.paymentProviders.requests(null, null)
            }
            assertEquals("FAILED", requests[0].url.parameters["status"])
            assertEquals("c1", requests[0].url.parameters["cursor"])
            assertNull(requests[1].url.parameters["status"])
            assertNull(requests[1].url.parameters["cursor"])
        }

    @Test
    fun authorizationRequestsFilterAndCursorGoInTheQueryOfTheirOwnRoute() =
        runTest {
            core { json("""{"items":[$AUTH_REQUEST_JSON],"nextCursor":""}""") }.use { core ->
                val page = core.paymentProviders.authorizationRequests(PaymentRequestStatus.FAILED, "c1")
                assertNull(page.nextCursor, "cursor vazio é a última página")
                val item = page.items.single()
                assertEquals("START_TERMINAL_AUTHORIZATION", item.operation)
                assertEquals("VALIDATION", item.lastFailure)
                assertTrue(item.inFlight)
                core.paymentProviders.authorizationRequests(null, null)
            }
            assertEquals("/api/v1/card-authorization-provider-requests", requests[0].url.encodedPath)
            assertEquals("FAILED", requests[0].url.parameters["status"])
            assertEquals("c1", requests[0].url.parameters["cursor"])
            assertNull(requests[1].url.parameters["status"])
            assertNull(requests[1].url.parameters["cursor"])
        }

    @Test
    fun authorizationRetryAndDismissPostToTheirOwnRoute() =
        runTest {
            core { json(AUTH_REQUEST_JSON) }.use { core ->
                core.paymentProviders.retryAuthorizationRequest(REQUEST_ID)
                core.paymentProviders.dismissAuthorizationRequest(REQUEST_ID)
            }
            assertEquals(listOf(HttpMethod.Post, HttpMethod.Post), requests.map { it.method })
            assertEquals("/api/v1/card-authorization-provider-requests/$REQUEST_ID/retry", requests[0].url.encodedPath)
            assertEquals(
                "/api/v1/card-authorization-provider-requests/$REQUEST_ID/dismiss",
                requests[1].url.encodedPath,
            )
        }

    @Test
    fun authorizationActionWithInvalidIdIsRefusedBeforeNetwork() =
        runTest {
            core { json(AUTH_REQUEST_JSON) }.use { core ->
                assertFailsWith<LocalValidationException> { core.paymentProviders.retryAuthorizationRequest("x") }
                assertFailsWith<LocalValidationException> { core.paymentProviders.dismissAuthorizationRequest("x") }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun statusMapsCountsAndOutcome() =
        runTest {
            core { json(STATUS_JSON) }.use { core ->
                val status = core.paymentProviders.status("FAKE_PSP")
                assertEquals("UNAVAILABLE", status.lastFailureOutcome)
                assertNull(status.lastSuccessAt)
                val counts = listOf(status.pending, status.sent, status.failed, status.dismissed, status.inFlight)
                assertEquals(listOf(3L, 4L, 2L, 1L, 0L), counts)
            }
            assertEquals("/api/v1/payment-providers/FAKE_PSP/status", requests.single().url.encodedPath)
        }

    @Test
    fun retryAndDismissPostToTheRequest() =
        runTest {
            core { json(REQUEST_JSON) }.use { core ->
                core.paymentProviders.retryRequest(REQUEST_ID)
                core.paymentProviders.dismissRequest(REQUEST_ID)
            }
            assertEquals(listOf(HttpMethod.Post, HttpMethod.Post), requests.map { it.method })
            assertTrue(requests[0].url.encodedPath.endsWith("$REQUEST_ID/retry"))
            assertTrue(requests[1].url.encodedPath.endsWith("$REQUEST_ID/dismiss"))
        }

    @Test
    fun invalidCodeIsRefusedBeforeNetwork() =
        runTest {
            core { error("sem rede") }.use { core ->
                listOf("fake_psp", "", "1ABC", "A-B", "A".repeat(31), "FAKE PSP").forEach {
                    assertFailsWith<LocalValidationException>(it) { core.paymentProviders.settings(it) }
                }
                assertFailsWith<LocalValidationException> { core.paymentProviders.status("x") }
                assertFailsWith<LocalValidationException> {
                    core.paymentProviders.updateSettings("x", update(), ETAG)
                }
                assertFailsWith<LocalValidationException> { core.paymentProviders.clearCredentials("x", ETAG) }
                assertFailsWith<LocalValidationException> { core.paymentProviders.generateWebhookSecret("x", ETAG) }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun codeAtTheLimitIsAccepted() =
        runTest {
            core { json(SETTINGS_JSON, HttpStatusCode.OK, HttpHeaders.ETag to ETAG) }.use {
                it.paymentProviders.settings("A".repeat(30))
            }
            assertEquals(1, requests.size)
        }

    @Test
    fun blankSecretIsRefusedBeforeNetwork() =
        runTest {
            core { error("sem rede") }.use { core ->
                listOf("", "   ", "\t").forEach {
                    assertFailsWith<LocalValidationException> {
                        core.paymentProviders.updateSettings("FAKE_PSP", update(it), ETAG)
                    }
                }
                assertFailsWith<LocalValidationException> {
                    core.paymentProviders.updateSettings("FAKE_PSP", update("x".repeat(501)), ETAG)
                }
                assertFailsWith<LocalValidationException> {
                    core.paymentProviders.updateSettings("FAKE_PSP", update(CLIENT_SECRET), " ")
                }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun secretRequiredForEnvironmentChangeMapsToTheSecretField() =
        runTest {
            core { problem(HttpStatusCode.UnprocessableEntity, ENVIRONMENT_CHANGE) }
                .use { core ->
                    val failure =
                        assertFailsWith<ApiError.Problem> {
                            core.paymentProviders.updateSettings("FAKE_PSP", update(), ETAG)
                        }
                    assertEquals(ENVIRONMENT_CHANGE, failure.code)
                    assertEquals("Informe o segredo do cliente para trocar o ambiente.", failure.userMessage)
                }
        }

    @Test
    fun secretTypesToStringHideTheSecret() {
        val text =
            update(CLIENT_SECRET).toString() + IssuedWebhookSecret(WEBHOOK_SECRET, NEW_ETAG).toString()
        assertFalse(CLIENT_SECRET in text)
        assertFalse(WEBHOOK_SECRET in text)
    }
}
