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
import kotlin.test.assertTrue

private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val REQUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f03"

/** O pedido TEF e o reporte do resultado (`card-result`) da fachada, contra o `MockEngine`. */
class ReceiptRequestsFacadeTefTest {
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

    private fun tefResponse(method: String = "CREDIT_CARD"): String =
        """{"amount":"150.00","confirmedAt":null,"deposit":false,"folioId":"$FOLIO","id":"$REQUEST",""" +
            """"method":"$method","paymentId":null,"card":{"mode":"TEF","chargeStatus":"PENDING","held":false,""" +
            """"requestStatus":"PENDING"},"requestedAt":"2026-11-29T15:00:00Z","requestedBy":"$USER",""" +
            """"status":"AWAITING_PAYMENT"}"""

    private fun tefInput(
        amount: String = "150.00",
        method: CardMethod = CardMethod.CREDIT,
        deposit: Boolean = false,
    ) = TefReceiptInput(Money.parse(amount), method, deposit)

    @Suppress("LongParameterList") // fixture: cada campo que os testes variam
    private fun result(
        terminalId: String = "TEF_01",
        approved: Boolean = true,
        amount: String = "150.00",
        nsu: String? = "123456",
        authorizationCode: String? = "AB12CD",
        brand: String? = "VISA",
        last4: String? = "4242",
        acquirer: String? = "SIMULADOR",
        declineCode: String? = null,
    ) = CardResultInput(
        terminalId,
        approved,
        Money.parse(amount),
        nsu,
        authorizationCode,
        brand,
        last4,
        acquirer,
        declineCode,
    )

    @Test
    fun requestTefSendsMethodModeTefWithoutTerminalOrExpiry() =
        runTest {
            core { json(tefResponse(), HttpStatusCode.Created) }.use { core ->
                core.receiptRequests.requestTef(FOLIO, tefInput(), Intent())
                core.receiptRequests.requestTef(
                    FOLIO,
                    tefInput(method = CardMethod.DEBIT, deposit = true),
                    Intent(),
                )
            }
            assertEquals(2, requests.size)
            assertEquals(HttpMethod.Post, requests[0].method)
            assertEquals("/api/v1/folios/$FOLIO/receipt-requests", requests[0].url.encodedPath)
            assertTrue(requests[0].headers["Idempotency-Key"]?.isNotBlank() == true)
            val credit = Json.parseToJsonElement(bodies[0]).jsonObject
            assertEquals("CREDIT_CARD", credit["method"]?.jsonPrimitive?.content)
            assertEquals("150.00", credit["amount"]?.jsonPrimitive?.content)
            val card = credit["card"]?.jsonObject
            assertEquals("TEF", card?.get("mode")?.jsonPrimitive?.content)
            assertFalse(card?.containsKey("terminal") == true)
            assertFalse(credit.containsKey("expiresInMinutes"))
            val debit = Json.parseToJsonElement(bodies[1]).jsonObject
            assertEquals("DEBIT_CARD", debit["method"]?.jsonPrimitive?.content)
            assertEquals("true", debit["deposit"]?.jsonPrimitive?.content)
        }

    @Test
    fun requestTefInvalidAmountOrIdIsRefusedBeforeNetwork() =
        runTest {
            core { json(tefResponse(), HttpStatusCode.Created) }.use { core ->
                listOf(tefInput(amount = "0.00"), tefInput(amount = "1000000.01")).forEach { bad ->
                    assertFailsWith<LocalValidationException> { core.receiptRequests.requestTef(FOLIO, bad, Intent()) }
                }
                assertFailsWith<LocalValidationException> {
                    core.receiptRequests.requestTef("nao-e-uuid", tefInput(), Intent())
                }
                core.receiptRequests.requestTef(FOLIO, tefInput(amount = "0.01"), Intent())
            }
            assertEquals(1, requests.size)
            assertEquals(setOf(CardReceiptProblem.AMOUNT), tefInput(amount = "0.00").problems())
            assertEquals(emptySet(), tefInput(amount = "1000000.00").problems())
        }

