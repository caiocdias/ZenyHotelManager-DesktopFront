package com.zeny.desktop.app.rooms

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.FoundOccupancy
import com.zeny.desktop.core.facade.HousekeepingTransition.MARK_CLEAN
import com.zeny.desktop.core.facade.HousekeepingTransition.MARK_DIRTY
import com.zeny.desktop.core.facade.HousekeepingTransition.MARK_INSPECTED
import com.zeny.desktop.core.facade.HousekeepingTransition.REJECT_INSPECTION
import com.zeny.desktop.core.facade.RoomServiceFlag
import com.zeny.desktop.sdk.model.RoomStatusResponse.HousekeepingStatus
import com.zeny.desktop.sdk.model.RoomStatusResponse.Occupancy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "rooms.status.read"
private const val MANAGE = "rooms.status.manage"
private const val OBSERVE = "rooms.status.observe"
private const val FLAG = "rooms.status.flag"
private const val STALE = "A UH foi alterada por outra pessoa. A situação foi recarregada; confira e tente de novo."
private const val UNCONFIRMED = "Não foi possível confirmar a alteração."
private const val BAD_COUNT = "Informe um número de 1 a 40."

@OptIn(ExperimentalCoroutinesApi::class)
class RoomActionsStateTest {
    private val a = roomId(1)
    private val b = roomId(2)
    private val governess = setOf(READ, MANAGE, OBSERVE, FLAG)

    private fun problem(
        status: Int,
        code: String,
        errors: List<FieldError> = emptyList(),
    ) = ApiError.Problem(status, code, null, errors)

    /** O estado lido: a leitura com `ETag` da criação já voltou. */
    private fun TestScope.actions(
        source: FakeRoomsSource,
        permissions: Set<String> = governess,
        id: String = a,
    ) = RoomActionsState(source, backgroundScope, id, permissions).also { runCurrent() }

    private fun FakeRoomsSource.withRoom(
        housekeeping: HousekeepingStatus = HousekeepingStatus.CLEAN,
        pending: Boolean = false,
        occupancy: Occupancy = Occupancy.VACANT,
        version: Long = 1,
    ) = apply {
        put(roomStatus(a, "101", housekeeping = housekeeping, occupancy = occupancy, version = version))
        server[a] = server.getValue(a).copy(inspectionPending = pending)
    }

    /** Solta a leitura com `ETag` presa da UH [id]. */
    private fun FakeRoomsSource.releaseRead(id: String) =
        heldStatusVersion.first { it.first == id }.second.complete(Unit)

    @Test
    fun offeredTransitionsFollowTheCurrentStatus() =
        runTest {
            val cases =
                listOf(
                    Triple(HousekeepingStatus.DIRTY, false, listOf(MARK_CLEAN)),
                    Triple(HousekeepingStatus.CLEAN, false, listOf(MARK_INSPECTED, MARK_DIRTY)),
                    Triple(HousekeepingStatus.CLEAN, true, listOf(MARK_INSPECTED, REJECT_INSPECTION, MARK_DIRTY)),
                    Triple(HousekeepingStatus.INSPECTED, false, listOf(MARK_DIRTY)),
                )
            for ((housekeeping, pending, expected) in cases) {
                val state = actions(FakeRoomsSource().withRoom(housekeeping, pending))
                assertEquals(expected, state.transitions, "$housekeeping, pendente=$pending")
            }

            val source = FakeRoomsSource().withRoom(HousekeepingStatus.DIRTY)
            val state = actions(source)
            state.requiresInspection = true
            state.change(MARK_CLEAN)
            runCurrent()
            assertEquals(HousekeepingCall(etagOf(roomStatus(a, "101")), MARK_CLEAN, true), source.housekeepingCalls[0])
            assertEquals(listOf(MARK_INSPECTED, REJECT_INSPECTION, MARK_DIRTY), state.transitions)
            assertFalse(state.requiresInspection, "a opção ficou marcada para a próxima limpeza")

            // Corrida: outra pessoa mudou a situação e o servidor recusa a transição.
            source.writeError = problem(422, "HOUSEKEEPING_TRANSITION_NOT_ALLOWED")
            state.change(MARK_INSPECTED)
            runCurrent()
            assertEquals("Esta mudança de situação da governança não é permitida.", state.message)
            assertTrue(state.enabled)
        }

