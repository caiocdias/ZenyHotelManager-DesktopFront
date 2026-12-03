package com.zeny.desktop.app.reception

import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.stayDepositFollowUps
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.PreferencesSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.CheckInGuest
import com.zeny.desktop.core.facade.CheckInInput
import com.zeny.desktop.core.facade.StayDepositMode
import com.zeny.desktop.core.http.Intent
import de.quati.kotlin.util.Option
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val SD_TERMINAL = "RECEPCAO_77"
private const val SD_BRAND = "BANDEIRA_OCULTA"
private const val SD_LAST4 = "8162"
private const val SD_NSU = "NSU554433"
private const val SD_AUTH_CODE = "AUT9911"
private const val SD_AMOUNT_TYPED = "4.321,09"
private const val SD_AMOUNT_SENT = "4321.09"
private const val SD_WAIT_MILLIS = 10_000L
private const val SD_STEP_MILLIS = 10L
private const val SD_RESERVATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e77"
private const val SD_GUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c77"
private const val SD_FOLIO = "60000000-0000-0000-0000-000000000077"
private const val SD_REQUEST = "50000000-0000-0000-0000-0000000000d7"
private const val SD_AUTHORIZATION =
    """{"amount":"$SD_AMOUNT_SENT","capturedAmount":"0.00","releasedAmount":"0.00",""" +
        """"folioId":"$SD_FOLIO","id":"$SD_REQUEST","mode":"SMART_POS","status":"AUTHORIZED",""" +
        """"brand":"$SD_BRAND","last4":"$SD_LAST4","terminal":"$SD_TERMINAL","nsu":"$SD_NSU",""" +
        """"authorizationCode":"$SD_AUTH_CODE",""" +
        """"validUntil":"2026-12-10T15:00:00Z","reportExpiresAt":"2026-12-03T16:00:00Z",""" +
        """"requestedAt":"2026-12-03T15:00:00Z","requestedBy":"80000000-0000-0000-0000-000000000001"}"""
private const val SD_CHECK_IN =
    """{"reservation":{"adults":2,"arrival":"2026-12-03","bookingId":"70000000-0000-0000-0000-000000000077",""" +
        """"children":0,"code":"R-77","dayUse":false,"departure":"2026-12-05","folioId":"$SD_FOLIO",""" +
        """"guests":[],"id":"$SD_RESERVATION","roomTypeId":"71000000-0000-0000-0000-000000000077",""" +
        """"status":"CHECKED_IN","version":2},"restrictionAlerts":[],""" +
        """"room":{"housekeepingStatus":"INSPECTED","inspectionPending":false,"number":"707",""" +
        """"occupancy":"OCCUPIED","roomId":"72000000-0000-0000-0000-000000000077","version":3},""" +
        """"deposit":{"cardAuthorizationRequestId":"$SD_REQUEST","folioId":"$SD_FOLIO","method":"CARD"}}"""

/**
 * A caução integrada do check-in, de ponta a ponta (HTTP real): o terminal e o valor vão no corpo, e o terminal, a
 * bandeira, o final, o NSU e o código de autorização lidos depois do check-in não vão para log, preferências nem
 * `toString` (ADR 0017), no padrão do `CardAuthorizationLeakTest`.
 */
class StayDepositLeakTest {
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

    private val bodies = CopyOnWriteArrayList<String>()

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
        status: Int,
        body: String,
    ) = createContext(path) { exchange ->
        bodies += exchange.requestBody.use { it.readBytes() }.decodeToString()
        val bytes = body.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    @Test
    fun depositCardDataNeverReachesLogsPreferencesOrToString() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.answer("/api/v1/card-terminals", 200, """[{"terminal":"$SD_TERMINAL"}]""")
        server.answer("/api/v1/reservations/$SD_RESERVATION/check-in", 200, SD_CHECK_IN)
        server.answer("/api/v1/folios/$SD_FOLIO/card-authorization-requests/$SD_REQUEST", 200, SD_AUTHORIZATION)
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
                        texts = exercise(connection, scope)
                    }
                }
            scope.cancel()
            // Controle positivo: o terminal e o valor digitado em pt-BR chegaram ao servidor no corpo do check-in.
            val sent = bodies.single { "deposit" in it }
            assertTrue(""""terminal":"$SD_TERMINAL"""" in sent, sent)
            assertTrue(""""amount":"$SD_AMOUNT_SENT"""" in sent, sent)
            assertFalse("preAuthorization" in sent, sent)
            assertFalse("expiresInMinutes" in sent, sent)
            val stored = node.keys().joinToString(" ") { "$it=${node.get(it, "")}" }
            // O valor só não pode ir para o toString (o log do JDK pode trazer qualquer sequência de dígitos).
            assertFalse("4321" in texts, "valor no toString")
            listOf(SD_TERMINAL, SD_BRAND, SD_LAST4, SD_NSU, SD_AUTH_CODE).forEach {
                assertFalse(it in logged, "$it no log: " + logged.lines().filter { l -> it in l }.take(3))
                assertFalse(it in stored, "$it nas preferências")
                assertFalse(it in texts, "$it no toString")
            }
        } finally {
            server.stop(0)
            node.removeNode()
        }
    }

    private fun exercise(
        connection: CoreConnection,
        scope: CoroutineScope,
    ): String =
        runBlocking {
            val receipts = checkNotNull(connection.receiptRequestSource())
            val authorizations = checkNotNull(connection.cardAuthorizationSource())
            val reception = connection.receptionSource()
            val option = StayDepositOptionState(setOf("billing.payments.receive"), receipts, false, scope) {}
            option.load()
            withTimeout(SD_WAIT_MILLIS) { while (!option.available) delay(SD_STEP_MILLIS) }
            option.enabled = true
            option.amount = SD_AMOUNT_TYPED
            val deposit = checkNotNull(option.input()) { "a opção montou a caução" }
            assertEquals(StayDepositMode.SMART_POS, deposit.mode)
            val input = CheckInInput(listOf(CheckInGuest(SD_GUEST, true)), 2, null, null, deposit)
            val response = reception.checkIn(SD_RESERVATION, input, Intent()).run(null).value
            val requested = (response.deposit as? Option.Some)?.value
            val followUp =
                checkNotNull(requested?.let { stayDepositFollowUps(authorizations, null, scope)(it, deposit) })
            followUp.start()
            withTimeout(SD_WAIT_MILLIS) { while (followUp.situationText == null) delay(SD_STEP_MILLIS) }
            // A tela pode mostrar a situação ao operador; o que não pode é o toString levar o dado do cartão.
            check(followUp.situationText.orEmpty().isNotBlank()) { "o acompanhamento mostra a situação" }
            val text = listOf(option, deposit, input, followUp, response.deposit).joinToString("|")
            followUp.close()
            text
        }
}
