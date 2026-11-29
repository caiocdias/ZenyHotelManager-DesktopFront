package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.json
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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val AGENT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c21"
private const val PRINTER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c22"
private const val RESERVATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c23"
private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c24"
private const val JOB = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c25"
private const val ETAG = "\"3\""
private const val SECRET_TOKEN = "zpa_segredo-que-nunca-aparece"
private const val AGENT_JSON = """{"active":true,"id":"$AGENT","lastSeenAt":null,"name":"Recepção","version":1}"""
private const val PRINTER_JSON =
    """{"active":true,"address":"tcp://10.0.0.5:9100","agentId":"$AGENT","id":"$PRINTER","kind":"THERMAL_ESCPOS","name":"Balcão"}"""
private const val ACCEPTED = """{"printJobId":"$JOB"}"""

/** A fachada de impressão (agentes, impressoras, fila e envio de documentos) contra o `MockEngine`. */
class PrintingFacadeTest {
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

    @Test
    fun documentPrintSendsIdempotencyKeyAndPrinterId() =
        runTest {
            val intent = Intent()
            core { json(ACCEPTED, HttpStatusCode.Accepted) }.use { core ->
                assertEquals(JOB, core.printing.printRegistrationCard(RESERVATION, PRINTER, intent))
                assertEquals(JOB, core.printing.printConfirmation(RESERVATION, PRINTER, Intent()))
            }
            assertEquals(HttpMethod.Post, requests[0].method)
            assertEquals("/api/v1/reservations/$RESERVATION/registration-card/print", requests[0].url.encodedPath)
            assertEquals(intent.key, requests[0].headers["Idempotency-Key"])
            assertEquals(PRINTER, body(0).getValue("printerId").jsonPrimitive.content)
            assertEquals("/api/v1/reservations/$RESERVATION/confirmation/print", requests[1].url.encodedPath)
            assertEquals(PRINTER, body(1).getValue("printerId").jsonPrimitive.content)
        }

    @Test
    fun sameIntentReusesTheKey() =
        runTest {
            val intent = Intent()
            core { json(ACCEPTED, HttpStatusCode.Accepted) }.use { core ->
                core.printing.printConfirmation(RESERVATION, PRINTER, intent)
                core.printing.printConfirmation(RESERVATION, PRINTER, intent)
                core.printing.printConfirmation(RESERVATION, PRINTER, Intent())
            }
            assertEquals(requests[0].headers["Idempotency-Key"], requests[1].headers["Idempotency-Key"])
            assertTrue(requests[2].headers["Idempotency-Key"] != requests[0].headers["Idempotency-Key"])
        }

    @Test
    fun statementSendsAudience() =
        runTest {
            val intent = Intent()
            core { json(ACCEPTED, HttpStatusCode.Accepted) }.use { core ->
                core.printing.printStatement(FOLIO, StatementAudience.GUEST, PRINTER, intent)
                core.printing.printStatement(FOLIO, StatementAudience.INTERNAL, PRINTER, Intent())
            }
            assertEquals("/api/v1/folios/$FOLIO/statement/print", requests[0].url.encodedPath)
            assertEquals("GUEST", requests[0].url.parameters["audience"])
            assertEquals("INTERNAL", requests[1].url.parameters["audience"])
            assertEquals(intent.key, requests[0].headers["Idempotency-Key"])
        }

    @Test
    fun updateSendsIfMatchWithoutKind() =
        runTest {
            core { json(PRINTER_JSON, HttpStatusCode.OK, HttpHeaders.ETag to "\"4\"") }.use { core ->
                val saved = core.printing.updatePrinter(PRINTER, "Balcão", "tcp://10.0.0.5:9100", AGENT, ETAG)
                assertEquals("\"4\"", saved.etag)
                assertEquals("THERMAL_ESCPOS", saved.value.kind)
            }
            assertEquals(HttpMethod.Put, requests.single().method)
            assertEquals("/api/v1/printers/$PRINTER", requests.single().url.encodedPath)
            assertEquals(ETAG, requests.single().headers[HttpHeaders.IfMatch])
            assertEquals(setOf("name", "address", "agentId"), body(0).keys)
        }

    @Test
    fun printerReadKeepsTheEtagAndCreateSendsKind() =
        runTest {
            core { json(PRINTER_JSON, HttpStatusCode.OK, HttpHeaders.ETag to ETAG) }.use { core ->
                assertEquals(ETAG, core.printing.printer(PRINTER).etag)
                core.printing.createPrinter("Balcão", PrinterKind.A4_PDF, "tcp://10.0.0.5:9100", AGENT)
                core.printing.deactivatePrinter(PRINTER)
            }
            assertEquals("A4_PDF", body(1).getValue("kind").jsonPrimitive.content)
            assertEquals("/api/v1/printers/$PRINTER/deactivate", requests[2].url.encodedPath)
        }