    @Test
    fun actionsFollowThePermissions() =
        runTest {
            val readOnly = FakeRoomsSource().withRoom(occupancy = Occupancy.OCCUPIED)
            val viewer = actions(readOnly, setOf(READ))
            assertEquals(emptyList(), viewer.transitions)
            assertFalse(viewer.canObserve)
            assertEquals(emptyList(), viewer.flags)
            assertEquals(emptyList(), readOnly.statusVersionCalls, "leu o ETag sem nenhuma ação a oferecer")

            val manager = actions(FakeRoomsSource().withRoom(occupancy = Occupancy.OCCUPIED), setOf(READ, MANAGE))
            assertEquals(listOf(MARK_INSPECTED, MARK_DIRTY), manager.transitions)
            assertFalse(manager.canObserve)
            assertEquals(emptyList(), manager.flags)

            val observer = actions(FakeRoomsSource().withRoom(), setOf(READ, OBSERVE))
            assertTrue(observer.canObserve)
            assertEquals(emptyList(), observer.transitions)

            // A Recepcionista do modelo: só as ações de sinalização.
            val desk = actions(FakeRoomsSource().withRoom(occupancy = Occupancy.OCCUPIED), setOf(READ, FLAG))
            assertEquals(emptyList(), desk.transitions)
            assertFalse(desk.canObserve)
            assertEquals(RoomServiceFlag.entries, desk.flags)
        }

    @Test
    fun readOnlyPanelNeverReadsTheEtag() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            val viewer = actions(source, setOf(READ))
            viewer.onStatus(source.server.getValue(a))
            viewer.onStatus(source.server.getValue(a).copy(version = 2))
            runCurrent()

