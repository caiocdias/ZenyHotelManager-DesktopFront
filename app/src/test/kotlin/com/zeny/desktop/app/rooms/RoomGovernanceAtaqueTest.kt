package com.zeny.desktop.app.rooms

import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.FoundOccupancy
import com.zeny.desktop.core.facade.HousekeepingTransition.MARK_DIRTY
import com.zeny.desktop.core.facade.RoomServiceFlag
import com.zeny.desktop.sdk.model.RoomStatusChangeResponse.Field
import com.zeny.desktop.sdk.model.RoomStatusResponse.HousekeepingStatus
import com.zeny.desktop.sdk.model.RoomStatusResponse.Occupancy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "rooms.status.read"
private const val USERS_READ = "iam.users.read"
private val GOVERNESS = setOf(READ, "rooms.status.manage", "rooms.status.observe", "rooms.status.flag")
private const val STALE = "A UH foi alterada por outra pessoa. A situação foi recarregada; confira e tente de novo."

/**
 * Ataques do testador aos estados da Governança (M6 E01): o histórico com páginas que se sobrepõem, o estado só com
 * leitura, o `close` com escrita e leitura em voo, o `428` sem corpo, leituras fora de ordem e o cancelamento na
 * leitura dos nomes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RoomGovernanceAtaqueTest {
    private val a = roomId(1)
    private val me = SessionUser(userId(1), "Ana Souza")

    private fun FakeRoomsSource.withRoom(
        version: Long = 1,
        housekeeping: HousekeepingStatus = HousekeepingStatus.CLEAN,
        occupancy: Occupancy = Occupancy.VACANT,
    ) = apply { put(roomStatus(a, "101", housekeeping = housekeeping, occupancy = occupancy, version = version)) }

    private fun TestScope.actions(
        source: FakeRoomsSource,
        permissions: Set<String> = GOVERNESS,
    ) = RoomActionsState(source, backgroundScope, a, permissions).also { runCurrent() }

    private fun TestScope.history(source: FakeRoomsSource) =
        RoomHistoryState(source, backgroundScope, a, AuthorNames(source, setOf(READ), me)).also { runCurrent() }

    // ---- Histórico ----

    @Test
    fun historyNextPageThatRepeatsALineOfTheFirstShowsItOnce() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            source.historyPageSize = 2
            source.history[a] = listOf(statusChange(1), statusChange(2), statusChange(3))
            val state = history(source)
            assertEquals(2, state.lines.size)

            // Uma mudança nova entrou no topo antes de o tempo real avisar: o cursor por posição repete a linha 2.
            source.history[a] = listOf(statusChange(4), statusChange(1), statusChange(2), statusChange(3))
            state.more()
            runCurrent()

            val ids = state.lines.map { it.id }
            assertEquals(ids.distinct(), ids, "\"Carregar mais\" repetiu uma linha: $ids")
            assertEquals(3, ids.size)
        }

    @Test
    fun historyCloseDiscardsTheReadInFlight() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            source.history[a] = listOf(statusChange(1))
            source.holdHistory = true
            val state = history(source)
            assertEquals(1, source.heldHistory.size)

            state.close()
            source.heldHistory.single().complete(Unit)
            runCurrent()

            assertEquals(emptyList(), state.lines, "a leitura em voo mudou o estado fechado")
            assertNull(state.error)
            state.onStatus(roomStatus(a, "101", version = 5))
            state.retry()
            runCurrent()
            assertEquals(1, source.historyCalls.size, "o estado fechado voltou a ler")
        }

    @Test
    fun historyShowsUnknownFlagAndOccupancyTextAsOther() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            source.history[a] =
                listOf(
                    statusChange(1, Field.SERVICE_FLAG, "PLEASE_KNOCK", null),
                    statusChange(2, Field.OCCUPANCY, null, "HALF"),
                    statusChange(3, Field.GUEST_COUNT, "2", "3"),
                )
            val lines = history(source).lines
            assertEquals(listOf("Outro (PLEASE_KNOCK) → —", "— → Outro (HALF)", "2 → 3"), lines.map { it.change })
        }

    // ---- Ações: estado só com leitura ----

    @Test
    fun readOnlyStateFollowsTheMapWithoutReadingTheEtag() =
        runTest {
            val source = FakeRoomsSource().withRoom(occupancy = Occupancy.OCCUPIED)
            val state = actions(source, setOf(READ))
            assertEquals(emptyList(), source.statusVersionCalls, "leu o ETag sem ação a oferecer")

            val dirty = HousekeepingStatus.DIRTY
            val newer = roomStatus(a, "101", housekeeping = dirty, occupancy = Occupancy.OCCUPIED, version = 4)
            state.onStatus(newer)
            runCurrent()

            assertEquals(emptyList(), source.statusVersionCalls, "a versão do mapa disparou a leitura do ETag")
            assertEquals(4, state.status?.version, "o painel não acompanhou o mapa")
            assertEquals(HousekeepingStatus.DIRTY, state.status?.housekeepingStatus)
            assertEquals(emptyList(), state.transitions)
            assertEquals(emptyList(), state.flags)
            assertFalse(state.enabled)
            assertFalse(state.retryOffered)
            assertNull(state.message)

            // Forçadas direto no estado, sem versão guardada, as ações não vão à rede.
            state.change(MARK_DIRTY)
            state.setFlag(RoomServiceFlag.DO_NOT_DISTURB)
            runCurrent()
            assertEquals(emptyList(), source.housekeepingCalls)
            assertEquals(emptyList(), source.flagCalls)
        }

    // ---- Ações: close com escrita em voo ----

    @Test
    fun closeWithAWriteInFlightIgnoresItsResult() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            val state = actions(source)
            val before = state.version
            source.holdWrites = true
            state.change(MARK_DIRTY)
            runCurrent()
            assertEquals(1, source.heldWrites.size)

            state.close()
            source.heldWrites.single().complete(Unit)
            runCurrent()

            assertEquals(before, state.version, "a resposta da escrita mudou o estado fechado")
            assertNull(state.message)
            assertEquals(1, source.statusVersionCalls.size, "o estado fechado releu a UH")
            assertFalse(state.enabled)
        }

    @Test
    fun closeWithAFailingWriteInFlightShowsNothingAndDoesNotReread() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            val state = actions(source)
            source.holdWrites = true
            source.writeError = ApiError.PreconditionFailed(null)
            state.change(MARK_DIRTY)
            runCurrent()

            state.close()
            source.heldWrites.single().complete(Unit)
            runCurrent()

            assertNull(state.message, "o 412 da escrita cancelada apareceu no estado fechado")
            assertEquals(1, source.statusVersionCalls.size, "o 412 da escrita cancelada releu a UH")
        }

    // ---- Ações: 428 sem corpo ----

    @Test
    fun preconditionRequiredWithoutBodyRereadsLikeStale() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            val state = actions(source)
            source.writeError = ApiError.Unexpected(428)
            state.change(MARK_DIRTY)
            runCurrent()

            assertEquals(STALE, state.message)
            assertEquals(2, source.statusVersionCalls.size, "o 428 sem corpo não releu a UH")
            assertEquals(1, source.housekeepingCalls.size, "a mudança foi repetida sozinha")
        }

    @Test
    fun otherUnexpectedStatusIsNotTreatedAsStale() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            val state = actions(source)
            source.writeError = ApiError.Unexpected(418)
            state.change(MARK_DIRTY)
            runCurrent()

            assertFalse(state.message == STALE, "um status qualquer virou o aviso do 412")
            assertEquals(1, source.housekeepingCalls.size)
        }

    // ---- Ações: leituras fora de ordem ----

    @Test
    fun olderReadAnsweringLastDoesNotReplaceTheNewerEtag() =
        runTest {
            val source = FakeRoomsSource().withRoom(version = 1)
            val state = actions(source)
            assertEquals("\"room-1\"", state.version?.etag)

            // A escrita voa com o ETag 1; o mapa avança para 2 e o estado relê (leitura A, presa, vê a 2).
            source.holdWrites = true
            source.writeError = ApiError.PreconditionFailed(null)
            state.change(MARK_DIRTY)
            runCurrent()
            source.holdStatusVersion = true
            source.withRoom(version = 2)
            state.onStatus(roomStatus(a, "101", version = 2))
            runCurrent()
            assertEquals(1, source.heldStatusVersion.size)

            // A UH vai à 3; a escrita volta com 412 e relê (leitura B, presa, vê a 3).
            source.withRoom(version = 3)
            source.heldWrites.single().complete(Unit)
            runCurrent()
            assertEquals(2, source.heldStatusVersion.size)

            // B responde antes de A.
            source.heldStatusVersion[1].second.complete(Unit)
            runCurrent()
            source.heldStatusVersion[0].second.complete(Unit)
            runCurrent()

            assertEquals("\"room-3\"", state.version?.etag, "a leitura mais velha trocou o ETag pelo velho")
            assertEquals(3, state.status?.version)
            assertTrue(state.enabled)
            assertEquals(STALE, state.message)

            source.writeError = null
            source.holdWrites = false
            state.change(MARK_DIRTY)
            runCurrent()
            assertEquals("\"room-3\"", source.housekeepingCalls.last().etag)
        }

    // ---- Ações: número de pessoas ----

    @Test
    fun guestCountWithNonAsciiDigitsIsRefusedLocally() =
        runTest {
            val source = FakeRoomsSource().withRoom()
            val state = actions(source)
            for (typed in listOf("٣", "３", "3 4", "1e1", "0x3")) {
                state.occupancy = FoundOccupancy.OCCUPIED
                state.guestCount = typed
                state.record()
                runCurrent()
                assertEquals("Informe um número de 1 a 40.", state.guestCountError, "aceitou '$typed'")
            }
            assertEquals(emptyList(), source.observationCalls, "um número fora do formato foi à rede")
        }

    // ---- Autores ----

    @Test
    fun cancelledNamesReadIsNotRememberedAsAFailure() =
        runTest {
            val other = userId(2)
            val source = FakeRoomsSource().apply { names = userNamesOf(other to "Bruno Lima") }
            val authors = AuthorNames(source, setOf(READ, USERS_READ), me)

            source.holdUserNames = true
            val first = launch { authors.authorOf(other) }
            runCurrent()
            assertEquals(1, source.userNamesCalls)
            first.cancel()
            runCurrent()

            source.holdUserNames = false
            assertEquals("Bruno Lima", authors.authorOf(other), "o cancelamento ficou guardado como falha")
            assertEquals(2, source.userNamesCalls)
            authors.authorOf(other)
            assertEquals(2, source.userNamesCalls, "depois da leitura completa, leu de novo")
        }

    @Test
    fun namesAreNeverShownForAnIdWithoutUsersRead() =
        runTest {
            val other = userId(2)
            val source = FakeRoomsSource().apply { names = userNamesOf(other to "Bruno Lima") }
            source.history[a] = listOf(statusChange(1, changedBy = other))
            source.withRoom()
            val state = RoomHistoryState(source, backgroundScope, a, AuthorNames(source, setOf(READ), null))
            runCurrent()

            assertEquals("Outro usuário", state.lines.single().author)
            assertEquals(0, source.userNamesCalls)
            assertFalse(other in state.lines.single().toString() || "Bruno" in state.toString())
        }
}
