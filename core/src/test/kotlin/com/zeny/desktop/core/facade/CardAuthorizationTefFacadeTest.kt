package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.core.types.Money
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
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
import kotlin.test.assertTrue

private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val AUTHORIZATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f03"
private const val BASE = "/api/v1/folios/$FOLIO/card-authorization-requests"

/** A caução TEF (pedido, reportes e NSU da pré-autorização) contra o `MockEngine`. */
class CardAuthorizationTefFacadeTest {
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

    private fun authorization(nsu: String?): String =
        """{"amount":"500.00","brand":"VISA","capturedAmount":"0.00","folioId":"$FOLIO","id":"$AUTHORIZATION",""" +
            """"last4":"4242","mode":"TEF",${nsu?.let { """"nsu":"$it",""" }.orEmpty()}"releasedAmount":"0.00",""" +
            """"reportExpiresAt":"2026-12-03T16:00:00Z","requestedAt":"2026-12-03T15:00:00Z",""" +
            """"requestedBy":"$USER","status":"AUTHORIZED","terminal":"TEF_01"}"""

    private fun result(
        terminalId: String = "TEF_01",
        nsu: String? = "123456",
        declineCode: String? = null,
    ) = CardResultInput(
        terminalId = terminalId,
        approved = true,
        amount = Money.parse("500.00"),
        nsu = nsu,
        declineCode = declineCode,
    )

    @Test
    fun requestTefSendsModeTefAndAmountWithoutTerminalNorExpiry() =
        runTest {
            val intent = Intent()
            val created =
                core { json(authorization(null).replace("AUTHORIZED", "PENDING"), HttpStatusCode.Created) }.use {
                    it.cardAuthorizations.requestTef(FOLIO, TefCardAuthorizationInput(Money.parse("500.00")), intent)
                }
            assertEquals(AUTHORIZATION, created.id)
            val sent = requests.single()
            assertEquals(HttpMethod.Post, sent.method)
            assertEquals(BASE, sent.url.encodedPath)
            assertEquals(intent.key, sent.headers["Idempotency-Key"])
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals("500.00", body["amount"]?.jsonPrimitive?.content)
            val card = body["card"]?.jsonObject
            assertEquals("TEF", card?.get("mode")?.jsonPrimitive?.content)
            assertFalse(card?.containsKey("terminal") == true)
            assertFalse(body.containsKey("expiresInMinutes"))
        }

    @Test
    fun requestTefInputIsValidatedBeforeTheNetwork() =
        runTest {
            core { json(authorization(null), HttpStatusCode.Created) }.use { core ->
                listOf("0.00", "1000000.01").forEach {
                    assertFailsWith<LocalValidationException> {
                        core.cardAuthorizations.requestTef(FOLIO, TefCardAuthorizationInput(Money.parse(it)), Intent())
                    }
                }
            }
            assertTrue(requests.isEmpty())
            assertEquals(setOf(CardReceiptProblem.AMOUNT), TefCardAuthorizationInput(Money.parse("0.00")).problems())
            assertTrue(TefCardAuthorizationInput(Money.parse("0.01")).problems().isEmpty())
        }

    @Test
    fun reportsGoToTheRightPathWithOnlyNonNullFields() =
        runTest {
            val intent = Intent()
            core { json("""{"outcome":"RECORDED"}""") }.use { core ->
                val facade = core.cardAuthorizations
                assertEquals("RECORDED", facade.reportAuthorizationResult(FOLIO, AUTHORIZATION, result(), intent))
                assertEquals("RECORDED", facade.reportReleaseResult(FOLIO, AUTHORIZATION, result(), Intent()))
            }
            assertEquals("$BASE/$AUTHORIZATION/card-result", requests[0].url.encodedPath)
            assertEquals("$BASE/$AUTHORIZATION/release-result", requests[1].url.encodedPath)
            assertEquals(intent.key, requests[0].headers["Idempotency-Key"])
            bodies.forEach {
                val body = Json.parseToJsonElement(it).jsonObject
                assertEquals("TEF_01", body["terminalId"]?.jsonPrimitive?.content)
                assertEquals("123456", body["nsu"]?.jsonPrimitive?.content)
                assertFalse(body.containsKey("declineCode"))
                assertFalse(body.containsKey("brand"))
            }
        }

