package com.zeny.desktop.app.folio

import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.PreferencesSettings
import com.zeny.desktop.core.config.ServerUrl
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

private const val REASON = "Motivo-sigiloso-da-devolucao-7741"
private const val TOKEN = "token-de-aprovacao-sigiloso-5519"
private const val WAIT_MILLIS = 10_000L
private const val STEP_MILLIS = 10L
private const val RESPONSE =
    """{"amount":"50.00","approvalId":null,"approvedBy":null,"deposit":false,"failureCode":null,""" +
        """"folioId":"60000000-0000-0000-0000-000000000001","id":"60000000-0000-0000-0000-0000000000b1",""" +
        """"method":"PIX","paymentId":"70000000-0000-0000-0000-0000000000c1",""" +
        """"provider":{"refundStatus":"PENDING","sending":"SENT"},"refundPaymentId":null,""" +
        """"requestedAt":"2026-11-30T15:00:00Z","requestedBy":"80000000-0000-0000-0000-000000000001",""" +
        """"settledAt":null,"status":"AWAITING_REFUND"}"""

/** O motivo e o token de aprovação da devolução, de ponta a ponta, não sobram em log, preferências nem `toString`. */
class ProviderRefundLeakTest {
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
    fun reasonAndApprovalTokenNeverReachLogsOrPreferences() {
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
            var texts = ""
            var sent = false
            val logged =
                captured {
                    CoreConnection(ZenyCore(url, settings)).use { connection ->
                        val source = checkNotNull(connection.refundRequestSource())
                        runBlocking {
                            val row = pixRow()
                            val state =
                                ProviderRefundState(
                                    source,
                                    scope,
                                    FOLIO_ID.toString(),
                                    row,
                                    { action -> action.run(TOKEN) },
                                    null,
                                    {},
                                    {},
                                )
                            state.reason = REASON
                            state.confirm()
                            withTimeout(WAIT_MILLIS) { while (!state.requested) delay(STEP_MILLIS) }
                            sent = state.requested
                            texts = state.toString() + row.toString() + state.errors + state.message
                            state.close()
                        }
                    }
                }
            scope.cancel()
            val stored = node.keys().joinToString(" ") { "$it=${node.get(it, "")}" } + node.keys().joinToString()
            assertTrue(sent, "o pedido chegou ao servidor falso")
            listOf(REASON, TOKEN).forEach { secret ->
                assertFalse(secret in logged, "$secret no log")
                assertFalse(secret in stored, "$secret nas preferências")
                assertFalse(secret in texts, "$secret no toString")
            }
        } finally {
            server.stop(0)
            node.removeNode()
        }
    }
}
