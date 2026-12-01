package com.zeny.desktop.app.folio

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.util.UUID
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val SENSITIVE = listOf("RECEPCAO_01", "ADQUIRENTE_X", "BANDEIRA_Y", "4242")

/** Terminal, adquirente, bandeira e final do cartão ficam na tela: nunca no `toString`, no log nem nas preferências. */
@OptIn(ExperimentalCoroutinesApi::class)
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

    @Test
    fun cardDataNeverReachesToStringLogsOrPreferences() {
        val node = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
        val root = Logger.getLogger("")
        val capture = Capture().apply { level = Level.ALL }
        val out = ByteArrayOutputStream()
        val (oldOut, oldErr) = System.out to System.err
        var texts = ""
        var shown: String? = null
        root.addHandler(capture)
        System.setOut(PrintStream(out, true))
        System.setErr(PrintStream(out, true))
        try {
            runTest {
                val source = FakeReceiptRequestSource()
                source.requestCard = { _, _ ->
                    cardRequestOf(
                        terminalId = "RECEPCAO_01",
                        acquirer = "ADQUIRENTE_X",
                        verification = "PROVIDER_CONFIRMED",
                    )
                }
                val state =
                    CardRequestState(
                        source,
                        backgroundScope,
                        FOLIO_ID.toString(),
                        listOf("RECEPCAO_01"),
                        null,
                        {},
                        {},
                    )
                state.amount = "150,00"
                state.confirm()
                runCurrent()
                advanceTimeBy(6_000)
                val request = cardRequestOf(terminalId = "RECEPCAO_01", acquirer = "ADQUIRENTE_X")
                texts = state.toString() + request.toString() + request.card.toString()
                shown = state.situationText
                state.close()
            }
        } finally {
            System.setOut(oldOut)
            System.setErr(oldErr)
            root.removeHandler(capture)
        }
        val stored = node.keys().joinToString(" ") { "$it=${node.get(it, "")}" }
        val logged = capture.lines.joinToString("\n") + out.toString()
        assertTrue(shown.orEmpty().contains("RECEPCAO_01"), "o terminal aparece na tela")
        assertEquals("", stored, "nada foi gravado nas preferências")
        SENSITIVE.forEach {
            assertFalse(it in texts, "$it no toString")
            assertFalse(it in logged, "$it no log")
        }
        node.removeNode()
    }
}