    @Test
    fun unknownOutcomePassesThrough() =
        runTest {
            core { json("""{"outcome":"SOMETHING_NEW"}""") }.use {
                val facade = it.cardAuthorizations
                val unknown = "SOMETHING_NEW"
                assertEquals(unknown, facade.reportAuthorizationResult(FOLIO, AUTHORIZATION, result(), Intent()))
                assertEquals(unknown, facade.reportReleaseResult(FOLIO, AUTHORIZATION, result(), Intent()))
            }
        }

    @Test
    fun reportFailuresKeepStatusAndCode() =
        runTest {
            listOf(
                HttpStatusCode.Conflict to "CARD_REPORT_CONFLICT",
                HttpStatusCode.NotFound to "CARD_AUTHORIZATION_REQUEST_NOT_FOUND",
                HttpStatusCode.Conflict to "CARD_AUTHORIZATION_REQUEST_NOT_TEF",
                HttpStatusCode.UnprocessableEntity to "PAYMENT_TEF_NOT_ENABLED",
                HttpStatusCode.ServiceUnavailable to "SERVICE_UNAVAILABLE",
            ).forEach { (status, code) ->
                core { problem(status, code) }.use { core ->
                    listOf<suspend () -> String>(
                        { core.cardAuthorizations.reportAuthorizationResult(FOLIO, AUTHORIZATION, result(), Intent()) },
                        { core.cardAuthorizations.reportReleaseResult(FOLIO, AUTHORIZATION, result(), Intent()) },
                    ).forEach { call ->
                        val error = assertFailsWith<ApiError.Problem> { call() }
                        assertEquals(status.value, error.status)
                        assertEquals(code, error.code)
                    }
                }
            }
        }

    @Test
    fun invalidResultIsRefusedBeforeTheNetworkInBothReports() =
        runTest {
            core { json("""{"outcome":"RECORDED"}""") }.use { core ->
                listOf(result(terminalId = "pos 1"), result(nsu = "1234567890123")).forEach { bad ->
                    assertFailsWith<LocalValidationException> {
                        core.cardAuthorizations.reportAuthorizationResult(FOLIO, AUTHORIZATION, bad, Intent())
                    }
                    assertFailsWith<LocalValidationException> {
                        core.cardAuthorizations.reportReleaseResult(FOLIO, AUTHORIZATION, bad, Intent())
                    }
                }
                assertFailsWith<LocalValidationException> {
                    core.cardAuthorizations.reportReleaseResult(FOLIO, "x", result(), Intent())
                }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun authorizationNsuIsReadOnlyByTheDedicatedRead() =
        runTest {
            core { json(authorization("123456"), HttpStatusCode.OK) }.use { core ->
                assertEquals("123456", core.cardAuthorizations.authorizationNsu(FOLIO, AUTHORIZATION))
                val text = core.cardAuthorizations.get(FOLIO, AUTHORIZATION).toString()
                listOf("123456", "VISA", "4242", "TEF_01").forEach { assertFalse(text.contains(it), it) }
            }
            assertEquals("$BASE/$AUTHORIZATION", requests.first().url.encodedPath)
            assertEquals(HttpMethod.Get, requests.first().method)
            core { json(authorization(null), HttpStatusCode.OK) }.use {
                assertNull(it.cardAuthorizations.authorizationNsu(FOLIO, AUTHORIZATION))
            }
            core { json("""{"items":[${authorization("123456")}]}""", HttpStatusCode.OK) }.use {
                val page = it.cardAuthorizations.page(FOLIO).toString()
                listOf("123456", "VISA", "4242", "TEF_01").forEach { s -> assertFalse(page.contains(s), s) }
            }
        }
}
