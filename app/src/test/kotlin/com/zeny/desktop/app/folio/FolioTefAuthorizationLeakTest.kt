package com.zeny.desktop.app.folio

import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import com.zeny.desktop.core.facade.CardAuthorizationPage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.util.UUID
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.prefs.Preferences
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

private const val SECRET_NSU = "NSU-SECRETO-9087"

/** O NSU da pré-autorização lido do servidor não vai a texto de tela, `toString()` de estado nem log. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class FolioTefAuthorizationLeakTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-caution-leak")
    private val lock = checkNotNull(TefInstanceLock.acquire(dir))

    @AfterTest
    fun cleanUp() {
        lock.close()
        base.removeNode()
        dir.deleteRecursively()
    }

    private class Capture : Handler() {
        val lines = mutableListOf<String>()

        override fun publish(record: LogRecord) {
            lines +=
                listOfNotNull(
                    record.message,
                    record.parameters?.joinToString(),
                    record.thrown?.toString(),
                ).joinToString(" ")
        }

        override fun flush() = Unit

        override fun close() = Unit
    }

    private fun TestScope.wiredState(simulator: TefSimulator): FolioState {
        val authorizations = FakeCardAuthorizationSource()
        authorizations.authorizationNsu = { SECRET_NSU }
        authorizations.page = { CardAuthorizationPage(listOf(cardAuthorizationOf(mode = "TEF")), null) }
        val station = TefStation(base.node("tef"), { "true" }, lock).also { it.terminalId = "CAIXA_01" }
        val flow = TefSaleFlow(simulator, MemoryTefJournal(), backgroundScope)
        val wiring =
            FolioWiring(
                FakeFolioSource(),
                setOf("billing.folios.read", "billing.payments.receive"),
                { it.run(null) },
                null,
                null,
                receipts = FakeReceiptRequestSource(),
                cardAuthorizations = authorizations,
                tef = TefDesk(station, simulator, flow, backgroundScope),
            )
        return FolioState(wiring, backgroundScope, FOLIO_ID.toString()).also {
            it.start()
            runCurrent()
        }
    }

    /** Captura e libera pelo simulador e devolve tudo o que as telas e os estados poderiam mostrar. */
    private fun TestScope.operate(
        state: FolioState,
        simulator: TefSimulator,
    ): List<String> {
        state.openCardAuthorizationCapture(AUTHORIZATION_ID)
        val capture = assertNotNull(state.tefAuthorizationCapture)
        capture.confirm()
        runCurrent()
        simulator.choose(true)
        runCurrent()
        val seen = listOf(capture.toString(), capture.operation.toString(), capture.operation.resultText.orEmpty())
        state.finishTefAuthorizationCapture()

        state.releaseCardAuthorization(AUTHORIZATION_ID)
        val release = assertNotNull(state.tefAuthorizationRelease)
        release.confirm()
        runCurrent()
        simulator.choose(true)
        runCurrent()
        return seen + listOf(release.toString(), release.text, release.operation.resultText.orEmpty(), state.toString())
    }

    @Test
    fun theAuthorizationNsuNeverReachesStatesTextsOrLogs() =
        runTest {
            val root = Logger.getLogger("")
            val capture = Capture().apply { level = Level.ALL }
            val out = ByteArrayOutputStream()
            val (oldOut, oldErr) = System.out to System.err
            root.addHandler(capture)
            System.setOut(PrintStream(out, true))
            System.setErr(PrintStream(out, true))
            val seen =
                try {
                    val simulator = TefSimulator(MemoryTefSimulatorStore())
                    operate(wiredState(simulator), simulator)
                } finally {
                    System.setOut(oldOut)
                    System.setErr(oldErr)
                    root.removeHandler(capture)
                }
            val everything = (seen + capture.lines + out.toString()).joinToString("\n")
            assertFalse(SECRET_NSU in everything, "o NSU da pré-autorização apareceu")
        }
}
