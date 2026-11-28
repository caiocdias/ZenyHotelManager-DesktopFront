package com.zeny.desktop.app.rooms

import com.zeny.desktop.core.realtime.RealtimeEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** O mapa não guarda cópia do cadastro: o que o servidor lista em `/rooms/status` é o que a tela mostra. */
@OptIn(ExperimentalCoroutinesApi::class)
class RoomMapOpeningTest {
    private fun TestScope.opened(source: FakeRoomsSource) =
        RoomMapState(source, backgroundScope).also {
            runCurrent()
            source.emit(RealtimeEvent.Ready)
            runCurrent()
        }

    private fun RoomMapState.numbers() = floors.flatMap { it.second }.map { it.number }

    @Test
    fun mapReReadsStatusesWhenOpened() =
        runTest {
            val source = FakeRoomsSource()
            source.put(roomStatus(roomId(1), "101"), roomStatus(roomId(2), "102"))
            val first = opened(source)
            assertEquals(listOf("101", "102"), first.numbers())
            first.close()

            // Entre uma abertura e outra, o cadastro criou a 103 e desativou a 102 (o servidor só lista as ativas).
            source.server.remove(roomId(2))
            source.put(roomStatus(roomId(3), "103"))
            val second = opened(source)

            assertEquals(2, source.statusesCalls, "cada abertura relê /rooms/status")
            assertEquals(listOf("101", "103"), second.numbers())
        }

    @Test
    fun mapReReadsStatusesOnAMessageThatIsNotARoomStatusChange() =
        runTest {
            val source = FakeRoomsSource()
            source.put(roomStatus(roomId(1), "101"), roomStatus(roomId(2), "102"))
            val map = opened(source)

            source.server.remove(roomId(2))
            source.put(roomStatus(roomId(3), "103"))
            source.message(roomId(3), 1, type = "rooms.something-new")
            runCurrent()

            assertEquals(2, source.statusesCalls)
            assertEquals(listOf("101", "103"), map.numbers())
        }
}
