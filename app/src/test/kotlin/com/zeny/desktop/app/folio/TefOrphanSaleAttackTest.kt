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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ataque do testador: fechar o diálogo enquanto a venda espera a vez no terminal (outra venda ainda reporta) não pode
 * deixar uma venda órfã à espera de "Aprovar" num simulador que nenhuma tela mostra, segurando o terminal.
 */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class TefOrphanSaleAttackTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-orphan")
    private val lock = checkNotNull(TefInstanceLock.acquire(dir))

    @AfterTest
    fun cleanUp() {
        lock.close()
        base.removeNode()
        dir.deleteRecursively()
    }

    @Test
    fun closingTheDialogWhileItsSaleWaitsForTheTerminalLeavesNoOrphanSale() =
        runTest {
            val journal = MemoryTefJournal()
            val simulator = TefSimulator(MemoryTefSimulatorStore())
            val station = TefStation(base.node("tef"), { "true" }, lock).also { it.terminalId = "CAIXA_01" }
            val desk = TefDesk(station, simulator, TefSaleFlow(simulator, journal, backgroundScope), backgroundScope)
            val source = FakeReceiptRequestSource()
            val gate = CompletableDeferred<String>()
            var calls = 0
            source.reportCardResult = { if (++calls == 1) gate.await() else "RECORDED" }

            fun dialog() =
                TefRequestState(source, backgroundScope, FOLIO_ID.toString(), desk, null, {}, {}).also {
                    it.amount = "150,00"
                    it.confirm()
                    runCurrent()
                }

            val first = dialog()
            first.approve()
            runCurrent()
            first.close()
            val second = dialog()
            assertNull(second.prompt)
            second.close()
            gate.complete("RECORDED")
            runCurrent()

            assertNull(simulator.prompt, "a venda do diálogo fechado ficou à espera da escolha no simulador")
            val third = dialog()
            assertNotNull(third.prompt, "a venda seguinte nunca chega ao terminal: o flow ficou preso")
            assertTrue(source.reportCalls.size == 1)
        }
}