    @Test
    fun jobsFiltersGoInTheQuery() =
        runTest {
            val job =
                """{"attempts":0,"createdAt":"2026-11-10T12:00:00Z","documentType":"billing.statement","id":"$JOB",
                "printerId":"$PRINTER","status":"PENDING"}"""
            core { json("""{"items":[$job],"nextCursor":"abc"}""", HttpStatusCode.OK) }.use { core ->
                val page = core.printing.jobs(PrintJobStatus.FAILED, PRINTER, "cur", 20)
                assertEquals("abc", page.nextCursor)
                assertEquals("PENDING", page.items.single().status)
                assertNull(page.items.single().sentAt)
                core.printing.jobs(null, null, null)
            }
            val first = requests[0].url.parameters
            assertEquals("FAILED", first["status"])
            assertEquals(PRINTER, first["printerId"])
            assertEquals("cur", first["cursor"])
            assertEquals("20", first["limit"])
            val second = requests[1].url.parameters
            assertNull(second["status"])
            assertNull(second["printerId"])
            assertNull(second["cursor"])
        }

    @Test
    fun invalidNameOrAddressIsRefusedBeforeNetwork() =
        runTest {
            core { json(PRINTER_JSON, HttpStatusCode.OK) }.use { core ->
                val bad = listOf("", " ", "x".repeat(101), "a\nb")
                bad.forEach {
                    assertFailsWith<LocalValidationException> { core.printing.createAgent(it) }
                    assertFailsWith<LocalValidationException> {
                        core.printing.createPrinter(it, PrinterKind.A4_PDF, "tcp://h:1", AGENT)
                    }
                }
                listOf("", "tcp://a b", "x".repeat(256), "tcp://a\tb").forEach {
                    assertFailsWith<LocalValidationException> {
                        core.printing.createPrinter("Balcão", PrinterKind.A4_PDF, it, AGENT)
                    }
                    assertFailsWith<LocalValidationException> {
                        core.printing.updatePrinter(PRINTER, "Balcão", it, AGENT, ETAG)
                    }
                }
                assertFailsWith<LocalValidationException> {
                    core.printing.updatePrinter(PRINTER, "Balcão", "tcp://h:1", AGENT, " ")
                }
                assertFailsWith<LocalValidationException> { core.printing.rotateToken("não-é-uuid") }
            }
            assertTrue(requests.isEmpty(), "nada vai à rede")
        }

    @Test
    fun createAgentSendsNoIdempotencyKey() =
        runTest {
            core { json(tokenJson(), HttpStatusCode.Created) }.use { core ->
                val issued = core.printing.createAgent("Recepção")
                assertEquals(SECRET_TOKEN, issued.token)
                assertEquals("Recepção", issued.agent.name)
            }
            assertEquals("/api/v1/print-agents", requests.single().url.encodedPath)
            assertFalse(requests.single().headers.contains("Idempotency-Key"))
            assertEquals("Recepção", body(0).getValue("name").jsonPrimitive.content)
        }

    @Test
    fun agentsListReadRotateAndDeactivate() =
        runTest {
            core { request ->
                when {
                    request.url.encodedPath.endsWith("/rotate-token") -> {
                        json(tokenJson(), HttpStatusCode.OK)
                    }

                    request.method == HttpMethod.Get && request.url.encodedPath.endsWith("/print-agents") -> {
                        json("[$AGENT_JSON]", HttpStatusCode.OK)
                    }

                    request.url.encodedPath.endsWith("/deactivate") -> {
                        json(AGENT_JSON.replace("\"active\":true", "\"active\":false"), HttpStatusCode.OK)
                    }

                    else -> {
                        json(AGENT_JSON, HttpStatusCode.OK)
                    }
                }
            }.use { core ->
                assertEquals(1, core.printing.agents().size)
                assertEquals(AGENT, core.printing.agent(AGENT).id)
                assertEquals(SECRET_TOKEN, core.printing.rotateToken(AGENT).token)
                assertEquals(false, core.printing.deactivateAgent(AGENT).active)
            }
            assertEquals("/api/v1/print-agents/$AGENT/rotate-token", requests[2].url.encodedPath)
            assertEquals("/api/v1/print-agents/$AGENT/deactivate", requests[3].url.encodedPath)
        }

    @Test
    fun issuedTokenToStringHidesTheToken() {
        val agent = PrintAgent(AGENT, "Recepção", true, null, 1)
        val issued = IssuedAgentToken(agent, SECRET_TOKEN)
        assertFalse(issued.toString().contains(SECRET_TOKEN))
        assertFalse(issued.toString().contains("zpa_"))
    }

    private fun tokenJson() =
        """{"active":true,"id":"$AGENT","lastSeenAt":null,"name":"Recepção","token":"$SECRET_TOKEN","version":1}"""
}
