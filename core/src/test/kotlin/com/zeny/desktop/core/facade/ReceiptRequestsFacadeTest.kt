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

    private fun assertNotNullPix(request: ReceiptRequest): ReceiptRequestPix =
        checkNotNull(request.pix) { "o pedido veio sem a cobrança Pix" }
}