    @Test
    fun reportSendsOnlyNonNullFieldsWithKeyAndReturnsOutcome() =
        runTest {
            val outcome =
                core { json("""{"outcome":"RECORDED"}""") }.use { core ->
                    val intent = Intent()
                    val outcome =
                        core.receiptRequests.reportCardResult(
                            FOLIO,
                            REQUEST,
                            result(),
                            intent,
                        )
                    core.receiptRequests.reportCardResult(
                        FOLIO,
                        REQUEST,
                        result(
                            approved = false,
                            nsu = null,
                            authorizationCode = null,
                            brand = null,
                            last4 = null,
                            acquirer = null,
                            declineCode = "05",
                        ),
                        Intent(),
                    )
                    assertEquals(intent.key, requests[0].headers["Idempotency-Key"])
                    outcome
                }
            assertEquals("RECORDED", outcome)
            assertEquals(HttpMethod.Post, requests[0].method)
            assertEquals("/api/v1/folios/$FOLIO/receipt-requests/$REQUEST/card-result", requests[0].url.encodedPath)
            val approved = Json.parseToJsonElement(bodies[0]).jsonObject
            assertEquals("150.00", approved["amount"]?.jsonPrimitive?.content)
            assertEquals("true", approved["approved"]?.jsonPrimitive?.content)
            assertEquals("TEF_01", approved["terminalId"]?.jsonPrimitive?.content)
            assertEquals("123456", approved["nsu"]?.jsonPrimitive?.content)
            assertEquals("AB12CD", approved["authorizationCode"]?.jsonPrimitive?.content)
            assertEquals("VISA", approved["brand"]?.jsonPrimitive?.content)
            assertEquals("4242", approved["last4"]?.jsonPrimitive?.content)
            assertEquals("SIMULADOR", approved["acquirer"]?.jsonPrimitive?.content)
            assertFalse(approved.containsKey("declineCode"))
            val declined = Json.parseToJsonElement(bodies[1]).jsonObject
            assertEquals(setOf("amount", "approved", "terminalId", "declineCode"), declined.keys)
            assertEquals("05", declined["declineCode"]?.jsonPrimitive?.content)
        }

    @Test
    fun reportPassesUnknownOutcomeThrough() =
        runTest {
            val outcome =
                core { json("""{"outcome":"SOMETHING_NEW"}""") }.use {
                    it.receiptRequests.reportCardResult(FOLIO, REQUEST, result(), Intent())
                }
            assertEquals("SOMETHING_NEW", outcome)
        }

    @Test
    fun reportFailuresKeepStatusAndCode() =
        runTest {
            listOf(
                HttpStatusCode.Conflict to "CARD_REPORT_CONFLICT",
                HttpStatusCode.NotFound to "RECEIPT_REQUEST_NOT_FOUND",
                HttpStatusCode.ServiceUnavailable to "SERVICE_UNAVAILABLE",
            ).forEach { (status, code) ->
                core { problem(status, code) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.Problem> {
                            core.receiptRequests.reportCardResult(FOLIO, REQUEST, result(), Intent())
                        }
                    assertEquals(status.value, error.status)
                    assertEquals(code, error.code)
                }
            }
        }

    @Test
    fun reportInvalidInputIsRefusedBeforeNetwork() =
        runTest {
            val bad =
                listOf(
                    result(terminalId = ""),
                    result(terminalId = "A".repeat(33)),
                    result(terminalId = "pos 1"),
                    result(nsu = "1234567890123"),
                    result(nsu = "A".repeat(21)),
                    result(nsu = "12 34"),
                    result(authorizationCode = "1234567890123"),
                    result(authorizationCode = "A".repeat(21)),
                    result(brand = "VISA1"),
                    result(brand = "A".repeat(21)),
                    result(last4 = "123"),
                    result(last4 = "12345"),
                    result(last4 = "12a4"),
                    result(acquirer = "ADQ-X"),
                    result(acquirer = "A".repeat(31)),
                    result(acquirer = ""),
                    result(declineCode = "1234567"),
                    result(declineCode = "0 5"),
                )
            core { json("""{"outcome":"RECORDED"}""") }.use { core ->
                bad.forEach { input ->
                    val failure =
                        assertFailsWith<LocalValidationException> {
                            core.receiptRequests.reportCardResult(FOLIO, REQUEST, input, Intent())
                        }
                    assertFalse(failure.message.orEmpty().contains("1234567890123"))
                }
                assertFailsWith<LocalValidationException> {
                    core.receiptRequests.reportCardResult("nao-e-uuid", REQUEST, result(), Intent())
                }
                assertFailsWith<LocalValidationException> {
                    core.receiptRequests.reportCardResult(FOLIO, "nao-e-uuid", result(), Intent())
                }
                core.receiptRequests.reportCardResult(
                    FOLIO,
                    REQUEST,
                    result(nsu = "123456789012", authorizationCode = "A".repeat(20), brand = "MASTER CARD"),
                    Intent(),
                )
            }
            assertEquals(1, requests.size)
        }

    @Test
    fun reportToStringHidesEverythingButApprovedAndAmount() {
        val text = result(declineCode = "9Z9Z9Z", nsu = "987654", authorizationCode = "ZX99YY").toString()
        listOf("TEF_01", "987654", "ZX99YY", "VISA", "4242", "SIMULADOR", "9Z9Z9Z").forEach {
            assertFalse(text.contains(it), "o toString vazou $it")
        }
        assertTrue(text.contains("approved=true"))
        assertTrue(text.contains("150.00"))
    }
}
