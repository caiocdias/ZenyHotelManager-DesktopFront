package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val REQUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f03"
private const val PAYMENT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f04"
private const val REFUND_PAYMENT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f05"
private const val SECRET_REASON = "motivo-secreto-do-hospede"

/** A fachada dos pedidos de devolução pelo provedor contra o `MockEngine`. */
class RefundRequestsFacadeTest {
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

    private val approvalProblem =
        """{"code":"APPROVAL_REQUIRED","detail":"d","action":"billing.refund-requests.create","permission":"p",
        "resourceRef":"r"}"""

    private fun problem(code: String) = """{"code":"$code","detail":"d"}"""

    private fun response(
        id: String = REQUEST,
        status: String = "AWAITING_REFUND",
        provider: String? = """{"refundStatus":"PENDING","sending":"SENT"}""",
        failureCode: String? = null,
        refundPaymentId: String? = null,
    ): String =
        """{"amount":"50.00","approvalId":null,"approvedBy":null,"deposit":false,"failureCode":${q(failureCode)},""" +
            """"folioId":"$FOLIO","id":"$id","method":"PIX","paymentId":"$PAYMENT","provider":$provider,""" +
            """"refundPaymentId":${q(refundPaymentId)},"requestedAt":"2026-11-30T15:00:00Z","requestedBy":"$USER",""" +
            """"settledAt":null,"status":"$status"}"""

    private fun q(text: String?) = text?.let { "\"$it\"" }

    private fun page(
        items: List<String>,
        next: String?,
    ) = """{"items":[${items.joinToString(",")}],"nextCursor":${q(next)}}"""

    private fun input(
        amount: String = "50.00",
        reason: String = "  $SECRET_REASON  ",
    ) = ProviderRefundInput(Money.parse(amount), reason)

    @Test
    fun requestWithoutTokenSendsTheIntentKeyAndNoApprovalToken() =
        runTest {
            val intent = Intent()
            core { json(response(), HttpStatusCode.Created) }.use { core ->
                val created =
                    core.refundRequests
                        .request(FOLIO, PAYMENT, input(), intent)
                        .run(null)
                        .value
                assertEquals(REQUEST, created.id)
                assertEquals(Money.parse("50.00"), created.amount)
                assertEquals(RefundRequestStatuses.AWAITING_REFUND, created.status)
                assertEquals(RefundRequestProvider("PENDING", "SENT"), created.provider)
            }
            val sent = requests.single()
            assertEquals(HttpMethod.Post, sent.method)
            assertEquals("/api/v1/folios/$FOLIO/refund-requests", sent.url.encodedPath)
            assertEquals(intent.key, sent.headers["Idempotency-Key"])
            assertNull(sent.headers["X-Approval-Token"])
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals("50.00", body.getValue("amount").jsonPrimitive.content)
            assertEquals(PAYMENT, body.getValue("paymentId").jsonPrimitive.content)
            assertEquals(SECRET_REASON, body.getValue("reason").jsonPrimitive.content)
        }

    @Test
    fun approvedRetrySendsTheTokenAndAnotherKey() =
        runTest {
            core { request ->
                if (request.headers["X-Approval-Token"] == null) {
                    json(approvalProblem, HttpStatusCode.Forbidden)
                } else {
                    json(response(), HttpStatusCode.Created)
                }
            }.use { core ->
                val action = core.refundRequests.request(FOLIO, PAYMENT, input(), Intent())
                assertFailsWith<ApiError.ApprovalRequired> { action.run(null) }
                action.run("tok-gerente")
                assertEquals("tok-gerente", requests[1].headers["X-Approval-Token"])
                assertNotEquals(requests[0].headers["Idempotency-Key"], requests[1].headers["Idempotency-Key"])
            }
        }

    @Test
    fun twoRunsWithoutTokenOfTheSameIntentSendTheSameKey() =
        runTest {
            var calls = 0
            core { if (calls++ == 0) respondNetworkDown() else json(response(), HttpStatusCode.Created) }.use { core ->
                val action = core.refundRequests.request(FOLIO, PAYMENT, input(), Intent())
                runCatching { action.run(null) }
                action.run(null)
            }
            assertEquals(2, requests.size)
            assertEquals(requests[0].headers["Idempotency-Key"], requests[1].headers["Idempotency-Key"])
        }

