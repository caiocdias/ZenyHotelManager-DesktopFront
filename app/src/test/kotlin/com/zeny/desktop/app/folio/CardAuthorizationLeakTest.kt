package com.zeny.desktop.app.folio

import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.PreferencesSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.CardAuthorizationInput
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

private const val LEAK_TERMINAL = "RECEPCAO_01"
private const val BRAND = "BANDEIRA_SECRETA"
private const val LAST4 = "7391"
private const val NSU = "NSU998877"
private const val AUTH_CODE = "AUT4455"
private const val WAIT_MILLIS = 10_000L
private const val STEP_MILLIS = 10L
private const val AUTHORIZATION =
    """{"amount":"500.00","capturedAmount":"0.00","releasedAmount":"0.00",""" +
        """"folioId":"60000000-0000-0000-0000-000000000001",""" +
        """"id":"50000000-0000-0000-0000-0000000000b1","mode":"SMART_POS","status":"AUTHORIZED",""" +
        """"brand":"$BRAND","last4":"$LAST4","terminal":"$LEAK_TERMINAL","nsu":"$NSU",""" +
        """"authorizationCode":"$AUTH_CODE",""" +
        """"validUntil":"2026-12-10T15:00:00Z","reportExpiresAt":"2026-12-03T16:00:00Z",""" +
        """"requestedAt":"2026-12-03T15:00:00Z","requestedBy":"80000000-0000-0000-0000-000000000001"}"""
private const val RECEIPT =
    """{"amount":"300.00","deposit":false,"folioId":"60000000-0000-0000-0000-000000000001",""" +
        """"id":"50000000-0000-0000-0000-0000000000c1","method":"CREDIT_CARD","status":"AWAITING_PAYMENT",""" +
        """"card":{"mode":"SMART_POS","chargeStatus":"PENDING","held":false,""" +
        """"terminalId":"$LEAK_TERMINAL","requestStatus":"SENT","verification":"UNVERIFIED"},""" +
        """"requestedAt":"2026-12-03T15:00:00Z","requestedBy":"80000000-0000-0000-0000-000000000001"}"""

/** Terminal, bandeira, final, NSU e código de autorização da caução, de ponta a ponta (HTTP real), não vazam. */
class CardAuthorizationLeakTest {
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

    private fun HttpServer.answer(
        path: String,
        body: (method: String, uri: String) -> String,
    ) = createContext(path) { exchange ->
        exchange.requestBody.use { it.readBytes() }
        val bytes = body(exchange.requestMethod, exchange.requestURI.path).toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(if (exchange.requestMethod == "POST") 201 else 200, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    @Test
    fun cardDataNeverReachesLogsPreferencesOrToString() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val base = "/api/v1/folios/60000000-0000-0000-0000-000000000001"
        server.answer(
            "$base/card-authorization-requests/50000000-0000-0000-0000-0000000000b1/capture",
        ) { _, _ -> RECEIPT }
        server.answer("$base/card-authorization-requests") { method, uri ->
            if (method == "GET" && uri.endsWith("card-authorization-requests")) {
                """{"items":[$AUTHORIZATION],"nextCursor":null}"""
            } else {
                AUTHORIZATION
            }
        }
        server.answer("/api/v1/folios") { _, _ -> AUTHORIZATION }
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
            val logged =
                captured {
                    CoreConnection(ZenyCore(url, settings)).use { connection ->
                        val source = checkNotNull(connection.cardAuthorizationSource())
                        val receipts = checkNotNull(connection.receiptRequestSource())
                        texts = exercise(source, receipts, scope)
                    }
                }
            scope.cancel()
            val stored = node.keys().joinToString(" ") { "$it=${node.get(it, "")}" }
            listOf(LEAK_TERMINAL, BRAND, LAST4, NSU, AUTH_CODE).forEach {
                assertFalse(it in logged, "$it no log")
                assertFalse(it in stored, "$it nas preferências")
                assertFalse(it in texts, "$it no toString")
            }
        } finally {
            server.stop(0)
            node.removeNode()
        }
    }

    private fun exercise(
        source: CardAuthorizationSource,
        receipts: ReceiptRequestSource,
        scope: CoroutineScope,
    ): String =
        runBlocking {
            val folio = FOLIO_ID.toString()
            val input = CardAuthorizationInput(Money.parse("500.00"), LEAK_TERMINAL)
            val page = source.page(folio, null)
            val created = source.requestSmartPos(folio, input, Intent())
            val read = source.get(folio, created.id)
            val capture = source.capture(folio, created.id, Money.parse("300.00"), Intent())
            val released = source.release(folio, created.id, Intent())
            val request =
                CardAuthorizationRequestState(source, receipts, scope, folio, listOf(LEAK_TERMINAL), {}, {})
            request.amount = "500,00"
            request.terminal = LEAK_TERMINAL
            request.confirm()
            withTimeout(WAIT_MILLIS) { while (!request.requested) delay(STEP_MILLIS) }
            val captureState =
                CardAuthorizationCaptureState(source, receipts, scope, folio, read, null, {}, {}, {}, {})
            captureState.confirm()
            withTimeout(WAIT_MILLIS) { while (!captureState.requested) delay(STEP_MILLIS) }
            val release = CardAuthorizationReleaseState(source, scope, folio, read, {}, {})
            val text =
                input.toString() + page + page.items + created + read + capture + released + request +
                    captureState + release + release.text
            check(request.situationText.orEmpty().isNotBlank()) { "o estado mostra a situação ao operador" }
            request.close()
            captureState.close()
            release.close()
            text
        }
}