            assertEquals(emptyList(), source.statusVersionCalls)
            assertNull(viewer.message)
            assertFalse(viewer.retryOffered)
            assertEquals(2L, viewer.status?.version, "o painel deixou de acompanhar o mapa")
        }

    @Test
    fun failedReadOffersRetry() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            val incompatible = ApiError.IncompatibleResponse(IllegalStateException("enum novo"))
            source.statusVersionError = incompatible
            val state = actions(source)

            assertEquals(incompatible.userMessage, state.message)
            assertTrue(state.retryOffered)
            assertFalse(state.enabled)

            source.statusVersionError = null
            source.holdStatusVersion = true
            state.retry()
            runCurrent()
            assertFalse(state.retryOffered, "o botão ficou à vista com a leitura em voo")
            assertNull(state.message)
            state.retry()
            runCurrent()
            assertEquals(2, source.statusVersionCalls.size, "duas leituras ao mesmo tempo")

            source.releaseRead(a)
            runCurrent()
            assertTrue(state.enabled)
            assertFalse(state.retryOffered)
            state.retry()
            runCurrent()
            assertEquals(2, source.statusVersionCalls.size, "releu com a versão guardada em dia")
        }

    @Test
    fun forbiddenIsShownAndKeepsThePanel() =
        runTest {
            val source = FakeRoomsSource().withRoom(occupancy = Occupancy.OCCUPIED)
            val desk = actions(source, setOf(READ, FLAG))
            val forbidden = problem(403, "PERMISSION_DENIED")
            source.writeError = forbidden

            // A ação forçada, fora do que a tela oferece: quem decide é o servidor.
            desk.change(MARK_DIRTY)
            runCurrent()

            assertEquals(1, source.housekeepingCalls.size)
            assertEquals(forbidden.userMessage, desk.message)
            assertNotNull(desk.status)
            assertEquals(1L, desk.version?.status?.version)
            assertTrue(desk.enabled)
        }

    @Test
    fun transitionUsesTheLatestEtag() =
        runTest {
            val source = FakeRoomsSource().withRoom(occupancy = Occupancy.OCCUPIED, version = 3)
            val state = actions(source)
            assertEquals(listOf(a), source.statusVersionCalls)
            assertEquals("\"room-3\"", state.version?.etag)

            state.change(MARK_DIRTY)
            runCurrent()
            assertEquals("\"room-3\"", source.housekeepingCalls[0].etag)
            assertEquals(4L, state.version?.status?.version)
            assertEquals(HousekeepingStatus.DIRTY, state.status?.housekeepingStatus)

            state.change(MARK_CLEAN)
            runCurrent()
            assertEquals("\"room-4\"", source.housekeepingCalls[1].etag)

            // A resposta da sinalização também passa a ser a versão guardada.
            state.setFlag(RoomServiceFlag.DO_NOT_DISTURB)
            runCurrent()
            assertEquals(6L, state.version?.status?.version)
            state.change(MARK_INSPECTED)
            runCurrent()
            assertEquals("\"room-6\"", source.housekeepingCalls[2].etag)
            assertEquals(listOf(a), source.statusVersionCalls, "releu sem precisar")
        }

    @Test
    fun actionAfterRealtimeChangeUsesTheFreshEtag() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            val state = actions(source)
            state.onStatus(source.server.getValue(a))
            runCurrent()
            assertEquals(1, source.statusVersionCalls.size, "a versão igual à guardada não relê")

            // O tempo real trouxe a v2, feita por outra sessão.
            val fresh = source.server.getValue(a).copy(housekeepingStatus = HousekeepingStatus.DIRTY, version = 2)
            source.put(fresh)
            source.holdStatusVersion = true
            state.onStatus(fresh)
            runCurrent()
            assertEquals(2, source.statusVersionCalls.size)
            assertFalse(state.enabled, "a ação ficou habilitada com o ETag velho")
            assertEquals(listOf(MARK_CLEAN), state.transitions, "o painel não mostra a versão do mapa")
            state.change(MARK_CLEAN)
            runCurrent()
            assertEquals(emptyList(), source.housekeepingCalls)

            source.releaseRead(a)
            runCurrent()
            assertTrue(state.enabled)
            state.change(MARK_CLEAN)
            runCurrent()
            assertEquals("\"room-2\"", source.housekeepingCalls.single().etag)

            // Uma versão do mapa mais velha que a guardada (a própria escrita chegou antes do SSE) não relê.
            state.onStatus(fresh)
            runCurrent()
            assertEquals(2, source.statusVersionCalls.size)
            assertEquals(3L, state.status?.version)
        }

    @Test
    fun rereadStopsAfterOneExtraReadWhenTheServerLags() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            val state = actions(source)
            assertEquals(1, source.statusVersionCalls.size)

            // O servidor devolve a v1 para sempre, e o mapa mostra a v3: o cliente não relê sem parar.
            state.onStatus(source.server.getValue(a).copy(version = 3))
            runCurrent()

            assertEquals(3, source.statusVersionCalls.size, "a leitura do onStatus e uma releitura, nada mais")
            assertEquals(1L, state.version?.status?.version)
            assertFalse(state.enabled, "habilitou com o ETag atrás do mapa")

            // Uma versão nova do mapa dá direito a outra leitura e outra releitura.
            state.onStatus(source.server.getValue(a).copy(version = 4))
            runCurrent()
            assertEquals(5, source.statusVersionCalls.size)
        }

    @Test
    fun closeCancelsTheReadOfThePreviousRoom() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            source.put(roomStatus(b, "102", housekeeping = HousekeepingStatus.DIRTY))
            source.holdStatusVersion = true
            val previous = actions(source, id = a)
            previous.close()
            val next = actions(source, id = b)

            source.releaseRead(a)
            runCurrent()
            assertNull(previous.version, "a leitura cancelada chegou ao estado fechado")
            assertNull(next.version)

            source.releaseRead(b)
            runCurrent()
            assertEquals(b, next.status?.roomId?.toString())
            assertEquals(listOf(MARK_CLEAN), next.transitions)

            previous.change(MARK_DIRTY)
            previous.onStatus(source.server.getValue(a).copy(version = 9))
            runCurrent()
            assertEquals(emptyList(), source.housekeepingCalls)
            assertEquals(2, source.statusVersionCalls.size)
        }

    @Test
    fun preconditionFailedRereadsAndKeepsThePanel() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            val state = actions(source)
            source.put(source.server.getValue(a).copy(housekeepingStatus = HousekeepingStatus.INSPECTED, version = 2))
            source.writeError = ApiError.PreconditionFailed(null)

            state.change(MARK_DIRTY)
            runCurrent()

            assertEquals(STALE, state.message)
            assertEquals(1, source.housekeepingCalls.size, "repetiu sozinho")
            assertEquals(2, source.statusVersionCalls.size)
            assertEquals(2L, state.version?.status?.version)
            assertEquals(listOf(MARK_DIRTY), state.transitions)
            assertTrue(state.enabled)

            // O `428` (sem `If-Match`) segue o mesmo caminho.
            source.writeError = problem(428, "PRECONDITION_REQUIRED")
            state.change(MARK_DIRTY)
            runCurrent()
            assertEquals(STALE, state.message)
            assertEquals(2, source.housekeepingCalls.size)
            assertEquals(3, source.statusVersionCalls.size)

            // O `428` sem corpo (`Unexpected`) também.
            source.writeError = ApiError.Unexpected(428)
            state.change(MARK_DIRTY)
            runCurrent()
            assertEquals(STALE, state.message)
            assertEquals(3, source.housekeepingCalls.size)
            assertEquals(4, source.statusVersionCalls.size)
        }

    @Test
    fun unknownResultWarnsAndRereads() =
        runTest {
            val source = FakeRoomsSource().withRoom(occupancy = Occupancy.OCCUPIED)
            val state = actions(source)
            source.writeError = ApiError.Network(RuntimeException("tempo esgotado"))

            state.change(MARK_DIRTY)
            runCurrent()
            assertEquals(UNCONFIRMED, state.message)
            assertEquals(1, source.housekeepingCalls.size)
            assertEquals(2, source.statusVersionCalls.size)

            state.setFlag(RoomServiceFlag.MAKE_UP_ROOM)
            runCurrent()
            assertEquals(UNCONFIRMED, state.message)
            assertEquals(1, source.flagCalls.size)
            assertEquals(3, source.statusVersionCalls.size)

            // A observação não é idempotente: nunca vai de novo sozinha.
            state.occupancy = FoundOccupancy.OCCUPIED
            state.guestCount = "2"
            state.record()
            runCurrent()
            assertEquals(UNCONFIRMED, state.message)
            assertEquals(1, source.observationCalls.size)
            assertEquals(4, source.statusVersionCalls.size)
            assertTrue(state.enabled)
        }

    /**
     * Escrita com o [failure] → releitura com erro → nova escrita com o mesmo [failure] → releitura que dá certo: o
     * aviso da segunda escrita fica, mesmo a leitura anterior tendo falhado.
     */
    private fun TestScope.writeWarningSurvivesTheRereadAfterAFailedRead(
        failure: ApiError,
        expected: String,
    ) {
        val source = FakeRoomsSource().withRoom()
        val state = actions(source)
        val offline = ApiError.Network(RuntimeException("sem rede"))
        source.writeError = failure
        source.statusVersionError = offline

        state.change(MARK_DIRTY)
        runCurrent()
        assertEquals(offline.userMessage, state.message, "a releitura falha não apareceu")
        assertTrue(state.enabled)

        source.statusVersionError = null
        state.change(MARK_DIRTY)
        runCurrent()

        assertEquals(2, source.housekeepingCalls.size)
        assertEquals(3, source.statusVersionCalls.size)
        assertEquals(expected, state.message, "a releitura apagou o aviso da escrita")
        assertFalse(state.retryOffered)
    }

    @Test
    fun unconfirmedWarningSurvivesAFailedReadBefore() =
        runTest { writeWarningSurvivesTheRereadAfterAFailedRead(ApiError.Network(RuntimeException("x")), UNCONFIRMED) }

    @Test
    fun staleWarningSurvivesAFailedReadBefore() =
        runTest { writeWarningSurvivesTheRereadAfterAFailedRead(ApiError.PreconditionFailed(null), STALE) }

    @Test
    fun writeWarningSurvivesAConcurrentReadStartedAfterAFailedRead() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            val state = actions(source)
            val offline = ApiError.Network(RuntimeException("sem rede"))
            source.writeError = offline
            source.statusVersionError = offline
            state.change(MARK_DIRTY)
            runCurrent()
            assertEquals(offline.userMessage, state.message)

            // A escrita voa; o tempo real traz a v2 e a leitura dele começa depois da leitura falha.
            source.statusVersionError = null
            source.holdWrites = true
            source.holdStatusVersion = true
            state.change(MARK_DIRTY)
            runCurrent()
            val fresh = source.server.getValue(a).copy(version = 2)
            source.put(fresh)
            state.onStatus(fresh)
            runCurrent()

            // A escrita falha antes de a leitura do tempo real voltar.
            source.heldWrites.single().complete(Unit)
            runCurrent()
            assertEquals(UNCONFIRMED, state.message)
            source.heldStatusVersion.toList().forEach { it.second.complete(Unit) }
            runCurrent()

            assertEquals(UNCONFIRMED, state.message, "a leitura do tempo real apagou o aviso da escrita")
            assertEquals(2L, state.version?.status?.version)
            assertTrue(state.enabled)
        }

    @Test
    fun guestCountIsParsedOrRefusedLocally() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            val state = actions(source)

            state.record()
            runCurrent()
            assertEquals(emptyList(), source.observationCalls, "registrou sem escolher a ocupação")

            val accepted = listOf("" to null, "   " to null, "3" to 3, " 12 " to 12, "1" to 1, "40" to 40)
            for ((typed, expected) in accepted) {
                state.occupancy = FoundOccupancy.OCCUPIED
                state.guestCount = typed
                state.record()
                runCurrent()
                assertNull(state.guestCountError, "recusou '$typed'")
                assertEquals(Triple(a, FoundOccupancy.OCCUPIED, expected), source.observationCalls.last())
                assertEquals("Ocupação registrada.", state.message)
                assertNull(state.occupancy, "o formulário não voltou ao vazio")
                assertEquals("", state.guestCount)
            }

            val sent = source.observationCalls.size
            for (typed in listOf("0", "41", "abc", "3,5", "3 4", "-1", "+3", "99999999999")) {
                state.occupancy = FoundOccupancy.OCCUPIED
                state.guestCount = typed
                state.record()
                runCurrent()
                assertEquals(BAD_COUNT, state.guestCountError, "aceitou '$typed'")
                assertEquals(sent, source.observationCalls.size, "'$typed' foi à rede")
            }

            // Com "Vaga", o número some: vai nulo, qualquer que seja o texto.
            state.occupancy = FoundOccupancy.VACANT
            assertNull(state.guestCountError)
            state.record()
            runCurrent()
            assertEquals(Triple(a, FoundOccupancy.VACANT, null), source.observationCalls.last())

            // O `errors[]` do `400` vai ao campo "Pessoas".
            source.writeError =
                problem(400, "GUEST_COUNT_INVALID", listOf(FieldError("guestCount", "OUT_OF_RANGE", "Fora do limite.")))
            state.occupancy = FoundOccupancy.OCCUPIED
            state.guestCount = "5"
            state.record()
            runCurrent()
            assertEquals("Fora do limite.", state.guestCountError)
            assertEquals(FoundOccupancy.OCCUPIED, state.occupancy, "o formulário recusado se perdeu")
            assertEquals("5", state.guestCount)
        }

    @Test
    fun serviceFlagIsOfferedOnlyWhenOccupied() =
        runTest {
            val source = FakeRoomsSource().withRoom(occupancy = Occupancy.OCCUPIED)
            val state = actions(source)
            assertEquals(RoomServiceFlag.entries, state.flags)

            // A UH ficou vaga depois de o painel abrir: o mapa mostra, e a sinalização some na hora.
            val vacant = source.server.getValue(a).copy(occupancy = Occupancy.VACANT, version = 2)
            source.put(vacant)
            state.onStatus(vacant)
            assertEquals(emptyList(), state.flags)
            runCurrent()
            assertEquals(emptyList(), state.flags)

            source.writeError = problem(422, "ROOM_NOT_OCCUPIED")
            state.setFlag(RoomServiceFlag.DO_NOT_DISTURB)
            runCurrent()
            assertEquals("A UH não está ocupada.", state.message)
        }

    @Test
    fun noDoubleSubmitWhileWriting() =
        runTest {
            val source = FakeRoomsSource().withRoom(occupancy = Occupancy.OCCUPIED)
            val state = actions(source)
            source.holdWrites = true

            state.change(MARK_DIRTY)
            runCurrent()
            assertFalse(state.enabled)
            state.change(MARK_DIRTY)
            state.setFlag(RoomServiceFlag.NONE)
            state.occupancy = FoundOccupancy.VACANT
            state.record()
            runCurrent()
            assertEquals(1, source.housekeepingCalls.size)
            assertEquals(emptyList(), source.flagCalls)
            assertEquals(emptyList(), source.observationCalls)

            source.heldWrites.single().complete(Unit)
            runCurrent()
            assertTrue(state.enabled)
        }

    @Test
    fun toStringHasNoData() =
        runTest {
            val source = FakeRoomsSource().withRoom(occupancy = Occupancy.OCCUPIED)
            val state = actions(source)
            state.occupancy = FoundOccupancy.OCCUPIED
            state.guestCount = "37"
            val text = state.toString()
            assertFalse(text.contains("101"), text)
            assertFalse(text.contains("37"), text)
            assertFalse(text.contains("room-1"), text)
        }

    @Test
    fun voluntaryInspectionOnACleanRoom() =
        runTest {
            val inspector = governess + "housekeeping.inspections.perform"
            assertFalse(actions(FakeRoomsSource().withRoom()).inspectionOffered, "sem a permissão")
            assertFalse(actions(FakeRoomsSource().withRoom(pending = true), inspector).inspectionOffered)
            assertFalse(actions(FakeRoomsSource().withRoom(HousekeepingStatus.DIRTY), inspector).inspectionOffered)

            val source = FakeRoomsSource().withRoom()
            val state = actions(source, inspector)
            assertTrue(state.inspectionOffered)
            state.inspect()
            runCurrent()
            assertEquals(listOf(a), source.inspectCalls)
            assertEquals(ROOM_INSPECTED, state.message)
            assertEquals(HousekeepingStatus.INSPECTED, state.status?.housekeepingStatus, "relê o status depois")
            assertFalse(state.inspectionOffered)

            val refused = FakeRoomsSource().withRoom()
            val refusedState = actions(refused, inspector)
            refused.writeError = problem(409, "HOUSEKEEPING_INSPECTION_USE_TASK")
            refusedState.inspect()
            runCurrent()
            assertEquals("Esta UH tem uma tarefa de limpeza. Faça a inspeção pela tarefa.", refusedState.message)
        }
}
