package com.zeny.desktop.app.tef

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A configuração da estação: simulador só pela propriedade de JVM, terminal validado e a trava de instância. */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class TefStationTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val node = base.node("tef")
    private val dir: Path = Files.createTempDirectory("zeny-tef-lock")
    private val locks = mutableListOf<TefInstanceLock>()

    private fun lock(): TefInstanceLock = checkNotNull(TefInstanceLock.acquire(dir)).also { locks += it }

    private val simulatorOn: (String) -> String? = { if (it == "zeny.tef.simulator") "true" else null }

    @AfterTest
    fun cleanUp() {
        locks.forEach { it.close() }
        base.removeNode()
        dir.deleteRecursively()
    }

    @Test
    fun withoutThePropertyTheSimulatorIsOffEvenWithTerminalAndLock() {
        val station = TefStation(node, { null }, lock())
        station.terminalId = "CAIXA_01"

        assertFalse(station.simulatorEnabled)
        assertFalse(station.available)
    }

    @Test
    fun onlyTheJvmPropertyWithTrueTurnsTheSimulatorOn() {
        // A variável de ambiente nunca é lida: mesmo se alguém a repassar como propriedade, o nome não é o da trava.
        val envLike: (String) -> String? = { if (it == "ZENY_TEF_SIMULATOR") "1" else null }
        assertFalse(TefStation(node, envLike, lock()).simulatorEnabled)
        assertFalse(TefStation(node, { if (it == "zeny.tef.simulator") "1" else null }).simulatorEnabled)
        assertTrue(TefStation(node, simulatorOn).simulatorEnabled)
    }

    @Test
    fun theDefaultPropertySourceIgnoresTheEnvironmentVariable() {
        // O processo do teste não tem a propriedade; o padrão é System::getProperty, nunca System::getenv.
        assertNull(System.getProperty("zeny.tef.simulator"))
        assertFalse(TefStation(node).simulatorEnabled)
    }

    @Test
    fun availableNeedsSimulatorTerminalAndLock() {
        val withLock = TefStation(node, simulatorOn, lock())
        assertFalse(withLock.available)
        withLock.terminalId = "caixa_01"
        assertTrue(withLock.available)
        assertFalse(TefStation(node, simulatorOn, null).available)
    }

    @Test
    fun terminalIsStoredInUppercaseAndReadBack() {
        TefStation(node, simulatorOn).terminalId = "caixa_01"

        assertEquals("CAIXA_01", TefStation(node, simulatorOn).terminalId)
        assertEquals("CAIXA_01", node.get("terminalId", null))
    }

    @Test
    fun invalidTerminalsAreRefusedWithoutWriting() {
        val station = TefStation(node, simulatorOn)
        station.terminalId = "CAIXA_02"

        listOf("CAIXA 01", "", "A".repeat(33), "CAIXA.01", "CAIXA/01").forEach {
            assertFailsWith<IllegalArgumentException> { station.terminalId = it }
            assertEquals("CAIXA_02", TefStation(node, simulatorOn).terminalId)
        }
        station.terminalId = "A".repeat(32)
        assertEquals("A".repeat(32), station.terminalId)
    }

    @Test
    fun nullClearsTheTerminal() {
        val station = TefStation(node, simulatorOn, lock())
        station.terminalId = "CAIXA_01"
        station.terminalId = null

        assertNull(TefStation(node, simulatorOn).terminalId)
        assertFalse(station.available)
    }

    @Test
    fun aSecondLockOnTheSameDirectoryIsRefusedAndTheStationIsUnavailable() {
        val first = lock()
        val second = TefInstanceLock.acquire(dir)

        assertNull(second)
        val station = TefStation(node, simulatorOn, second)
        station.terminalId = "CAIXA_01"
        assertFalse(station.available)
        first.close()
        locks.remove(first)
        assertNotNull(TefInstanceLock.acquire(dir)).also { locks += it }
    }

    @Test
    fun theLockCreatesTheDirectory() {
        val nested = dir.resolve("nao-existe/.zeny-desktop")
        val lock = assertNotNull(TefInstanceLock.acquire(nested)).also { locks += it }

        assertTrue(Files.exists(nested.resolve("tef.lock")))
        lock.close()
    }
}
