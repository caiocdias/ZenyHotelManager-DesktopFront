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
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val REQUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f03"
private const val COPY_AND_PASTE = "00020126580014br.gov.bcb.pix-segredo-do-copia-e-cola-7741"

/** A fachada dos pedidos de recebimento contra o `MockEngine`. */
class ReceiptRequestsFacadeTest {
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

    private fun pix(
        copy: String? = COPY_AND_PASTE,
        held: Boolean = false,
        requestStatus: String = "PENDING",
    ): String =
        """{"chargeStatus":"PENDING","copyAndPaste":${copy?.let { "\"$it\"" }},"expiresAt":"2026-11-29T15:30:00Z",""" +
            """"held":$held,"requestStatus":"$requestStatus","txid":"TX123"}"""

    private fun response(
        pix: String? = pix(),
        status: String = "AWAITING_PAYMENT",
    ): String =
        """{"amount":"150.00","confirmedAt":null,"deposit":true,"folioId":"$FOLIO","id":"$REQUEST",""" +
            """"method":"PIX","paymentId":null,"pix":$pix,"requestedAt":"2026-11-29T15:00:00Z",""" +
            """"requestedBy":"$USER","status":"$status"}"""

    private fun input(
        amount: String = "150.00",
        minutes: Int = 30,
    ) = ReceiptRequestInput(Money.parse(amount), deposit = true, expiresInMinutes = minutes)

    @Test
    fun requestSendsPixAmountDepositAndExpiryWithIdempotencyKey() =
        runTest {
            core { json(response(), HttpStatusCode.Created) }.use { core ->
                val created = core.receiptRequests.request(FOLIO, input(minutes = 45), Intent())
                assertEquals(REQUEST, created.id)
                assertEquals(Money.parse("150.00"), created.amount)
                assertEquals("AWAITING_PAYMENT", created.status)
            }
            val sent = requests.single()
            assertEquals(HttpMethod.Post, sent.method)
            assertEquals("/api/v1/folios/$FOLIO/receipt-requests", sent.url.encodedPath)
            assertTrue(sent.headers["Idempotency-Key"]?.isNotBlank() == true)
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals("PIX", body["method"]?.jsonPrimitive?.content)
            assertEquals("150.00", body["amount"]?.jsonPrimitive?.content)
            assertEquals("true", body["deposit"]?.jsonPrimitive?.content)
            assertEquals("45", body["expiresInMinutes"]?.jsonPrimitive?.content)
        }

    @Test
    fun requestWithoutCopyAndPasteIsPending() =
        runTest {
            core { json(response(pix(copy = null)), HttpStatusCode.Created) }.use { core ->
                val created = core.receiptRequests.request(FOLIO, input(), Intent())
                val charge = assertNotNullPix(created)
                assertNull(charge.copyAndPaste)
                assertEquals("PENDING", charge.requestStatus)
                assertFalse(charge.held)
            }
        }

    @Test
    fun heldHidesNothingButMarksHeld() =
        runTest {
            core { json(response(pix(held = true)), HttpStatusCode.OK) }.use { core ->
                val read = core.receiptRequests.get(FOLIO, REQUEST)
                val charge = assertNotNullPix(read)
                assertTrue(charge.held)
                assertEquals(COPY_AND_PASTE, charge.copyAndPaste)
                assertEquals("TX123", charge.txid)
                assertEquals("2026-11-29T15:30:00Z", charge.expiresAt)
            }
            assertEquals("/api/v1/folios/$FOLIO/receipt-requests/$REQUEST", requests.single().url.encodedPath)
        }

    @Test
    fun pageFilterAndCursorGoInTheQuery() =
        runTest {
            core { json("""{"items":[${response()}],"nextCursor":"prox"}""", HttpStatusCode.OK) }.use { core ->
                val page = core.receiptRequests.page(FOLIO, ReceiptRequestStatus.UNALLOCATED, "abc")
                assertEquals(1, page.items.size)
                assertEquals("prox", page.nextCursor)
            }
            val url = requests.single().url
            assertEquals("UNALLOCATED", url.parameters["status"])
            assertEquals("abc", url.parameters["cursor"])
        }

    @Test
    fun pageWithoutFilterOrCursorOmitsBoth() =
        runTest {
            core { json("""{"items":[],"nextCursor":null}""", HttpStatusCode.OK) }.use { core ->
                assertNull(core.receiptRequests.page(FOLIO, null, null).nextCursor)
            }
            assertNull(requests.single().url.parameters["status"])
            assertNull(requests.single().url.parameters["cursor"])
        }

