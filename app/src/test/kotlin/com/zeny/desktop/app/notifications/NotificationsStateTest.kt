package com.zeny.desktop.app.notifications

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.realtime.RealtimeEvent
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

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationsStateTest {
    /** O estado vive no `backgroundScope`: a assinatura não termina sozinha e não segura o fim do teste. */
    private fun TestScope.state(source: FakeNotificationsSource) =
        NotificationsState(source, backgroundScope).also { runCurrent() }

    private fun TestScope.ready(source: FakeNotificationsSource) =
        state(source).also {
            source.emit(RealtimeEvent.Ready)
            runCurrent()
        }

    private fun TestScope.opened(source: FakeNotificationsSource) =
        ready(source).also {
            it.openPanel()
            runCurrent()
        }

    private fun FakeNotificationsSource.withUnread(vararg ns: Int) = apply { ns.forEach { server += notification(it) } }

    private fun NotificationsState.ids() = rows.map { it.id }

    @Test
    fun subscribesOnceAndReadsTheCountOnReady() =
        runTest {
            val source = FakeNotificationsSource().withUnread(1, 2)
            val state = state(source)

            assertEquals(listOf(setOf("notifications")), source.subscribedTopics)
            assertEquals(0, source.countCalls)
            assertNull(state.badge)

            source.emit(RealtimeEvent.Ready)
            runCurrent()
            assertEquals(1, source.countCalls)
            assertEquals("2", state.badge)

            source.emit(RealtimeEvent.Reset)
            runCurrent()
            assertEquals(2, source.countCalls)

            source.arrive(3)
            runCurrent()
            assertEquals(3, source.countCalls)
            assertEquals("3", state.badge)
            assertEquals(1, source.subscriptions)
            assertEquals(0, source.pageCalls.size, "o painel fechado não lê a lista")
        }

    @Test
    fun burstOfMessagesReadsTheCountAtMostTwice() =
        runTest {
            val source = FakeNotificationsSource().withUnread(1)
            source.holdCount = true
            val state = ready(source)
            assertEquals(1, source.countCalls)

            (2..6).forEach { source.arrive(it) }
            runCurrent()
            assertEquals(1, source.countCalls, "uma leitura em voo; as outras esperam")

            source.heldCount.removeAt(0).complete(Unit)
            runCurrent()
            assertEquals("1", state.badge)
            assertEquals(2, source.countCalls, "a rajada vira uma só leitura pendente")

            source.heldCount.removeAt(0).complete(Unit)
            runCurrent()
            assertEquals(2, source.countCalls)
            assertEquals("6", state.badge, "o valor final é o do servidor")
        }

    @Test
    fun badgeShowsTheServerCount() =
        runTest {
            assertNull(NotificationText.badge(null))
            assertNull(NotificationText.badge(0))
            assertEquals("1", NotificationText.badge(1))
            assertEquals("99", NotificationText.badge(99))
            assertEquals("99+", NotificationText.badge(100))

            val source = FakeNotificationsSource()
            val state = ready(source)
            assertNull(state.badge, "zero esconde o número")
            assertEquals(0, state.count)

            (1..120).forEach { source.server += notification(it % 10) }
            source.message(1)
            runCurrent()
            assertEquals("99+", state.badge)
            assertEquals(120, state.count)
        }

    @Test
    fun countFailureKeepsTheLastValue() =
        runTest {
            val source = FakeNotificationsSource().withUnread(1, 2)
            val state = ready(source)
            assertEquals("2", state.badge)

            source.countError = networkError()
            source.arrive(3)
            runCurrent()

            assertEquals("2", state.badge)
            assertNull(state.error, "a falha do contador não vira erro do painel")

            source.countError = null
            source.arrive(4)
            runCurrent()
            assertEquals("4", state.badge)
        }

    @Test
    fun panelLoadsOnOpenAndPages() =
        runTest {
            val source = FakeNotificationsSource()
            source.server += listOf(notification(3), notification(2, read = true), notification(1))
            val state = ready(source)
            assertFalse(state.panelOpen)

            state.openPanel()
            runCurrent()

            assertTrue(state.panelOpen)
            assertEquals(listOf<Pair<Boolean, String?>>(false to null), source.pageCalls)
            assertEquals(listOf(notificationId(3), notificationId(2)), state.ids(), "da mais nova para a mais antiga")
            assertTrue(state.hasMore)
            assertFalse(state.loading)

            state.loadMore()
            runCurrent()
            assertEquals(false to "2", source.pageCalls.last())
            assertEquals(listOf(notificationId(3), notificationId(2), notificationId(1)), state.ids())
            assertFalse(state.hasMore)

            state.selectFilter(NotificationFilter.UNREAD)
            runCurrent()
            assertEquals(true to null, source.pageCalls.last())
            assertEquals(NotificationFilter.UNREAD, state.filter)
            assertEquals(listOf(notificationId(3), notificationId(1)), state.ids())

            source.arrive(4)
            runCurrent()
            assertEquals(true to null, source.pageCalls.last(), "a mensagem com o painel aberto relê a primeira página")
            assertEquals(listOf(notificationId(4), notificationId(3)), state.ids())

            state.closePanel()
            val calls = source.pageCalls.size
            source.arrive(5)
            runCurrent()
            assertEquals(calls, source.pageCalls.size, "com o painel fechado, só o contador")
        }

    @Test
    fun openingThePanelRereadsTheCount() =
        runTest {
            val source = FakeNotificationsSource().withUnread(1)
            val state = ready(source)
            assertEquals("1", state.badge)
            val counts = source.countCalls

            // Uma chega sem que a mensagem dela tenha passado (a assinatura caiu, por exemplo).
            source.server.add(0, notification(2))
            state.openPanel()
            runCurrent()

            assertEquals(counts + 1, source.countCalls, "abrir o painel relê o contador")
            assertEquals("2", state.badge)
        }

    @Test
    fun anotherFilterClearsTheRowsAtOnce() =
        runTest {
            val source = FakeNotificationsSource()
            source.server += listOf(notification(2, read = true), notification(1))
            val state = opened(source)
            assertEquals(listOf(notificationId(2), notificationId(1)), state.ids())

            source.holdPages = true
            state.selectFilter(NotificationFilter.UNREAD)

            assertTrue(state.rows.isEmpty(), "as linhas do filtro anterior somem antes da leitura")
            assertFalse(state.hasMore)
            assertTrue(state.loading)
            runCurrent()
            assertTrue(state.rows.isEmpty(), "nem enquanto a leitura do novo filtro está na rede")

            source.heldPages.removeAt(0).complete(Unit)
            runCurrent()
            assertEquals(listOf(notificationId(1)), state.ids())
        }

    @Test
    fun emptyListAndListFailure() =
        runTest {
            val source = FakeNotificationsSource()
            source.pageError = networkError()
            val state = opened(source)

            assertNotNull(state.error)
            assertTrue(state.rows.isEmpty())

            source.pageError = null
            state.retry()
            runCurrent()
            assertNull(state.error)
            assertTrue(state.rows.isEmpty())
            assertFalse(state.loading)
        }

    @Test
    fun markOneAsRead() =
        runTest {
            val source = FakeNotificationsSource().withUnread(2, 1)
            val state = opened(source)
            assertEquals("2", state.badge)
            assertTrue(state.rows[0].unread)
            val countsBefore = source.countCalls

            state.markRead(notificationId(2))
            runCurrent()

            assertEquals(listOf(notificationId(2)), source.readCalls)
            assertFalse(state.rows[0].unread)
            assertTrue(state.rows[1].unread)
            assertEquals(countsBefore + 1, source.countCalls, "o contador é relido, não decrementado")
            assertEquals("1", state.badge)
            assertNull(state.message)
        }

    @Test
    fun readAllRereadsInsteadOfZeroing() =
        runTest {
            val source = FakeNotificationsSource().withUnread(2, 1)
            val state = opened(source)
            assertEquals("2", state.badge)

            state.readAll()
            runCurrent()
            assertEquals(1, source.readAllCalls)
            assertNull(state.badge, "o contador relido é zero")
            assertEquals(0, state.count)
            assertTrue(state.rows.none { it.unread }, "a lista é relida")

            // Uma nova chega enquanto o "marcar todas" está na rede: o contador final é o relido, não zero.
            source.server += notification(3)
            source.holdReadAll = true
            state.readAll()
            runCurrent()
            assertTrue(state.busy)
            state.readAll()
            runCurrent()
            assertEquals(2, source.readAllCalls, "sem envio duplo enquanto grava")

            source.arrive(4)
            runCurrent()
            source.heldReadAll.removeAt(0).complete(Unit)
            runCurrent()

            assertFalse(state.busy)
            assertEquals("1", state.badge)
            assertEquals(listOf(true), state.rows.take(1).map { it.unread })
        }

    @Test
    fun detailShowsTitleBodyAndTime() =
        runTest {
            val source = FakeNotificationsSource()
            source.server += listOf(notification(2, read = true), notification(1))
            val state = opened(source)

            state.openDetail(notificationId(2))
            runCurrent()
            val read = assertNotNull(state.detail)
            assertEquals("UH 102 liberada", read.title)
            assertEquals("A UH 102 está pronta para o check-in.", read.body)
            assertEquals("27/11/2026 10:02", read.time, "no fuso do hotel")
            assertEquals("UH liberada", read.typeLabel)
            assertTrue(source.readCalls.isEmpty(), "a já lida não vai à rede")

            state.openDetail(notificationId(1))
            runCurrent()
            assertEquals(listOf(notificationId(1)), source.readCalls, "abrir uma não lida a marca como lida")
            assertFalse(assertNotNull(state.detail).unread)
            assertFalse(state.rows[1].unread)

            state.closeDetail()
            assertNull(state.detail)

            val noZone = FakeNotificationsSource()
            noZone.zone = null
            noZone.server += notification(1, read = true)
            val other = opened(noZone)
            assertEquals("—", other.rows[0].time, "sem fuso, \"—\"")
        }

    @Test
    fun unknownTypeOrFailedPreferencesShowTheGenericLabel() =
        runTest {
            val source = FakeNotificationsSource()
            source.server += listOf(notification(2, type = "maintenance.something-new"), notification(1))
            val state = opened(source)
            assertEquals(listOf("Aviso", "UH liberada"), state.rows.map { it.typeLabel })
            assertEquals(1, source.preferencesCalls)

            state.closePanel()
            state.openPanel()
            runCurrent()
            assertEquals(1, source.preferencesCalls, "as preferências são lidas uma vez por sessão")

            val failing = FakeNotificationsSource()
            failing.preferencesError = networkError()
            failing.businessDayError = networkError()
            failing.server += notification(1)
            val other = opened(failing)
            assertEquals(listOf("Aviso"), other.rows.map { it.typeLabel })
            assertEquals(listOf("—"), other.rows.map { it.time })
            assertNull(other.error, "o painel continua")
            assertEquals("UH 101 liberada", other.rows[0].title)
        }

    @Test
    fun newSessionStartsCleanAndCancelsTheOld() =
        runTest {
            val source = FakeNotificationsSource().withUnread(1, 2, 3)
            source.holdCount = true
            val old = ready(source)
            old.openPanel()
            runCurrent()
            assertEquals(1, source.activeSubscriptions)

            old.close()
            runCurrent()
            assertEquals(0, source.activeSubscriptions, "a assinatura velha é cancelada")

            source.server.clear()
            source.holdCount = false
            val fresh = state(source)
            assertFalse(fresh.panelOpen)
            assertTrue(fresh.rows.isEmpty())
            assertNull(fresh.badge)
            source.emit(RealtimeEvent.Ready)
            runCurrent()

            source.heldCount.forEach { it.complete(Unit) }
            runCurrent()
            assertNull(fresh.badge)
            assertNull(old.badge, "a leitura da sessão velha não chega a lugar nenhum")
            assertEquals(1, source.activeSubscriptions)

            val pages = source.pageCalls.size
            old.openPanel()
            old.markRead(notificationId(1))
            old.readAll()
            runCurrent()
            assertEquals(pages, source.pageCalls.size)
            assertTrue(source.readCalls.isEmpty())
            assertEquals(0, source.readAllCalls)
        }

    @Test
    fun unknownReadResultWarnsAndRereads() =
        runTest {
            val source = FakeNotificationsSource().withUnread(1)
            val state = opened(source)
            val pages = source.pageCalls.size
            val counts = source.countCalls

            source.readError = networkError()
            state.markRead(notificationId(1))
            runCurrent()
            assertEquals("Não foi possível confirmar a leitura.", state.message)
            assertEquals(pages + 1, source.pageCalls.size)
            assertEquals(counts + 1, source.countCalls)

            source.readAllError = networkError()
            state.readAll()
            runCurrent()
            assertEquals("Não foi possível confirmar a leitura.", state.message)
            assertEquals(pages + 2, source.pageCalls.size)

            source.readError = ApiError.Problem(404, "NOTIFICATION_NOT_FOUND", "Não encontrada.", emptyList())
            state.markRead(notificationId(1))
            runCurrent()
            assertNotNull(state.message)
            assertFalse(state.message.orEmpty().contains("NOTIFICATION_NOT_FOUND"), "nada de código cru")
        }

    @Test
    fun droppedSubscriptionKeepsTheBellUntilRetry() =
        runTest {
            val source = FakeNotificationsSource().withUnread(1)
            val state = ready(source)
            source.end()
            runCurrent()
            assertEquals("1", state.badge)
            assertTrue(state.disconnected)

            state.retry()
            runCurrent()
            assertFalse(state.disconnected)
            assertEquals(2, source.subscriptions)
        }

    @Test
    fun toStringHasNoTitleNorBody() =
        runTest {
            val source = FakeNotificationsSource().withUnread(1)
            val state = opened(source)
            state.openDetail(notificationId(1))
            runCurrent()

            for (text in listOf(state.rows[0].toString(), assertNotNull(state.detail).toString())) {
                assertFalse(text.contains("UH 101"), text)
                assertFalse(text.contains("check-in"), text)
            }
        }
}
