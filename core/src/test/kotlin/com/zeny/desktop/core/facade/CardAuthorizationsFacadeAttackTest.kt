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
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f11"
private const val AUTHORIZATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f12"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f13"
private const val RECEIPT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f14"
private const val TERMINAL = "RECEPCAO_77"

/** Ataque à fachada das cauções integradas: vazamento do terminal, enum desconhecido, valores e idempotência. */
class CardAuthorizationsFacadeAttackTest {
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

    @Suppress("LongParameterList") // fixture: cada campo que os ataques variam, com padrão
    private fun authorization(
        mode: String = "SMART_POS",
        status: String = "AUTHORIZED",
        amount: String = "500.00",
        captured: String = "0.00",
        released: String = "0.00",
        requestStatus: String = "SENT",
        releaseStatus: String = "PENDING",
    ): String =
        """{"amount":"$amount","capturedAmount":"$captured","folioId":"$FOLIO","id":"$AUTHORIZATION",""" +
            """"mode":"$mode","releasedAmount":"$released","reportExpiresAt":"2026-12-03T16:00:00Z",""" +
            """"requestStatus":"$requestStatus","releaseStatus":"$releaseStatus",""" +
            """"requestedAt":"2026-12-03T15:00:00Z","requestedBy":"$USER","status":"$status"}"""

    private fun receipt(): String =
        """{"amount":"300.00","deposit":false,"folioId":"$FOLIO","id":"$RECEIPT","method":"CREDIT_CARD",""" +
            """"requestedAt":"2026-12-03T15:00:00Z","requestedBy":"$USER","status":"AWAITING_PAYMENT"}"""

    @Test
    fun theRequestInputToStringDoesNotShowTheTerminal() {
        // ADR 0017 e Global Constraints: o terminal não vai a toString (como o CardReceiptInput da E02).
        val input = CardAuthorizationInput(Money.parse("500.00"), TERMINAL)
        assertFalse(TERMINAL in input.toString(), "o toString do pedido mostrou o terminal: $input")
    }

    @Test
    fun anInvalidRequestFailsLocallyWithoutTheTerminalInTheMessage() =
        runTest {
            core { json(authorization(), HttpStatusCode.Created) }.use { core ->
                val error =
                    assertFailsWith<LocalValidationException> {
                        core.cardAuthorizations.requestSmartPos(
                            FOLIO,
                            CardAuthorizationInput(Money.parse("0.00"), TERMINAL),
                            Intent(),
                        )
                    }
                assertFalse(TERMINAL in error.message.orEmpty())
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun unknownValuesOfEveryEnumAreKeptAsTextWithoutFailing() =
        runTest {
            val item =
                core {
                    json(
                        authorization(
                            mode = "NFC_TAP",
                            status = "PARTIALLY_CAPTURED",
                            requestStatus = "QUEUED",
                            releaseStatus = "RETRYING",
                        ),
                    )
                }.use { core -> core.cardAuthorizations.get(FOLIO, AUTHORIZATION) }
            assertEquals("NFC_TAP", item.mode)
            assertEquals("PARTIALLY_CAPTURED", item.status)
            assertEquals("QUEUED", item.requestStatus)
            assertEquals("RETRYING", item.releaseStatus)
        }

    @Test
    fun capturedAndReleasedAreMappedAsTheServerSentThemEvenWhenTheyDoNotAddUp() =
        runTest {
            val item =
                core { json(authorization(status = "CAPTURED", captured = "300.05", released = "0.01")) }
                    .use { core -> core.cardAuthorizations.get(FOLIO, AUTHORIZATION) }
            assertEquals(Money.parse("500.00"), item.amount)
            assertEquals(Money.parse("300.05"), item.capturedAmount)
            assertEquals(Money.parse("0.01"), item.releasedAmount)
        }

    @Test
    fun aCaptureInProgressConflictSurfacesTheCodeAfterASingleRequest() =
        runTest {
            val error =
                core { problem(HttpStatusCode.Conflict, "CARD_CAPTURE_IN_PROGRESS") }.use { core ->
                    assertFailsWith<ApiError.Problem> {
                        core.cardAuthorizations.capture(FOLIO, AUTHORIZATION, Money.parse("300.00"), Intent())
                    }
                }
            assertEquals("CARD_CAPTURE_IN_PROGRESS", error.code)
            assertEquals(1, requests.size, "uma resposta definitiva não é repetida sozinha")
        }

    @Test
    fun aReleaseInProgressConflictSurfacesTheCodeAfterASingleRequest() =
        runTest {
            val error =
                core { problem(HttpStatusCode.Conflict, "CARD_RELEASE_IN_PROGRESS") }.use { core ->
                    assertFailsWith<ApiError.Problem> {
                        core.cardAuthorizations.release(FOLIO, AUTHORIZATION, Intent())
                    }
                }
            assertEquals("CARD_RELEASE_IN_PROGRESS", error.code)
            assertEquals(1, requests.size)
        }

    @Test
    fun theSameIntentAfterANetworkErrorSendsTheSameKeyAndANewIntentAnotherKey() =
        runTest {
            var failFirst = true
            core {
                if (failFirst) {
                    failFirst = false
                    throw IOException("sem rede")
                }
                json(receipt(), HttpStatusCode.Created)
            }.use { core ->
                val intent = Intent()
                runCatching {
                    core.cardAuthorizations.capture(FOLIO, AUTHORIZATION, Money.parse("300.00"), intent)
                }
                core.cardAuthorizations.capture(FOLIO, AUTHORIZATION, Money.parse("300.00"), intent)
                core.cardAuthorizations.capture(FOLIO, AUTHORIZATION, Money.parse("300.00"), Intent())
            }
            val keys = requests.map { it.headers["Idempotency-Key"] }
            assertTrue(keys.size >= 3, "três envios: $keys")
            assertEquals(1, keys.dropLast(1).toSet().size, "a repetição da mesma intenção reusa a chave")
            assertFalse(keys.last() in keys.dropLast(1), "a intenção nova leva chave nova")
        }
}