    @Test
    fun allocateSendsIdempotencyKeyAndNoBody() =
        runTest {
            core { json(response(status = "RECORDED"), HttpStatusCode.OK) }.use { core ->
                val intent = Intent()
                val done = core.receiptRequests.allocate(FOLIO, REQUEST, intent)
                assertEquals("RECORDED", done.status)
                core.receiptRequests.allocate(FOLIO, REQUEST, intent)
                assertEquals(requests[0].headers["Idempotency-Key"], requests[1].headers["Idempotency-Key"])
            }
            val sent = requests.first()
            assertEquals(HttpMethod.Post, sent.method)
            assertEquals("/api/v1/folios/$FOLIO/receipt-requests/$REQUEST/allocate", sent.url.encodedPath)
            assertEquals("", bodies.first())
        }

    @Test
    fun invalidAmountOrExpiryIsRefusedBeforeNetwork() =
        runTest {
            core { json(response(), HttpStatusCode.Created) }.use { core ->
                listOf(
                    input(amount = "0.00"),
                    input(amount = "0.00".replace("0.00", "-1.00")),
                    input(amount = "1000000.01"),
                    input(minutes = 0),
                    input(minutes = 10081),
                ).forEach { bad ->
                    assertFailsWith<LocalValidationException> { core.receiptRequests.request(FOLIO, bad, Intent()) }
                }
                assertFailsWith<LocalValidationException> { core.receiptRequests.get("nao-e-uuid", REQUEST) }
                core.receiptRequests.request(FOLIO, input(amount = "0.01", minutes = 1), Intent())
                core.receiptRequests.request(FOLIO, input(amount = "1000000.00", minutes = 10080), Intent())
            }
            assertEquals(2, requests.size)
        }

    @Test
    fun toStringHidesCopyAndPaste() =
        runTest {
            core { json(response(), HttpStatusCode.OK) }.use { core ->
                val read = core.receiptRequests.get(FOLIO, REQUEST)
                assertFalse(read.toString().contains(COPY_AND_PASTE))
                assertFalse(assertNotNullPix(read).toString().contains(COPY_AND_PASTE))
                assertFalse(read.toString().contains("segredo"))
            }
        }

    private fun cardResponse(
        method: String = "CREDIT_CARD",
        card: String? =
            """{"mode":"SMART_POS","chargeStatus":"PENDING","held":false,"requestStatus":"PENDING",""" +
                """"terminalId":"RECEPCAO_01","acquirer":"ADQUIRENTE_X","verification":"UNVERIFIED"}""",
    ): String =
        """{"amount":"150.00","confirmedAt":null,"deposit":false,"folioId":"$FOLIO","id":"$REQUEST",""" +
            """"method":"$method","paymentId":null,"card":$card,"requestedAt":"2026-11-29T15:00:00Z",""" +
            """"requestedBy":"$USER","status":"AWAITING_PAYMENT"}"""

    private fun cardInput(
        amount: String = "150.00",
        method: CardMethod = CardMethod.CREDIT,
        terminal: String = "RECEPCAO_01",
        deposit: Boolean = false,
    ) = CardReceiptInput(Money.parse(amount), method, terminal, deposit)

    @Test
    fun requestCardSendsMethodSmartPosTerminalDepositAndKeyWithoutExpiry() =
        runTest {
            core { json(cardResponse(), HttpStatusCode.Created) }.use { core ->
                core.receiptRequests.requestCard(FOLIO, cardInput(), Intent())
                core.receiptRequests.requestCard(
                    FOLIO,
                    cardInput(method = CardMethod.DEBIT, deposit = true),
                    Intent(),
                )
            }
            assertEquals(2, requests.size)
            val sent = requests.first()
            assertEquals(HttpMethod.Post, sent.method)
            assertEquals("/api/v1/folios/$FOLIO/receipt-requests", sent.url.encodedPath)
            assertTrue(sent.headers["Idempotency-Key"]?.isNotBlank() == true)
            val credit = Json.parseToJsonElement(bodies[0]).jsonObject
            assertEquals("CREDIT_CARD", credit["method"]?.jsonPrimitive?.content)
            assertEquals("150.00", credit["amount"]?.jsonPrimitive?.content)
            assertEquals("false", credit["deposit"]?.jsonPrimitive?.content)
            assertEquals(
                "SMART_POS",
                credit["card"]
                    ?.jsonObject
                    ?.get("mode")
                    ?.jsonPrimitive
                    ?.content,
            )
            assertEquals(
                "RECEPCAO_01",
                credit["card"]
                    ?.jsonObject
                    ?.get("terminal")
                    ?.jsonPrimitive
                    ?.content,
            )
            assertFalse(credit.containsKey("expiresInMinutes"))
            val debit = Json.parseToJsonElement(bodies[1]).jsonObject
            assertEquals("DEBIT_CARD", debit["method"]?.jsonPrimitive?.content)
            assertEquals("true", debit["deposit"]?.jsonPrimitive?.content)
        }

