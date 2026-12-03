package com.zeny.desktop.app.tef

import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * O NSU da pré-autorização, o NSU, a autorização, a bandeira e o final da pré-autorização, da captura e da liberação
 * aprovadas não sobram em preferências, `toString()` nem log.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TefOperationLeakTest {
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
    private val rigs = mutableListOf<TefOperationRig>()

    private fun operateAll(tef: Preferences) =
        runTest {
            val journal = PreferencesTefJournal(tef.node("journal"))
            val store = PreferencesTefSimulatorStore(tef.node("simulator"))
            val ids = listOf("op-pre", "op-captura", "op-liberacao")
            cautionKinds.zip(ids).forEachIndexed { i, (kind, id) ->
                val rig = TefOperationRig(kind, this, journal, store, seed = 31 + i, operationId = id)
                rigs += rig
                rig.respond(ApiError.Network(IOException("rede")), "RECORDED")
                val outcome = rig.start(rig.flow())
                runCurrent()
                texts += listOf(rig.op.toString(), rig.simulator.prompt.toString())
                stored += tef.dump()
                rig.simulator.choose(true)
                texts += assertIs<TefSaleOutcome.Recorded>(outcome.await()).toString()
            }
            val held =
                TefOperationRig(TefOperationKind.RELEASE, this, journal, store, seed = 40, operationId = "op-retida")
            rigs += held
            held.respond(ApiError.Unexpected(403))
            val flow = held.flow()
            texts += held.chosen(flow).toString()
            texts += journal.all().toString()
            stored += tef.dump()
            texts += TefSaleFlow(held.terminal, journal, backgroundScope).recover().toString()
            rigs.forEach { rig -> rig.reports.forEach { texts += it.journalAt.toString() } }
        }

    @Test
    fun cardDataNeverReachesPreferencesToStringOrLogs() {
        val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
        try {
            val tef = base.node("tef")
            TefStation(tef, { "true" }).terminalId = "caixa_01"
            val logged = captured { operateAll(tef) }
            stored += tef.dump()
            val inputs = rigs.flatMap { rig -> rig.reports.map { it.input } }.filter { it.approved }
            val results =
                inputs.map {
                    TefSaleResult.Approved(
                        checkNotNull(it.nsu),
                        checkNotNull(it.authorizationCode),
                        checkNotNull(it.brand),
                        checkNotNull(it.last4),
                        it.acquirer,
                    )
                }
            texts += results.map { it.toString() }
            assertTrue(stored.any { "CAIXA_01" in it }, "o terminal da estação está nas preferências")
            assertTrue(rigs.drop(1).all { it.terminal.authorizationNsus.isNotEmpty() })
            val secrets =
                listOf(AUTHORIZATION_NSU) +
                    results.flatMap { listOf(it.nsu, it.authorizationCode, it.brand, it.last4) }
            secrets.forEach {
                assertFalse(stored.any { text -> it in text }, "dado do cartão nas preferências: $it")
                assertFalse(texts.any { text -> it in text }, "dado do cartão no toString: $it")
                assertFalse(it in logged, "dado do cartão no log: $it")
            }
        } finally {
            base.removeNode()
        }
    }
}
