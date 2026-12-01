package com.zeny.desktop.app.tef

import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PrintStream
import java.util.UUID
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.prefs.Preferences
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** NSU, autorização, bandeira e final de uma venda aprovada não sobram em preferências, `toString()` nem log. */
@OptIn(ExperimentalCoroutinesApi::class)
class TefLeakTest {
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

    private val stored = mutableListOf<String>()
    private val texts = mutableListOf<String>()
    private var answers = listOf<Any>(ApiError.Network(IOException("rede")), "RECORDED")

    /** Uma venda registrada (depois de um erro de rede) e outra que fica para conferência (`ESCALATED`). */
    private fun sellTwice(
        simulator: TefSimulator,
        journal: TefJournal,
        source: FakeReceiptRequestSource,
    ) = runTest {
        val flow = TefSaleFlow(simulator, journal, backgroundScope)
        val sale = tefSale(saleId = "00000000-0000-0000-0000-0000000000a1")
        val outcome = async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, sale) }
        runCurrent()
        simulator.choose(true)
        val recorded = assertIs<TefSaleOutcome.Recorded>(outcome.await())
        texts += listOf(sale.toString(), recorded.toString())
        answers = listOf(ApiError.Unexpected(403))
        val held = async { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, tefSale()) }
        runCurrent()
        simulator.choose(true)
        texts += held.await().toString()
        texts += journal.all().toString()
        texts += flow.recover().toString()
    }

    @Test
    fun cardDataNeverReachesPreferencesToStringOrLogs() {
        val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
        try {
            val tef = base.node("tef")
            TefStation(tef, { "true" }).terminalId = "caixa_01"
            val journal = PreferencesTefJournal(tef.node("journal"))
            val simulator = TefSimulator(PreferencesTefSimulatorStore(tef.node("simulator")), Random(99))
            val source = FakeReceiptRequestSource()
            source.reportCardResult = {
                stored += tef.dump()
                texts += journal.all().toString()
                val answer = answers.first()
                answers = answers.drop(1).ifEmpty { answers }
                if (answer is Throwable) throw answer
                answer as String
            }
            val logged = captured { sellTwice(simulator, journal, source) }
            stored += tef.dump()
            val input = source.reportCalls.first().input
            val approved =
                TefSaleResult.Approved(
                    checkNotNull(input.nsu),
                    checkNotNull(input.authorizationCode),
                    checkNotNull(input.brand),
                    checkNotNull(input.last4),
                    input.acquirer,
                )
            texts += approved.toString()
            assertTrue(stored.any { "CAIXA_01" in it }, "o terminal da estação está nas preferências")
            assertEquals(TefPhase.ESCALATED, journal.all().single().phase)
            val secrets = listOf(approved.nsu, approved.authorizationCode, approved.brand, approved.last4)
            secrets.forEach {
                assertFalse(stored.any { text -> it in text }, "dado do cartão nas preferências")
                assertFalse(texts.any { text -> it in text }, "dado do cartão no toString")
                assertFalse(it in logged, "dado do cartão no log")
            }
            assertEquals("Declined", TefSaleResult.Declined("05").toString(), "código de recusa no toString")
        } finally {
            base.removeNode()
        }
    }
}
