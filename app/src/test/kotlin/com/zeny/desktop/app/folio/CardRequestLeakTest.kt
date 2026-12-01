package com.zeny.desktop.app.folio

import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.PreferencesSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.facade.CardReceiptInput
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
import java.util.UUID
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val TERMINAL = "RECEPCAO_01"
private const val ACQUIRER = "ADQUIRENTE_SECRETO_X"
private const val WAIT_MILLIS = 10_000L
private const val STEP_MILLIS = 10L
private const val TERMINALS = """[{"terminal":"$TERMINAL"}]"""
private const val RESPONSE =
    """{"amount":"150.00","confirmedAt":null,"deposit":false,"folioId":"60000000-0000-0000-0000-000000000001",""" +
        """"id":"50000000-0000-0000-0000-0000000000a1","method":"CREDIT_CARD","paymentId":null,""" +
        """"card":{"mode":"SMART_POS","chargeStatus":"PENDING","held":false,"requestStatus":"SENT",""" +
        """"terminalId":"$TERMINAL","acquirer":"$ACQUIRER","verification":"UNVERIFIED"},""" +
        """"requestedAt":"2026-11-29T15:00:00Z","requestedBy":"80000000-0000-0000-0000-000000000001",""" +
        """"status":"AWAITING_PAYMENT"}"""

/** Terminal e adquirente do cartão, de ponta a ponta (HTTP real), não sobram em log, preferências nem `toString`. */
class CardRequestLeakTest {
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
        val (oldOut, oldErr) = System.out to System.err
        root.addHandler(capture)
        root.level = Level.ALL
        System.setOut(PrintStream(out, true))
        System.setErr(PrintStream(out, true))
        try {
            block()
        } finally {
            System.setOut(oldOut)
            System.setErr(oldErr)
            root.removeHandler(capture)
            root.level = previousLevel
        }
        return capture.lines.joinToString("\n") + out.toString()
    }

    @Test
    fun terminalAndAcquirerNeverReachLogsPreferencesOrToString() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/card-terminals") { exchange ->
            val bytes = TERMINALS.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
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
                            val terminals = source.cardTerminals()
                            val input = CardReceiptInput(Money.parse("150.00"), CardMethod.CREDIT, TERMINAL)
                            val created = source.requestCard(FOLIO_ID.toString(), input, Intent())
                            val read = source.get(FOLIO_ID.toString(), created.id)
                            texts = input.toString() + created + created.card + read + read.card
                            val state =
                                CardRequestState(source, scope, FOLIO_ID.toString(), terminals, null, {}, {})
                            state.amount = "150,00"
                            state.confirm()
                            withTimeout(WAIT_MILLIS) { while (!state.requested) delay(STEP_MILLIS) }
                            shown = state.situationText
                            texts += state.toString() + CardText.situation(created, TERMINAL)
                            state.close()
                        }
                    }
                }
            scope.cancel()
            val stored = node.keys().joinToString(" ") { "$it=${node.get(it, "")}" }
            assertTrue(shown.orEmpty().contains(TERMINAL), "o estado chegou a mostrar o terminal ao operador")
            listOf(TERMINAL, ACQUIRER).forEach {
                assertFalse(it in logged, "$it no log")
                assertFalse(it in stored, "$it nas preferências")
                assertFalse(it in texts, "$it no toString")
            }
        } finally {
            server.stop(0)
            node.removeNode()
        }
    }
}