    @Test
    fun requestCardInvalidInputIsRefusedBeforeNetwork() =
        runTest {
            core { json(cardResponse(), HttpStatusCode.Created) }.use { core ->
                listOf(
                    cardInput(terminal = "pos 1"),
                    cardInput(terminal = "A".repeat(33)),
                    cardInput(terminal = ""),
                    cardInput(amount = "0.00"),
                    cardInput(amount = "1000000.01"),
                ).forEach { bad ->
                    val failure =
                        assertFailsWith<LocalValidationException> {
                            core.receiptRequests.requestCard(FOLIO, bad, Intent())
                        }
                    assertFalse(failure.message.orEmpty().contains("pos 1"))
                }
                assertFailsWith<LocalValidationException> {
                    core.receiptRequests.requestCard("nao-e-uuid", cardInput(), Intent())
                }
                core.receiptRequests.requestCard(FOLIO, cardInput(amount = "0.01", terminal = "A".repeat(32)), Intent())
            }
            assertEquals(1, requests.size)
            assertEquals(setOf(CardReceiptProblem.TERMINAL), cardInput(terminal = "x y").problems())
            assertEquals(setOf(CardReceiptProblem.AMOUNT), cardInput(amount = "0.00").problems())
        }

    @Test
    fun cardTerminalsReturnsNicknamesInServerOrderOrEmpty() =
        runTest {
            core { json("""[{"terminal":"RECEPCAO_01"},{"terminal":"BAR-2"}]""", HttpStatusCode.OK) }.use { core ->
                assertEquals(listOf("RECEPCAO_01", "BAR-2"), core.receiptRequests.cardTerminals())
            }
            assertEquals("/api/v1/card-terminals", requests.single().url.encodedPath)
            requests.clear()
            core { json("[]", HttpStatusCode.OK) }.use { core ->
                assertEquals(emptyList(), core.receiptRequests.cardTerminals())
            }
        }

    @Test
    fun cardReachesTheDomainWithAllFieldsAndHidesTerminalAndAcquirerInToString() =
        runTest {
            core { json(cardResponse(), HttpStatusCode.OK) }.use { core ->
                val read = core.receiptRequests.get(FOLIO, REQUEST)
                val card = checkNotNull(read.card)
                assertEquals(
                    ReceiptRequestCard(
                        "SMART_POS",
                        "PENDING",
                        false,
                        "PENDING",
                        "RECEPCAO_01",
                        "ADQUIRENTE_X",
                        "UNVERIFIED",
                    ),
                    card,
                )
                assertNull(read.pix)
                assertFalse(read.toString().contains("RECEPCAO_01"))
                assertFalse(read.toString().contains("ADQUIRENTE_X"))
                assertFalse(card.toString().contains("RECEPCAO_01"))
                assertFalse(card.toString().contains("ADQUIRENTE_X"))
            }
        }

    @Test
    fun cardWithoutOptionalFieldsAndPixRequestHaveNullCard() =
        runTest {
            val tef = cardResponse(card = """{"mode":"TEF","chargeStatus":"FAILED"}""")
            core { json(tef, HttpStatusCode.OK) }.use { core ->
                val card = checkNotNull(core.receiptRequests.get(FOLIO, REQUEST).card)
                assertEquals(ReceiptRequestCard("TEF", "FAILED", null, null, null, null, null), card)
            }
            core { json(response(), HttpStatusCode.OK) }.use { core ->
                assertNull(core.receiptRequests.get(FOLIO, REQUEST).card)
            }
        }

    private fun assertNotNullPix(request: ReceiptRequest): ReceiptRequestPix =
        checkNotNull(request.pix) { "o pedido veio sem a cobrança Pix" }
}
