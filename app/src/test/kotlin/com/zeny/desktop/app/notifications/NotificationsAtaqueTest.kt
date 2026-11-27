package com.zeny.desktop.app.notifications

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.NotificationPreference
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.design.feedback.errorMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ROOM_RELEASED_ROW = 1

/**
 * Ataque do testador de etapa (M6 E05) ao sino, ao painel e ao diálogo de preferências: as lacunas do ledger
 * (releitura no "Tentar de novo", rajada com o painel aberto, filtro trocado com página em voo, "Carregar mais"
 * interrompido, recusa do "marcar todas", diálogo fechado ou reaberto com chamada em voo, recusa definitiva da
 * gravação) e a LGPD das linhas de preferência.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NotificationsAtaqueTest {
    private fun TestScope.opened(source: FakeNotificationsSource) =
        NotificationsState(source, backgroundScope).also {
            runCurrent()
            source.emit(RealtimeEvent.Ready)
            runCurrent()
            it.openPanel()
            runCurrent()
        }

    private fun FakeNotificationsSource.withUnread(vararg ns: Int) = apply { ns.forEach { server += notification(it) } }

    private fun FakeNotificationsSource.releaseHeldPages() {
        while (heldPages.isNotEmpty()) heldPages.removeAt(0).complete(Unit)
    }

    private fun problem(
        status: Int,
        code: String,
    ) = ApiError.Problem(status, code, "detalhe do servidor", emptyList())

    @Test
    fun retryAfterADroppedSubscriptionSubscribesAgainAndRereadsTheCount() =
        runTest {
            val source = FakeNotificationsSource().withUnread(1)
            val state = opened(source)
            assertEquals("1", state.badge)

            source.end()
            runCurrent()
            assertTrue(state.disconnected)
            // Chegou uma sem mensagem (a assinatura estava caída): só a releitura do retry a mostra.
            source.server.add(0, notification(2))
            val countsBefore = source.countCalls

            state.retry()
            runCurrent()

            assertFalse(state.disconnected)
            assertEquals(2, source.subscriptions, "o retry assina de novo")
            assertTrue(source.countCalls > countsBefore, "o retry relê o contador")
            assertEquals("2", state.badge, "o contador vem do servidor depois do retry")
            assertEquals(listOf(notificationId(2), notificationId(1)), state.rows.map { it.id })
        }

    @Test
    fun burstWithThePanelOpenReadsTheFirstPageAtMostTwice() =
        runTest {
            val source = FakeNotificationsSource().withUnread(1)
            val state = opened(source)
            val pagesBefore = source.pageCalls.size
            source.holdPages = true

            (2..6).forEach { source.arrive(it) }
            runCurrent()
            assertEquals(pagesBefore + 1, source.pageCalls.size, "uma leitura da lista em voo; as outras esperam")

            source.releaseHeldPages()
            runCurrent()
            source.releaseHeldPages()
            runCurrent()

            assertEquals(pagesBefore + 2, source.pageCalls.size, "a rajada vira uma só releitura pendente")
            assertEquals(listOf(notificationId(6), notificationId(5)), state.rows.map { it.id })
            assertTrue(source.pageCalls.drop(pagesBefore).all { it.second == null }, "só a primeira página")
        }

    @Test
    fun switchingFilterWithTheOldPageInFlightShowsOnlyTheNewFilter() =
        runTest {
            val source = FakeNotificationsSource()
            source.server += notification(1)
            source.server += notification(2).copy(readAt = "2026-11-27T10:00:00Z")
            source.server += notification(3).copy(readAt = "2026-11-27T10:00:00Z")
            val state = opened(source)
            state.closePanel()
            source.holdPages = true

            state.openPanel()
            runCurrent()
            state.selectFilter(NotificationFilter.UNREAD)
            runCurrent()
            // A página antiga (Todas) volta por último: não pode sobrescrever as linhas do filtro novo.
            val held = source.heldPages.toList()
            held.last().complete(Unit)
            runCurrent()
            held.first().complete(Unit)
            runCurrent()

            assertEquals(NotificationFilter.UNREAD, state.filter)
            assertEquals(listOf(notificationId(1)), state.rows.map { it.id }, "só as não lidas")
            assertFalse(state.loading)
        }

    @Test
    fun loadMoreInterruptedByAMessageEndsWithTheFreshFirstPageAndNoDuplicates() =
        runTest {
            val source = FakeNotificationsSource().withUnread(1, 2, 3, 4, 5)
            val state = opened(source)
            assertEquals(listOf(notificationId(1), notificationId(2)), state.rows.map { it.id })
            assertTrue(state.hasMore)
            source.holdPages = true

            state.loadMore()
            runCurrent()
            source.arrive(6)
            runCurrent()
            source.releaseHeldPages()
            runCurrent()
            source.releaseHeldPages()
            runCurrent()

            val ids = state.rows.map { it.id }
            assertEquals(ids.distinct(), ids, "sem linha repetida")
            assertEquals(listOf(notificationId(6), notificationId(1)), ids, "a primeira página relida")
            assertTrue(state.hasMore)
            assertNull(state.error)
        }

    @Test
    fun readAllRefusedByTheServerShowsTheCatalogMessageAndStillRereads() =
        runTest {
            val source = FakeNotificationsSource().withUnread(1, 2)
            val state = opened(source)
            val refusal = problem(403, "PERMISSION_DENIED")
            source.readAllError = refusal
            val countsBefore = source.countCalls
            val pagesBefore = source.pageCalls.size

            state.readAll()
            runCurrent()

            assertEquals(errorMessage(refusal), state.message)
            assertFalse(state.busy)
            assertTrue(source.countCalls > countsBefore, "relê o contador mesmo recusado")
            assertTrue(source.pageCalls.size > pagesBefore, "relê a lista mesmo recusado")
            assertEquals("2", state.badge, "nada foi marcado: o contador do servidor fica")
        }

    @Test
    fun reopeningPreferencesWhileTheFirstReadIsInFlightKeepsLoadingUntilTheNewRead() =
        runTest {
            val fake = FakeNotificationsSource().apply { preferences = CATALOG_PREFERENCES }
            val gates = mutableListOf<CompletableDeferred<Unit>>()
            val source =
                object : NotificationsSource by fake {
                    override suspend fun preferences(): List<NotificationPreference> {
                        CompletableDeferred<Unit>().also { gates += it }.await()
                        return fake.preferences()
                    }
                }
            val state = NotificationPreferencesState(source, backgroundScope)

            state.open()
            runCurrent()
            state.open()
            runCurrent()

            assertEquals(2, gates.size, "a segunda abertura lê de novo")
            assertTrue(state.rows.isEmpty())
            assertTrue(state.loading, "a leitura da segunda abertura ainda está em voo: o diálogo segue carregando")

            gates.last().complete(Unit)
            runCurrent()
            assertFalse(state.loading)
            assertEquals(CATALOG_PREFERENCES.size, state.rows.size)
        }

    @Test
    fun closingPreferencesWhileSavingDropsTheResultWithoutReopening() =
        runTest {
            val source = FakeNotificationsSource().apply { preferences = CATALOG_PREFERENCES }
            val state = NotificationPreferencesState(source, backgroundScope)
            state.open()
            runCurrent()
            state.setPush(ROOM_RELEASED_ROW, false)
            source.holdUpdate = true

            state.save()
            runCurrent()
            assertTrue(state.saving)
            state.close()
            runCurrent()
            source.heldUpdate.forEach { it.complete(Unit) }
            runCurrent()

            assertFalse(state.visible)
            assertFalse(state.saving)
            state.open()
            runCurrent()
            assertFalse(state.visible, "fechado no fim da sessão, não abre mais")
        }

    @Test
    fun saveRefusedAsForbiddenShowsTheCatalogMessageWithoutRereading() =
        runTest {
            val source = FakeNotificationsSource().apply { preferences = CATALOG_PREFERENCES }
            val state = NotificationPreferencesState(source, backgroundScope)
            state.open()
            runCurrent()
            state.setPush(ROOM_RELEASED_ROW, false)
            val refusal = problem(403, "PERMISSION_DENIED")
            source.updateError = refusal
            val readsBefore = source.preferencesCalls

            state.save()
            runCurrent()

            assertEquals(errorMessage(refusal), state.message)
            assertTrue(state.visible, "a recusa definitiva deixa o diálogo aberto com as escolhas")
            assertEquals(readsBefore, source.preferencesCalls, "a recusa definitiva não relê")
            assertFalse(state.rows[ROOM_RELEASED_ROW].push, "a escolha do usuário fica")
            assertFalse(state.saving)
        }

    @Test
    fun saveWithAnEndedSessionWarnsTheUnknownResultAndRereads() =
        runTest {
            val source = FakeNotificationsSource().apply { preferences = CATALOG_PREFERENCES }
            val state = NotificationPreferencesState(source, backgroundScope)
            state.open()
            runCurrent()
            state.setPush(ROOM_RELEASED_ROW, false)
            source.updateError = ApiError.SessionEnded(null)
            val readsBefore = source.preferencesCalls

            state.save()
            runCurrent()

            assertEquals(NotificationText.UNKNOWN_PREFERENCES_RESULT, state.message)
            assertEquals(readsBefore + 1, source.preferencesCalls, "o resultado desconhecido relê")
            assertTrue(state.rows[ROOM_RELEASED_ROW].push, "a tela passa a mostrar o que o servidor tem")
        }
}
