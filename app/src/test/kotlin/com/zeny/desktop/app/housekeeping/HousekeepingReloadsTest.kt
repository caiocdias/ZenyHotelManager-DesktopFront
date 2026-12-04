package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.facade.AssignmentPlan
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** As releituras das abas da Governança sob os eventos da execução: uma por rajada, só com a aba à vista. */
@OptIn(ExperimentalCoroutinesApi::class)
class HousekeepingReloadsTest {
    private val source = FakeHousekeepingTasksSource()

    private fun TestScope.planState(): HousekeepingPlanState {
        source.pages[day(27) to null] = Page(listOf(hkTask(TASK_A), hkTask(TASK_B)), null)
        return HousekeepingPlanState(source, backgroundScope, PLANNER) { day(27) }.also { runCurrent() }
    }

    @Test
    fun burstOfTaskEventsRereadsThePlanOnce() =
        runTest {
            val state = planState()
            assertEquals(1, source.planReads.size)
            val held = CompletableDeferred<AssignmentPlan?>()
            source.heldPlans += held
            source.emit(taskEvent(TASK_A))
            runCurrent()
            repeat(5) { source.emit(taskEvent(TASK_B, it + 3L)) }
            runCurrent()
            assertEquals(2, source.planReads.size, "a rajada espera a releitura em voo")
            held.complete(null)
            runCurrent()
            assertEquals(3, source.planReads.size, "uma releitura a mais no fim, nunca uma por evento")
            state.close()
        }

    @Test
    fun closedTabDoesNotRereadOnTaskEvents() =
        runTest {
            val state = planState()
            state.setVisible(false)
            repeat(3) { source.emit(taskEvent(TASK_A, it + 2L)) }
            source.emit(RealtimeEvent.Message(HK_TOPIC, PLAN_EVENT, PLAN_ID, 4))
            source.emit(RealtimeEvent.Reset)
            runCurrent()
            assertEquals(1, source.planReads.size)
            state.setVisible(true)
            runCurrent()
            assertEquals(2, source.planReads.size, "ao voltar à aba, uma releitura")
            state.setVisible(false)
            state.setVisible(true)
            runCurrent()
            assertEquals(2, source.planReads.size, "sem evento, nada a reler")
        }

    @Test
    fun scheduleIsReadOncePerDate() =
        runTest {
            val state = planState()
            repeat(3) {
                source.emit(taskEvent(TASK_A, it + 2L))
                runCurrent()
            }
            assertEquals(4, source.planReads.size)
            assertEquals(1, source.housekeepersRequests.size, "os eventos não releem a escala")
            state.refresh()
            runCurrent()
            assertEquals(2, source.housekeepersRequests.size, "\"Atualizar\" relê a escala")
        }

    @Test
    fun burstOfUnknownIdsReloadsOnce() =
        runTest {
            source.pages[day(27) to null] = Page(listOf(hkTask(TASK_A)), null)
            val state = HousekeepingTasksState(source, backgroundScope, GOVERNESS).also { runCurrent() }
            val before = source.listRequests.size
            val held = CompletableDeferred<Page<HousekeepingTask>>()
            source.heldPages += held
            source.byId[TASK_B] = hkTask(TASK_B, version = 2)
            source.byId[TASK_C] = hkTask(TASK_C, version = 2)
            source.emit(taskEvent(TASK_B))
            runCurrent()
            source.emit(taskEvent(TASK_C))
            source.emit(RealtimeEvent.Message(HK_TOPIC, PLAN_EVENT, PLAN_ID, 3))
            runCurrent()
            assertEquals(before + 1, source.listRequests.size, "não recomeça a cada evento")
            held.complete(Page(listOf(hkTask(TASK_A), hkTask(TASK_B)), null))
            runCurrent()
            assertEquals(before + 2, source.listRequests.size, "uma recarga a mais no fim")
            state.close()
        }

    @Test
    fun reloadKeepsTheLoadedPagesAndTheWrittenVersion() =
        runTest {
            source.pages[day(27) to null] = Page(listOf(hkTask(TASK_A)), "c2")
            source.pages[day(27) to "c2"] = Page(listOf(hkTask(TASK_B)), null)
            val state = HousekeepingTasksState(source, backgroundScope, GOVERNESS).also { runCurrent() }
            state.loadMore()
            runCurrent()
            state.applyWritten(hkTask(TASK_A, status = "IN_PROGRESS", version = 5))
            source.emit(RealtimeEvent.Message(HK_TOPIC, PLAN_EVENT, PLAN_ID, 3))
            runCurrent()
            assertEquals(listOf(TASK_A, TASK_B), state.tasks?.map { it.id }, "as duas páginas relidas")
            assertEquals(5L, state.tasks?.first()?.version, "a recarga não desfaz a versão escrita")
        }
}
