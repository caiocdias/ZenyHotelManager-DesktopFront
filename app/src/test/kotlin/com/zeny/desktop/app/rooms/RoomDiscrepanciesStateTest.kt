package com.zeny.desktop.app.rooms

import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.sdk.model.RoomDiscrepancyResponse.FrontDeskOccupancy
import com.zeny.desktop.sdk.model.RoomDiscrepancyResponse.Kind
import com.zeny.desktop.sdk.model.RoomDiscrepancyResponse.ObservedOccupancy
import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RoomDiscrepanciesStateTest {
    private val me = SessionUser(userId(1), "Ana Souza")

    private fun TestScope.discrepancies(source: FakeRoomsSource) =
        RoomDiscrepanciesState(source, backgroundScope, AuthorNames(source, setOf("rooms.status.read"), me))
            .also { runCurrent() }

    @Test
    fun listsTheRoomsWithBothSidesAuthorAndHotelTime() =
        runTest {
            val source = FakeRoomsSource()
            source.discrepancyList +=
                listOf(
                    discrepancy(roomId(1), "101", observedBy = me.id, observedAt = "2026-11-12T13:30:00Z"),
                    discrepancy(
                        roomId(2),
                        "102",
                        Kind.VACANT_BUT_FOUND_OCCUPIED,
                        FrontDeskOccupancy.VACANT,
                        null,
                        ObservedOccupancy.OCCUPIED,
                        1,
                    ),
                    discrepancy(roomId(3), "103", Kind.GUEST_COUNT_MISMATCH, observed = ObservedOccupancy.OCCUPIED)
                        .copy(observedGuestCount = Option.Some(3)),
                )

            val state = discrepancies(source)

            assertEquals(1, source.discrepanciesCalls)
            val lines = state.lines
            assertEquals(listOf("101", "102", "103"), lines.map { it.number })
            assertEquals(
                listOf(
                    "Ocupada na recepção, vaga na governança",
                    "Vaga na recepção, ocupada na governança",
                    "Número de hóspedes diferente",
                ),
                lines.map { it.kind },
            )
            assertEquals(listOf("Ocupada, 2 hóspedes", "Vaga", "Ocupada, 2 hóspedes"), lines.map { it.frontDesk })
            assertEquals(listOf("Vaga", "Ocupada, 1 hóspede", "Ocupada, 3 hóspedes"), lines.map { it.observed })
            assertEquals(listOf("Ana Souza", "Outro usuário", "Outro usuário"), lines.map { it.author })
            assertEquals("12/11/2026 10:30", lines[0].at)
            assertEquals(roomId(2), lines[1].roomId)
            assertFalse(state.empty)
            assertNull(state.error)
            assertFalse("Ana" in state.toString())
        }

    @Test
    fun readsOnOpenAndOnRefresh() =
        runTest {
            val source = FakeRoomsSource()
            val state = discrepancies(source)
            assertEquals(1, source.discrepanciesCalls)
            assertTrue(state.empty)

            source.discrepancyList += discrepancy(roomId(1), "101")
            state.refresh()
            runCurrent()

            assertEquals(2, source.discrepanciesCalls)
            assertFalse(state.empty)
            assertEquals(listOf("101"), state.lines.map { it.number })
        }

    @Test
    fun failureShowsTheMessageAndRefreshRetries() =
        runTest {
            val source = FakeRoomsSource()
            source.discrepanciesError = incompatibleResponse()
            val state = discrepancies(source)

            assertEquals(VERSION_MESSAGE, state.error?.userMessage)
            assertFalse(state.empty, "o erro não é a lista vazia")

            source.discrepanciesError = null
            source.discrepancyList += discrepancy(roomId(1), "101")
            state.refresh()
            runCurrent()
            assertNull(state.error)
            assertEquals(1, state.lines.size)

            // Sem o fuso, a hora aparece como "—".
            source.zone = null
            assertEquals("—", discrepancies(source).lines.single().at)
        }
}