    private fun MockRequestHandleScope.respondNetworkDown(): HttpResponseData = throw java.io.IOException("rede")

    @Test
    fun refusalsKeepTheirCodes() =
        runTest {
            listOf("REFUND_EXCEEDS_REFUNDABLE", "REFUND_REQUEST_NOT_INTEGRATED").forEach { code ->
                core { json(problem(code), HttpStatusCode.UnprocessableEntity) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.Problem> {
                            core.refundRequests.request(FOLIO, PAYMENT, input(), Intent()).run(null)
                        }
                    assertEquals(code, error.code)
                }
            }
        }

    @Test
    fun invalidInputThrowsBeforeTheNetworkWithoutTheReason() =
        runTest {
            val long = "x".repeat(201)
            val cases =
                listOf(
                    Triple(FOLIO, PAYMENT, input(amount = "0.00")),
                    Triple(FOLIO, PAYMENT, input(reason = "   ")),
                    Triple(FOLIO, PAYMENT, input(reason = long)),
                    Triple("nao-e-uuid", PAYMENT, input()),
                    Triple(FOLIO, "nao-e-uuid", input()),
                )
            core { json(response(), HttpStatusCode.Created) }.use { core ->
                cases.forEach { (folio, payment, value) ->
                    val error =
                        assertFailsWith<LocalValidationException> {
                            core.refundRequests.request(folio, payment, value, Intent())
                        }
                    assertFalse(error.message.orEmpty().contains(SECRET_REASON))
                }
                val reasonError =
                    assertFailsWith<LocalValidationException> {
                        core.refundRequests.request(FOLIO, PAYMENT, input(reason = long), Intent())
                    }
                assertFalse(reasonError.message.orEmpty().contains(long))
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun problemsFlagAmountAndReason() {
        assertEquals(emptySet(), input().problems())
        assertEquals(setOf(ProviderRefundProblem.AMOUNT), input(amount = "0.00").problems())
        assertEquals(setOf(ProviderRefundProblem.REASON), input(reason = "").problems())
        assertEquals(emptySet(), input(reason = "x".repeat(200)).problems())
        assertEquals(setOf(ProviderRefundProblem.REASON), input(reason = " " + "x".repeat(201)).problems())
    }

    @Test
    fun inputToStringHidesTheReason() {
        assertFalse(input().toString().contains(SECRET_REASON))
        assertEquals("ProviderRefundInput(amount=${Money.parse("50.00")})", input().toString())
    }

    @Test
    fun listFollowsTheCursorToTheEndInServerOrder() =
        runTest {
            val second = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f09"
            core { request ->
                if (request.url.parameters["cursor"] == null) {
                    json(page(listOf(response()), "c2"))
                } else {
                    json(page(listOf(response(id = second)), null))
                }
            }.use { core ->
                assertEquals(listOf(REQUEST, second), core.refundRequests.list(FOLIO).map { it.id })
            }
            assertEquals(2, requests.size)
            assertEquals("c2", requests[1].url.parameters["cursor"])
            assertEquals("/api/v1/folios/$FOLIO/refund-requests", requests[0].url.encodedPath)
        }

    @Test
    fun unknownValuesNullProviderAndFailureCodeBecomeDomainWithoutException() =
        runTest {
            val unknown = """{"refundStatus":"NOVO_STATUS","sending":"NOVO_ENVIO"}"""
            core {
                json(
                    page(
                        listOf(
                            response(status = "OUTRO", provider = null),
                            response(status = "FAILED", provider = unknown, failureCode = "CODIGO_NOVO"),
                        ),
                        null,
                    ),
                )
            }.use { core ->
                val (first, second) = core.refundRequests.list(FOLIO)
                assertEquals("OUTRO", first.status)
                assertNull(first.provider)
                assertEquals(RefundRequestProvider("NOVO_STATUS", "NOVO_ENVIO"), second.provider)
                assertEquals("CODIGO_NOVO", second.failureCode)
                assertEquals(RefundRequestStatuses.FAILED, second.status)
            }
        }

    @Test
    fun getReadsOneRequest() =
        runTest {
            core { json(response()) }.use { core ->
                assertEquals(REQUEST, core.refundRequests.get(FOLIO, REQUEST).id)
            }
            assertEquals("/api/v1/folios/$FOLIO/refund-requests/$REQUEST", requests.single().url.encodedPath)
        }

    @Test
    fun allocateSendsTheKeyAndReturnsTheRecordedRequest() =
        runTest {
            val intent = Intent()
            core { json(response(status = "RECORDED", refundPaymentId = REFUND_PAYMENT)) }.use { core ->
                val done = core.refundRequests.allocate(FOLIO, REQUEST, intent)
                assertEquals(RefundRequestStatuses.RECORDED, done.status)
                assertEquals(REFUND_PAYMENT, done.refundPaymentId)
            }
            val sent = requests.single()
            assertEquals(HttpMethod.Post, sent.method)
            assertEquals("/api/v1/folios/$FOLIO/refund-requests/$REQUEST/allocate", sent.url.encodedPath)
            assertEquals(intent.key, sent.headers["Idempotency-Key"])
        }

    @Test
    fun clientReportSendingWithExpiresAtIsReadWithoutError() =
        runTest {
            val clientReport =
                """{"refundStatus":"REQUESTED","sending":"CLIENT_REPORT","expiresAt":"2026-11-30T15:30:00Z"}"""
            core { json(page(listOf(response(provider = clientReport)), null)) }.use { core ->
                val request = core.refundRequests.list(FOLIO).single()
                assertEquals("CLIENT_REPORT", request.provider?.sending)
                assertEquals(
                    RefundRequestProvider("REQUESTED", "CLIENT_REPORT", "2026-11-30T15:30:00Z"),
                    request.provider,
                )
            }
        }

    private fun refundResult(nsu: String? = "654321") =
        CardResultInput(
            terminalId = "TEF_01",
            approved = true,
            amount = Money.parse("50.00"),
            nsu = nsu,
            authorizationCode = "AB12CD",
            brand = "VISA",
            last4 = "4242",
            acquirer = "SIMULADOR",
        )

    @Test
    fun reportCardResultPostsTheRefundResultWithTheKeyAndReturnsTheOutcome() =
        runTest {
            val intent = Intent()
            val outcome =
                core { json("""{"outcome":"SOMETHING_NEW"}""") }.use { core ->
                    core.refundRequests.reportCardResult(FOLIO, REQUEST, refundResult(), intent)
                }
            assertEquals("SOMETHING_NEW", outcome)
            val sent = requests.single()
            assertEquals(HttpMethod.Post, sent.method)
            assertEquals("/api/v1/folios/$FOLIO/refund-requests/$REQUEST/card-result", sent.url.encodedPath)
            assertEquals(intent.key, sent.headers["Idempotency-Key"])
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals("654321", body.getValue("nsu").jsonPrimitive.content)
            assertEquals("50.00", body.getValue("amount").jsonPrimitive.content)
            assertEquals("TEF_01", body.getValue("terminalId").jsonPrimitive.content)
        }

    @Test
    fun reportCardResultFailuresKeepTheCodeAndInvalidInputStaysOffTheNetwork() =
        runTest {
            core { json(problem("CARD_REPORT_CONFLICT"), HttpStatusCode.Conflict) }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> {
                        core.refundRequests.reportCardResult(FOLIO, REQUEST, refundResult(), Intent())
                    }
                assertEquals("CARD_REPORT_CONFLICT", error.code)
                assertEquals(409, error.status)
                assertFailsWith<LocalValidationException> {
                    core.refundRequests.reportCardResult("nao-e-uuid", REQUEST, refundResult(), Intent())
                }
                assertFailsWith<LocalValidationException> {
                    core.refundRequests.reportCardResult(FOLIO, REQUEST, refundResult(nsu = "12 34"), Intent())
                }
            }
            assertEquals(1, requests.size)
        }
}
