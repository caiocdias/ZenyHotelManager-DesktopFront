package com.zeny.desktop.app.rooms

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.RoomStatusResponse.Occupancy
import kotlin.test.Test
import kotlin.test.assertEquals

private val AREA = setOf("rooms.status.read")

/** Ataque do testador à aba Divergências: a linha clicada abre a UH dela, não a primeira nem a de outro índice. */
@OptIn(ExperimentalTestApi::class)
class RoomDiscrepanciesScreenAtaqueTest {
    private val a = roomId(1)
    private val b = roomId(2)
    private val c = roomId(3)

    @Test
    fun clickedRowOpensItsOwnRoomOnTheMap() =
        runComposeUiTest {
            val source = FakeRoomsSource()
            source.put(
                roomStatus(a, "101", occupancy = Occupancy.OCCUPIED),
                roomStatus(b, "102", occupancy = Occupancy.OCCUPIED),
                roomStatus(c, "103", occupancy = Occupancy.OCCUPIED),
            )
            source.discrepancyList += listOf(discrepancy(a, "101"), discrepancy(b, "102"), discrepancy(c, "103"))
            setContent {
                val scope = rememberCoroutineScope()
                val map = remember { RoomMapState(source, scope) }
                val authors = remember { AuthorNames(source, AREA, SessionUser(userId(1), "Ana Souza")) }
                ZenyTheme { HousekeepingTabs(map, source, "s-1", AREA, authors) }
            }
            waitForIdle()
            source.emit(RealtimeEvent.Ready)
            waitForIdle()

            onNodeWithTag("housekeeping-tab-discrepancies").performClick()
            waitForIdle()
            onNodeWithTag("discrepancy-row-1").performClick()
            waitForIdle()

            onNodeWithTag("housekeeping-tab-map").assertIsSelected()
            val inPanel = hasAnyAncestor(hasTestTag("room-detail"))
            onNode(hasText("UH 102") and inPanel).assertExists()
            onNode(hasText("UH 101") and inPanel).assertDoesNotExist()
            onNode(hasText("UH 103") and inPanel).assertDoesNotExist()
            val expected = listOf<Pair<String, String?>>(b to null)
            assertEquals(expected, source.historyCalls, "o histórico lido não é da UH 102")

            // De volta à aba, a última linha abre a última UH.
            onNodeWithTag("housekeeping-tab-discrepancies").performClick()
            waitForIdle()
            onNodeWithTag("discrepancy-row-2").performClick()
            waitForIdle()
            onNode(hasText("UH 103") and inPanel).assertExists()
            onNode(hasText("UH 102") and inPanel).assertDoesNotExist()
            assertEquals(c to null, source.historyCalls.last())
        }
}
