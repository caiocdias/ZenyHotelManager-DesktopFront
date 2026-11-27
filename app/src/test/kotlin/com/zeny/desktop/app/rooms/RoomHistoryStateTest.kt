package com.zeny.desktop.app.rooms

import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.RoomStatusChangeResponse.Field
import com.zeny.desktop.sdk.model.RoomStatusChangeResponse.Source
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val DESK = setOf("rooms.status.read")

@OptIn(ExperimentalCoroutinesApi::class)
class RoomHistoryStateTest {
    private val a = roomId(1)
    private val me = SessionUser(userId(1), "Ana Souza")

    private fun TestScope.history(
        source: FakeRoomsSource,
        id: String = a,
    ) = RoomHistoryState(source, backgroundScope, id, AuthorNames(source, DESK, me)).also { runCurrent() }

    private fun FakeRoomsSource.withRoom(version: Long = 1) = apply { put(roomStatus(a, "101", version = version)) }

    @Test
    fun opensWithTheFirstPageInPortuguese() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            source.history[a] =
                listOf(
                    statusChange(1, Field.HOUSEKEEPING_STATUS, "CLEAN", "DIRTY", source = Source.TASK),
                    statusChange(2, Field.OCCUPANCY, "VACANT", "OCCUPIED", userId(2), Source.CHECK_IN),
                    statusChange(3, Field.SERVICE_FLAG, "NONE", "DO_NOT_DISTURB", source = Source.CHECK_OUT),
                    statusChange(4, Field.INSPECTION_PENDING, "false", "true", source = Source.END_OF_DAY),
                    statusChange(5, Field.GUEST_COUNT, null, "3"),
                )

            val state = history(source)

            assertEquals(listOf<Pair<String, String?>>(a to null), source.historyCalls)
            val lines = state.lines
            assertEquals(
                listOf(
                    "Situação da governança" to "Limpa → Suja",
                    "Ocupação" to "Vaga → Ocupada",
                    "Sinalização" to "Nenhuma → Não perturbe",
                    "Inspeção pendente" to "Não → Sim",
                    "Número de hóspedes" to "— → 3",
                ),
                lines.map { it.field to it.change },
            )
            assertEquals(
                listOf("Tarefa", "Check-in", "Check-out", "Fechamento do dia", "Manual"),
                lines.map { it.origin },
            )
            assertEquals(listOf("Sistema", "Outro usuário"), lines.take(2).map { it.author })
            assertEquals("12/11/2026 07:00", lines[0].at)
            assertFalse(state.hasMore)
            assertNull(state.error)
        }

    @Test
    fun historyPagesAndToleratesUnknownValues() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            source.historyPageSize = 2
            source.history[a] =
                listOf(
                    statusChange(1, Field.HOUSEKEEPING_STATUS, null, "BROKEN"),
                    statusChange(2, Field.GUEST_COUNT, "três", null),
                    statusChange(3, Field.INSPECTION_PENDING, "talvez", "false"),
                )
            val state = history(source)
            assertEquals(listOf("— → Outro (BROKEN)", "Outro (três) → —"), state.lines.map { it.change })
            assertTrue(state.hasMore)

            state.more()
            runCurrent()

            assertEquals(listOf<Pair<String, String?>>(a to null, a to "2"), source.historyCalls)
            assertEquals(
                listOf("— → Outro (BROKEN)", "Outro (três) → —", "Outro (talvez) → Não"),
                state.lines.map { it.change },
            )
            assertEquals(state.lines.map { it.id }.distinct(), state.lines.map { it.id }, "linha repetida")
            assertFalse(state.hasMore)

            // Sem página seguinte, "Carregar mais" não vai à rede.
            state.more()
            runCurrent()
            assertEquals(2, source.historyCalls.size)
        }

    @Test
    fun historyRefreshesWhenTheRoomChanges() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            source.history[a] = listOf(statusChange(1))
            val state = history(source)
            state.onStatus(roomStatus(a, "101", version = 1))
            runCurrent()
            assertEquals(1, source.historyCalls.size, "a mesma versão releu o histórico")

            // Duas versões novas com as leituras presas: a mais velha responde por último e é descartada.
            source.holdHistory = true
            source.history[a] = listOf(statusChange(2), statusChange(1))
            state.onStatus(roomStatus(a, "101", version = 2))
            runCurrent()
            source.history[a] = listOf(statusChange(3), statusChange(2), statusChange(1))
            state.onStatus(roomStatus(a, "101", version = 3))
            runCurrent()
            assertEquals(3, source.historyCalls.size)
            assertEquals(listOf<Pair<String, String?>>(a to null, a to null, a to null), source.historyCalls)

            source.heldHistory[1].complete(Unit)
            runCurrent()
            source.heldHistory[0].complete(Unit)
            runCurrent()

            assertEquals(3, state.lines.size, "a resposta da leitura mais velha substituiu a nova")

            // Versão mais velha que a conhecida (o tempo real fora de ordem) não relê.
            state.onStatus(roomStatus(a, "101", version = 2))
            runCurrent()
            assertEquals(3, source.historyCalls.size)
        }

    @Test
    fun historyFailureShowsRetry() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            source.history[a] = listOf(statusChange(1), statusChange(2), statusChange(3))
            source.historyError = incompatibleResponse()
            val state = history(source)

            assertEquals(VERSION_MESSAGE, state.error)
            assertEquals(emptyList(), state.lines)
            assertFalse(state.hasMore)

            source.historyError = null
            state.retry()
            runCurrent()
            assertNull(state.error)
            assertEquals(3, state.lines.size)

            // A página seguinte falha: as linhas lidas ficam, e "Tentar de novo" pede a mesma página.
            source.historyPageSize = 2
            state.onStatus(roomStatus(a, "101", version = 2))
            state.onStatus(roomStatus(a, "101", version = 3))
            runCurrent()
            assertEquals(2, state.lines.size)
            source.historyError = ApiError.Network(RuntimeException("sem rede"))
            state.more()
            runCurrent()
            assertEquals(2, state.lines.size)
            assertEquals("Não foi possível falar com o servidor. Confira o endereço e a rede.", state.error)
            source.historyError = null
            state.retry()
            runCurrent()
            assertEquals(a to "2", source.historyCalls.last())
            assertEquals(3, state.lines.size)
            assertNull(state.error)
        }

    @Test
    fun ownChangeShowsTheUserNameAndHotelTime() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            source.history[a] = listOf(statusChange(1, changedBy = me.id, changedAt = "2026-11-12T13:30:00Z"))
            val line = history(source).lines.single()
            assertEquals("Ana Souza", line.author)
            assertEquals("Manual", line.origin)
            assertEquals("12/11/2026 10:30", line.at, "a hora no fuso do hotel, não no da JVM")

            val noZone = FakeRoomsSource().withRoom().apply { zone = null }
            noZone.history[a] = source.history.getValue(a)
            assertEquals("—", history(noZone).lines.single().at)

            val failingZone = FakeRoomsSource().withRoom().apply { businessDayError = RuntimeException("sem rede") }
            failingZone.history[a] = source.history.getValue(a)
            val state = history(failingZone)
            assertEquals("—", state.lines.single().at)
            assertNull(state.error, "a falha do fuso derrubou o histórico")
            assertFalse("Ana" in state.toString())
        }
}
