package com.zeny.desktop.app.rooms

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.RoomStatusResponse.Occupancy
import kotlin.test.Test
import kotlin.test.assertEquals

private val AREA = setOf("rooms.status.read")

/** As abas da Governança: "Mapa" e "Divergências", com a linha da divergência abrindo a UH no mapa. */
@OptIn(ExperimentalTestApi::class)
class RoomDiscrepanciesScreenTest {
    private val a = roomId(1)
    private val b = roomId(2)

    private fun ComposeUiTest.area(source: FakeRoomsSource) {
        setContent {
            val scope = rememberCoroutineScope()
            val map = remember { RoomMapState(source, scope) }
            val authors = remember { AuthorNames(source, AREA, SessionUser(userId(1), "Ana Souza")) }
            ZenyTheme { HousekeepingTabs(map, source, "s-1", AREA, authors) }
        }
        waitForIdle()
        source.emit(RealtimeEvent.Ready)
        waitForIdle()
    }

    @Test
    fun tabsSwitchAndRowOpensTheRoomOnTheMap() =
        runComposeUiTest {
            val source = FakeRoomsSource()
            source.put(roomStatus(a, "101"), roomStatus(b, "102", occupancy = Occupancy.OCCUPIED))
            source.discrepancyList += discrepancy(b, "102", observedBy = userId(1))
            area(source)

            onNodeWithTag("housekeeping-tab-map").assert(hasText("Mapa")).assertIsSelected()
            onNodeWithTag("room-tile-$a").assertExists()
            assertEquals(0, source.discrepanciesCalls, "leu as divergências sem abrir a aba")

            onNodeWithTag("housekeeping-tab-discrepancies").assert(hasText("Divergências")).performClick()
            waitForIdle()

            assertEquals(1, source.discrepanciesCalls)
            onNodeWithTag("room-tile-$a").assertDoesNotExist()
            onNodeWithTag("discrepancy-row-0")
                .assert(hasText("UH 102"))
                .assert(hasText("Ocupada na recepção, vaga na governança"))
                .assert(hasText("Recepção: Ocupada, 2 hóspedes"))
                .assert(hasText("Governança: Vaga"))
                .assert(hasText("Ana Souza · 12/11/2026 07:00"))
                .performClick()
            waitForIdle()

            onNodeWithTag("housekeeping-tab-map").assertIsSelected()
            onNodeWithTag("room-detail").assertExists()
            onNodeWithText("UH 102").assertExists()

            // Voltar à aba relê.
            onNodeWithTag("housekeeping-tab-discrepancies").performClick()
            waitForIdle()
            assertEquals(2, source.discrepanciesCalls)
        }

    @Test
    fun emptyAndRefresh() =
        runComposeUiTest {
            val source = FakeRoomsSource()
            source.put(roomStatus(a, "101"))
            area(source)
            onNodeWithTag("housekeeping-tab-discrepancies").performClick()
            waitForIdle()

            onNodeWithTag("discrepancies-empty").assertExists()
            onNodeWithText("Nenhuma divergência entre a governança e a recepção.").assertExists()

            source.discrepancyList += discrepancy(a, "101")
            onNodeWithTag("discrepancies-refresh").assert(hasText("Atualizar")).performClick()
            waitForIdle()

            assertEquals(2, source.discrepanciesCalls)
            onNodeWithTag("discrepancies-empty").assertDoesNotExist()
            onNodeWithTag("discrepancy-row-0").assert(hasText("UH 101"))
        }

    @Test
    fun failureShowsRetry() =
        runComposeUiTest {
            val source = FakeRoomsSource()
            source.put(roomStatus(a, "101"))
            source.discrepanciesError = incompatibleResponse()
            area(source)
            onNodeWithTag("housekeeping-tab-discrepancies").performClick()
            waitForIdle()

            onNodeWithText(VERSION_MESSAGE).assertExists()
            source.discrepanciesError = null
            source.discrepancyList += discrepancy(a, "101")
            onNodeWithText("Tentar de novo").performClick()
            waitForIdle()

            onNodeWithTag("discrepancy-row-0").assert(hasText("UH 101"))
        }
}
