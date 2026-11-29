package com.zeny.desktop.app.folio

import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.PreferencesSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.ReceiptRequestInput
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.net.InetSocketAddress
import java.time.ZoneOffset
import java.util.UUID
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val SECRET = "00020126580014br.gov.bcb.pix-segredo-real-do-copia-e-cola-9917"
private const val WAIT_MILLIS = 10_000L
private const val STEP_MILLIS = 10L
private const val RESPONSE =
    """{"amount":"150.00","confirmedAt":null,"deposit":false,"folioId":"60000000-0000-0000-0000-000000000001",""" +
        """"id":"50000000-0000-0000-0000-0000000000a1","method":"PIX","paymentId":null,""" +
        """"pix":{"chargeStatus":"PENDING","copyAndPaste":"$SECRET","expiresAt":"2026-11-29T15:30:00Z",""" +
        """"held":false,"requestStatus":"PENDING","txid":"TX123"},"requestedAt":"2026-11-29T15:00:00Z",""" +
        """"requestedBy":"80000000-0000-0000-0000-000000000001","status":"AWAITING_PAYMENT"}"""

/** O copia e cola de verdade, de ponta a ponta, não sobra em log, em preferências nem no `toString`. */
class PixRequestLeakTest {
    private class Capture : Handler() {
        val lines = mutableListOf<String>()

        override fun publish(record: LogRecord) {
            lines +=
                listOfNotNull(record.message, record.parameters?.joinToString(), record.thrown?.toString())
                    .joinToString(" ")
        }

        override fun flush() = Unit

        override fun close() = Unit
    }

    /** Roda [block] guardando o `java.util.logging` e a saída padrão. */
    private fun captured(block: () -> Unit): String {
        val root = Logger.getLogger("")
        val capture = Capture().apply { level = Level.ALL }
        val previousLevel = root.level
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val (oldOut, oldErr) = System.out to System.err
        root.addHandler(capture)
        root.level = Level.ALL
        System.setOut(PrintStream(out, true))
        System.setErr(PrintStream(err, true))
        try {
            block()
        } finally {
            System.setOut(oldOut)
            System.setErr(oldErr)
            root.removeHandler(capture)
            root.level = previousLevel
        }
        return capture.lines.joinToString("\n") + out.toString() + err.toString()
    }

    @Test
    fun copyAndPasteNeverReachesLogsOrPreferences() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/folios") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            val bytes = RESPONSE.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(if (exchange.requestMethod == "POST") 201 else 200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val node = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
        try {
            val url = checkNotNull(ServerUrl.parse("http://127.0.0.1:${server.address.port}"))
            val settings = PreferencesSettings(node)
            settings.lastLogin = "admin"
            settings.serverUrl = url.value
            check(settings.deviceId.isNotBlank())
            val scope = CoroutineScope(SupervisorJob())
            var shown: String? = null
            var texts = ""
            val logged =
                captured {
                    CoreConnection(ZenyCore(url, settings)).use { connection ->
                        val source = checkNotNull(connection.receiptRequestSource())
                        runBlocking {
                            val input = ReceiptRequestInput(Money.parse("150.00"))
                            val created = source.request(FOLIO_ID.toString(), input, Intent())
                            source.get(FOLIO_ID.toString(), created.id)
                            texts = created.toString() + created.pix.toString()
                            val state =
                                PixRequestState(source, scope, FOLIO_ID.toString(), null, { ZoneOffset.UTC }, {}, {})
                            state.amount = "150,00"
                            state.confirm()
                            withTimeout(WAIT_MILLIS) { while (!state.requested) delay(STEP_MILLIS) }
                            shown = state.copyAndPaste
                            texts += state.toString()
                            state.close()
                        }
                    }
                }
            scope.cancel()
            val stored = node.keys().joinToString(" ") { "$it=${node.get(it, "")}" } + node.keys().joinToString()
            assertTrue(
                node.keys().none { key -> SECRET in key || SECRET in node.get(key, "") },
                "nenhuma chave nem valor do nó de preferências contém o copia e cola",
            )
            assertTrue(SECRET == shown, "o estado chegou a mostrar o copia e cola ao operador")
            assertFalse(SECRET in logged, "copia e cola no log")
            assertFalse(SECRET in stored, "copia e cola nas preferências")
            assertFalse(SECRET in texts, "copia e cola no toString")
        } finally {
            server.stop(0)
            node.removeNode()
        }
    }
}
