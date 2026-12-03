package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.json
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
import kotlin.test.assertTrue

private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val AUTHORIZATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"
private const val RECEIPT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f05"
private const val BASE = "/api/v1/folios/$FOLIO/card-authorization-requests"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f03"

/** O pedido da caução Smart POS contra o `MockEngine`. */
class CardAuthorizationRequestFacadeTest {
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

    private fun created(): String =
        """{"amount":"500.00","capturedAmount":"0.00","folioId":"$FOLIO","id":"$AUTHORIZATION","mode":"SMART_POS",""" +
            """"releasedAmount":"0.00","reportExpiresAt":"2026-12-03T16:00:00Z","requestStatus":"PENDING",""" +
            """"requestedAt":"2026-12-03T15:00:00Z","requestedBy":"$USER","status":"PENDING","terminal":"RECEPCAO_01"}"""

    private fun input(
        amount: String = "500.00",
        terminal: String = "RECEPCAO_01",
    ) = CardAuthorizationInput(Money.parse(amount), terminal)

    @Test
    fun requestSendsAmountSmartPosTerminalAndKeyWithoutExpiry() =
        runTest {
            val intent = Intent()
            val result =
                core { json(created(), HttpStatusCode.Created) }.use { core ->
                    core.cardAuthorizations.requestSmartPos(FOLIO, input(), intent)
                }
            assertEquals(AUTHORIZATION, result.id)
            assertEquals("PENDING", result.status)
            val sent = requests.single()
            assertEquals(HttpMethod.Post, sent.method)
            assertEquals("/api/v1/folios/$FOLIO/card-authorization-requests", sent.url.encodedPath)
            assertEquals(intent.key, sent.headers["Idempotency-Key"])
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals("500.00", body["amount"]?.jsonPrimitive?.content)
            val card = body["card"]?.jsonObject
            assertEquals("SMART_POS", card?.get("mode")?.jsonPrimitive?.content)
            assertEquals("RECEPCAO_01", card?.get("terminal")?.jsonPrimitive?.content)
            assertFalse(body.containsKey("expiresInMinutes"))
        }

    @Test
    fun invalidInputIsRefusedBeforeTheNetwork() =
        runTest {
            core { json(created(), HttpStatusCode.Created) }.use { core ->
                listOf(
                    input(terminal = "pos 1"),
                    input(terminal = ""),
                    input(amount = "0.00"),
                    input(amount = "1000000.01"),
                ).forEach { bad ->
                    assertFailsWith<LocalValidationException> {
                        core.cardAuthorizations.requestSmartPos(FOLIO, bad, Intent())
                    }
                }
                assertFailsWith<LocalValidationException> {
                    core.cardAuthorizations.requestSmartPos("nao-e-uuid", input(), Intent())
                }
                val limit = input(amount = "0.01", terminal = "A".repeat(32))
                core.cardAuthorizations.requestSmartPos(FOLIO, limit, Intent())
            }
            assertEquals(1, requests.size)
            assertEquals(setOf(CardReceiptProblem.TERMINAL), input(terminal = "x y").problems())
            assertEquals(setOf(CardReceiptProblem.AMOUNT), input(amount = "0.00").problems())
            assertTrue(input().problems().isEmpty())
        }

    private fun receipt(): String =
        """{"amount":"300.00","deposit":false,"folioId":"$FOLIO","id":"$RECEIPT","method":"CREDIT_CARD",""" +
            """"requestedAt":"2026-12-03T15:00:00Z","requestedBy":"$USER","status":"AWAITING_PAYMENT"}"""

    @Test
    fun captureSendsAmountAndKeyAndReturnsTheReceiptRequest() =
        runTest {
            val intent = Intent()
            val result =
                core { json(receipt(), HttpStatusCode.Created) }.use { core ->
                    core.cardAuthorizations.capture(FOLIO, AUTHORIZATION, Money.parse("300.00"), intent)
                }
            assertEquals(RECEIPT, result.id)
            assertEquals("AWAITING_PAYMENT", result.status)
            assertEquals(Money.parse("300.00"), result.amount)
            val sent = requests.single()
            assertEquals(HttpMethod.Post, sent.method)
            assertEquals("$BASE/$AUTHORIZATION/capture", sent.url.encodedPath)
            assertEquals(intent.key, sent.headers["Idempotency-Key"])
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals("300.00", body["amount"]?.jsonPrimitive?.content)
        }

    @Test
    fun releaseSendsNoBodyWithTheKeyAndReturnsTheAuthorization() =
        runTest {
            val intent = Intent()
            val result =
                core { json(created(), HttpStatusCode.Accepted) }.use { core ->
                    core.cardAuthorizations.release(FOLIO, AUTHORIZATION, intent)
                }
            assertEquals(AUTHORIZATION, result.id)
            val sent = requests.single()
            assertEquals(HttpMethod.Post, sent.method)
            assertEquals("$BASE/$AUTHORIZATION/release", sent.url.encodedPath)
            assertEquals(intent.key, sent.headers["Idempotency-Key"])
            assertEquals("", bodies.single())
        }

    @Test
    fun captureAndReleaseRefuseBadInputBeforeTheNetwork() =
        runTest {
            core { json(receipt(), HttpStatusCode.Created) }.use { core ->
                listOf("0.00", "1000000.01").forEach {
                    assertFailsWith<LocalValidationException> {
                        core.cardAuthorizations.capture(FOLIO, AUTHORIZATION, Money.parse(it), Intent())
                    }
                }
                assertFailsWith<LocalValidationException> {
                    core.cardAuthorizations.capture("x", AUTHORIZATION, Money.parse("1.00"), Intent())
                }
                assertFailsWith<LocalValidationException> {
                    core.cardAuthorizations.capture(FOLIO, "x", Money.parse("1.00"), Intent())
                }
                assertFailsWith<LocalValidationException> {
                    core.cardAuthorizations.release("x", AUTHORIZATION, Intent())
                }
                assertFailsWith<LocalValidationException> { core.cardAuthorizations.release(FOLIO, "x", Intent()) }
            }
            assertTrue(requests.isEmpty())
        }
}
