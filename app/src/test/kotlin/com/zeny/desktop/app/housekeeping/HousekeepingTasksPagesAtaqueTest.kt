package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Ataque da M7 E18 à recarga da lista de tarefas (mais de uma página de 50, "Carregar mais" em voo durante a recarga)
 * e à virada do dia seguida pela governança com a resposta da data chegando depois de o usuário trocar a data.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HousekeepingTasksPagesAtaqueTest {
    private val source = FakeHousekeepingTasksSource()

    private fun TestScope.tasksState(onNewer: () -> Unit = {}): HousekeepingTasksState =
        HousekeepingTasksState(source, backgroundScope, GOVERNESS, onNewer).also { runCurrent() }

    private fun HousekeepingTasksState.ids() = assertNotNull(tasks, "a lista não chegou").map { it.id }

    private fun id(n: Int) = String.format(Locale.ROOT, "0190f000-0000-7000-8000-%012d", n)

    private fun tasks(range: IntRange): List<HousekeepingTask> = range.map { hkTask(id(it)) }

    /** 120 tarefas em páginas de 50, 50 e 20: com as três carregadas, a recarga mantém as 120, na ordem. */
    @Test
    fun refreshKeepsMoreThanTwoFullPages() =
        runTest {
            source.pages[day(27) to null] = Page(tasks(1..50), "c2")
            source.pages[day(27) to "c2"] = Page(tasks(51..100), "c3")
            source.pages[day(27) to "c3"] = Page(tasks(101..120), null)
            val state = tasksState()
            state.loadMore()
            runCurrent()
            state.loadMore()
            runCurrent()
            assertEquals((1..120).map(::id), state.ids())

            source.listRequests.clear()
            source.emit(RealtimeEvent.Message(HK_TOPIC, PLAN_EVENT, PLAN_ID, 1))
            runCurrent()

            assertEquals((1..120).map(::id), state.ids(), "a recarga perdeu tarefas à vista")
            assertEquals(3, source.listRequests.size)
            assertFalse(state.hasMore)
            assertEquals(setOf(50), source.limits)
        }

    /** "Carregar mais" em voo quando a recarga começa: a página velha não entra duplicada e a lista não trava. */
    @Test
    fun loadMoreInFlightDuringRefreshIsDiscarded() =
        runTest {
            source.pages[day(27) to null] = Page(tasks(1..50), "c2")
            source.pages[day(27) to "c2"] = Page(tasks(51..60), null)
            val state = tasksState()
            val held = CompletableDeferred<Page<HousekeepingTask>>().also { source.heldPages += it }
            state.loadMore()
            runCurrent()

            state.refresh()
            runCurrent()
            held.complete(Page(tasks(51..60), null))
            runCurrent()

            assertEquals((1..50).map(::id), state.ids(), "a página da geração anterior entrou na lista nova")
            assertFalse(state.loading)
            assertTrue(state.hasMore)
            state.loadMore()
            runCurrent()
            assertEquals((1..60).map(::id), state.ids())
            assertEquals(state.ids().toSet().size, state.ids().size, "tarefa duplicada")
        }

    /** A releitura da data pela tarefa nova chega depois de o usuário ir ao dia anterior: a lista fica onde ele pôs. */
    @Test
    fun lateBusinessDateDoesNotYankTheUserBack() =
        runTest {
            source.pages[day(27) to null] = Page(listOf(hkTask(TASK_A)), null)
            source.pages[day(26) to null] = Page(listOf(hkTask(TASK_C, date = day(26))), null)
            var shellRereads = 0
            val state = tasksState { shellRereads++ }
            assertEquals(day(27), state.date)

            val held = CompletableDeferred<BusinessDay>()
            source.heldBusinessDays += held
            source.byId[TASK_B] = hkTask(TASK_B, date = day(28), version = 1)
            source.emit(taskEvent(TASK_B, 1))
            runCurrent()
            assertEquals(1, shellRereads)
            state.previous()
            runCurrent()
            held.complete(BusinessDay(day(28), SAO_PAULO))
            runCurrent()

            assertEquals(day(26), state.date, "a resposta da data levou a lista para outro dia")
            assertEquals(listOf(TASK_C), state.ids())
        }
}
