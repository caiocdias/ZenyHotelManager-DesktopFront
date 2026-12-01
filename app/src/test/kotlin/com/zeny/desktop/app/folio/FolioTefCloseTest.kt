package com.zeny.desktop.app.folio

import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Fechar a conta (troca de conta, logout) cancela a venda TEF que ainda não chegou ao terminal. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class FolioTefCloseTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-close")
    private val lock = checkNotNull(TefInstanceLock.acquire(dir))

    @AfterTest
    fun cleanUp() {
        lock.close()
        base.removeNode()
        dir.deleteRecursively()
    }

    @Test
    fun closingTheFolioCancelsTheSaleStillWaitingForTheTerminal() =
        runTest {
            val journal = MemoryTefJournal()
            val simulator = TefSimulator(MemoryTefSimulatorStore())
            val station = TefStation(base.node("tef"), { "true" }, lock).also { it.terminalId = "CAIXA_01" }
            val desk = TefDesk(station, simulator, TefSaleFlow(simulator, journal, backgroundScope), backgroundScope)
            val source = FakeReceiptRequestSource()
            val gate = CompletableDeferred<String>()
            source.reportCardResult = { if (source.reportCalls.size == 1) gate.await() else "RECORDED" }
            val wiring =
                FolioWiring(
                    FakeFolioSource(),
                    setOf("billing.folios.read", "billing.payments.receive"),
                    { it.run(null) },
                    null,
                    null,
                    receipts = source,
                    tef = desk,
                )

            fun open() =
                FolioState(wiring, backgroundScope, FOLIO_ID.toString()).also {
                    it.start()
                    runCurrent()
                    it.startTef()
                    val form = assertNotNull(it.tef, "o diálogo TEF não abriu")
                    form.amount = "150,00"
                    form.confirm()
                    runCurrent()
                }

            val first = open()
            assertNotNull(first.tef?.prompt).also { first.tef?.approve() }
            runCurrent()
            val second = open()
            assertNull(second.tef?.prompt)

            second.close()
            gate.complete("RECORDED")
            runCurrent()

            assertNull(simulator.prompt, "a venda da conta fechada ficou à espera no simulador")
            assertTrue(journal.all().isEmpty())
            assertEquals(1, source.reportCalls.size)
            val third = open()
            assertNotNull(third.tef?.prompt, "a venda seguinte não chegou ao terminal")
        }
}
