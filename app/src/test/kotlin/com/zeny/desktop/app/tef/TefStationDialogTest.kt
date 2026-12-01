package com.zeny.desktop.app.tef

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.nio.file.Files
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** "Terminal TEF desta estação": só existe com o simulador ligado; salvar guarda em maiúsculas e remover limpa. */
@OptIn(ExperimentalTestApi::class, ExperimentalPathApi::class)
class TefStationDialogTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-station-dialog")
    private val scope = CoroutineScope(SupervisorJob())

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        base.removeNode()
        dir.deleteRecursively()
    }

    private fun desk(simulator: Boolean): TefDesk {
        val device = TefSimulator(MemoryTefSimulatorStore())
        val station = TefStation(base.node("tef"), { if (simulator) "true" else null })
        return TefDesk(station, device, TefSaleFlow(device, MemoryTefJournal(), scope), scope)
    }

    @Test
    fun theMenuButtonOnlyExistsWithTheSimulatorOn() {
        runComposeUiTest {
            setContent { CompositionLocalProvider(LocalTefDesk provides desk(false)) { TefStationMenu() } }
            onNodeWithTag("tef-station-open").assertDoesNotExist()
        }
        runComposeUiTest {
            setContent { CompositionLocalProvider(LocalTefDesk provides null) { TefStationMenu() } }
            onNodeWithTag("tef-station-open").assertDoesNotExist()
        }
    }

    @Test
    fun saveStoresTheTerminalInUppercaseAndRemoveClearsIt() =
        runComposeUiTest {
            val desk = desk(true)
            setContent { CompositionLocalProvider(LocalTefDesk provides desk) { TefStationMenu() } }
            onNodeWithTag("tef-station-open").performClick()
            onNodeWithTag("tef-station-input").performTextInput("caixa_01")
            onNodeWithTag("tef-station-save").performClick()
            waitForIdle()
            assertEquals("CAIXA_01", desk.station.terminalId)

            onNodeWithTag("tef-station-remove").performClick()
            waitForIdle()
            assertNull(desk.station.terminalId)
        }

    @Test
    fun anInvalidTerminalIsRefusedWithATextAndNothingIsStored() =
        runComposeUiTest {
            val desk = desk(true)
            setContent { CompositionLocalProvider(LocalTefDesk provides desk) { TefStationMenu() } }
            onNodeWithTag("tef-station-open").performClick()
            onNodeWithTag("tef-station-input").performTextInput("com espaço")
            onNodeWithTag("tef-station-save").performClick()
            waitForIdle()

            onNodeWithTag("tef-station-error").assertExists()
            assertNull(desk.station.terminalId)
        }
}
