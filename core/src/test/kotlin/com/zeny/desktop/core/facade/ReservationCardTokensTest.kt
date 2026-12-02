package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val RESERVATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val TOKEN_A = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val TOKEN_B = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c03"
private const val HOLDER = "Maria Fictícia"
private const val PROVIDER_TOKEN = "tok_segredo_do_provedor_123"

/** Os tokens de cartão da reserva contra o `MockEngine`: o token do provedor nunca entra e o titular só no ativo. */
class ReservationCardTokensTest {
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

    private fun listItem(
        id: String,
        status: String,
        holder: String? = null,
        extra: String = "",
    ) =
        """{"brand":"VISA","createdAt":"2026-11-30T10:00:00Z","endedAt":${if (status == "ACTIVE") "null" else "\"2026-12-01T10:00:00Z\""},
        "expiryMonth":12,"expiryYear":2030,"holderName":${holder?.let { "\"$it\"" }},"id":"$id","last4":"4242",
        "purgeAfter":null,"status":"$status"$extra}"""

    private fun removed() =
        """{"brand":"VISA","createdAt":"2026-11-30T10:00:00Z","endedAt":"2026-12-01T10:00:00Z","expiryMonth":12,
        "expiryYear":2030,"id":"$TOKEN_A","last4":"4242","purgeAfter":"2027-01-01T00:00:00Z","status":"REMOVED"}"""

    private fun problem(code: String) = """{"code":"$code","detail":"d"}"""

    private fun MockRequestHandleScope.respondNetworkDown(): HttpResponseData = throw java.io.IOException("rede")

    @Test
    fun listsInServerOrderWithHolderOnlyOnTheActiveOne() =
        runTest {
            val body =
                """{"items":[${listItem(TOKEN_A, "ACTIVE", HOLDER, ""","token":"$PROVIDER_TOKEN"""")},
                ${listItem(TOKEN_B, "REMOVED", HOLDER)}]}"""
            core { json(body) }.use { core ->
                val tokens = core.reservations.cardTokens(RESERVATION)
                assertEquals(listOf(TOKEN_A, TOKEN_B), tokens.map { it.id })
                assertEquals(HOLDER, tokens[0].holderName)
                assertNull(tokens[1].holderName)
                assertEquals("REMOVED", tokens[1].status)
                assertEquals(12, tokens[0].expiryMonth)
                assertEquals("2026-12-01T10:00:00Z", tokens[1].endedAt)
                assertNull(tokens[0].endedAt)
            }
            val sent = requests.single()
            assertEquals(HttpMethod.Get, sent.method)
            assertEquals("/api/v1/reservations/$RESERVATION/card-tokens", sent.url.encodedPath)
        }

    @Test
    fun purgedItemLosesTheHolderToo() =
        runTest {
            core { json("""{"items":[${listItem(TOKEN_A, "PURGED", HOLDER)}]}""") }.use { core ->
                assertNull(
                    core.reservations
                        .cardTokens(RESERVATION)
                        .single()
                        .holderName,
                )
            }
        }

    @Test
    fun unknownStatusKeepsTheTextAndTheHolderIsDropped() =
        runTest {
            core { json("""{"items":[${listItem(TOKEN_A, "FROZEN", HOLDER)}]}""") }.use { core ->
                val token = core.reservations.cardTokens(RESERVATION).single()
                assertEquals("FROZEN", token.status)
                assertNull(token.holderName)
            }
        }

    @Test
    fun theDomainTypeHasNoProviderTokenProperty() {
        val names = ReservationCardToken::class.java.declaredFields.map { it.name.lowercase() }
        assertFalse(names.any { it == "token" || "provider" in it }, names.toString())
    }

    @Test
    fun toStringOfTheActiveItemDoesNotShowTheHolder() =
        runTest {
            core { json("""{"items":[${listItem(TOKEN_A, "ACTIVE", HOLDER, ""","token":"$PROVIDER_TOKEN"""")}]}""") }
                .use { core ->
                    val text =
                        core.reservations
                            .cardTokens(RESERVATION)
                            .single()
                            .toString()
                    assertFalse(HOLDER in text, text)
                    assertFalse(PROVIDER_TOKEN in text, text)
                    assertTrue("holderName=***" in text, text)
                }
        }

    @Test
    fun invalidReservationIdThrowsBeforeTheNetwork() =
        runTest {
            core { json("""{"items":[]}""") }.use { core ->
                assertFailsWith<IllegalArgumentException> { core.reservations.cardTokens("nao-e-uuid") }
                assertFailsWith<IllegalArgumentException> {
                    core.reservations.removeCardToken(RESERVATION, "nao-e-uuid", Intent())
                }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun removeSendsTheIntentKeyAndReturnsTheItemWithoutHolder() =
        runTest {
            val intent = Intent()
            core { json(removed()) }.use { core ->
                val token = core.reservations.removeCardToken(RESERVATION, TOKEN_A, intent)
                assertEquals("REMOVED", token.status)
                assertNull(token.holderName)
                assertEquals("2027-01-01T00:00:00Z", token.purgeAfter)
            }
            val sent = requests.single()
            assertEquals(HttpMethod.Post, sent.method)
            assertEquals("/api/v1/reservations/$RESERVATION/card-tokens/$TOKEN_A/remove", sent.url.encodedPath)
            assertEquals(intent.key, sent.headers["Idempotency-Key"])
        }

    @Test
    fun sameIntentAfterNetworkFailureSendsTheSameKeyAndANewIntentAnotherOne() =
        runTest {
            var calls = 0
            val intent = Intent()
            core { if (calls++ == 0) respondNetworkDown() else json(removed()) }.use { core ->
                runCatching { core.reservations.removeCardToken(RESERVATION, TOKEN_A, intent) }
                core.reservations.removeCardToken(RESERVATION, TOKEN_A, intent)
                core.reservations.removeCardToken(RESERVATION, TOKEN_A, Intent())
            }
            assertEquals(3, requests.size)
            assertEquals(requests[0].headers["Idempotency-Key"], requests[1].headers["Idempotency-Key"])
            assertNotEquals(requests[1].headers["Idempotency-Key"], requests[2].headers["Idempotency-Key"])
        }

    @Test
    fun refusalsRiseAsApiErrorWithTheirCode() =
        runTest {
            val cases =
                listOf(
                    HttpStatusCode.Forbidden to "FORBIDDEN",
                    HttpStatusCode.NotFound to "CARD_TOKEN_NOT_FOUND",
                    HttpStatusCode.Conflict to "CARD_TOKEN_NOT_ACTIVE",
                )
            cases.forEach { (status, code) ->
                core { json(problem(code), status) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.Problem> {
                            core.reservations.removeCardToken(RESERVATION, TOKEN_A, Intent())
                        }
                    assertEquals(status.value, error.status)
                    assertEquals(code, error.code)
                }
            }
        }
}
