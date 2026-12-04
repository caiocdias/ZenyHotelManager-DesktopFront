package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.app.checklists.FakePhotoPort
import com.zeny.desktop.core.http.Page
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A aba "Tarefas" com as ações: a leitura por id ao abrir o detalhe, a tarefa escrita e os eventos da própria ação. */
@OptIn(ExperimentalCoroutinesApi::class)
class HousekeepingTasksExecutionTest {
    private val source = FakeHousekeepingTasksSource()
    private val listed = hkTask(TASK_A, status = "ASSIGNED", employee = HOUSEKEEPER, notes = NOTES)
    private val execution = FakeHousekeepingExecutionSource(listed.copy(version = 3))

    private fun TestScope.tasksState(): HousekeepingTasksState {
        source.pages[day(27) to null] = Page(listOf(listed, hkTask(TASK_B)), null)
        source.byId[TASK_A] = listed.copy(version = 3)
        return HousekeepingTasksState(
            source,
            backgroundScope,
            EXECUTOR,
            executionSource = execution,
            photos = FakePhotoPort(),
            openInspections = OpenInspections(),
        ).also { runCurrent() }
    }

    @Test
    fun openReadsTheTaskById() =
        runTest {
            val state = tasksState()
            source.heldTasks += CompletableDeferred()
            state.open(TASK_A)
            runCurrent()
            assertNull(state.execution, "as ações esperam a leitura por id")
            source.heldTasks.clear()
            state.closeDetail()

            state.open(TASK_A)
            runCurrent()
            val actions = assertNotNull(state.execution)
            assertEquals(3L, actions.task.version)
            assertEquals(listOf(TASK_A, TASK_A), source.taskRequests)
            assertEquals(listOf(ExecutionAction.START, ExecutionAction.REFUSE), actions.actions)
        }

    @Test
    fun openReadFailureShowsTheErrorAndRetries() =
        runTest {
            val state = tasksState()
            source.taskFailure = IllegalStateException("caiu")
            state.open(TASK_A)
            runCurrent()
            assertNotNull(state.detailError)
            assertNull(state.execution)

            source.taskFailure = null
            state.retryOpen()
            runCurrent()
            assertNull(state.detailError)
            assertNotNull(state.execution)
        }

    @Test
    fun writtenTaskReplacesTheLineAndKeepsTheNotes() =
        runTest {
            val state = tasksState()
            state.open(TASK_A)
            runCurrent()
            assertNotNull(state.execution).start()
            runCurrent()

            assertEquals("Em andamento", state.tasks?.first()?.status)
            assertEquals(4L, state.tasks?.first()?.version)
            assertEquals(NOTES, state.detail?.notes, "a resposta das ações não traz as observações")

            // O evento da própria ação (mesma versão) não muda nada; uma versão velha não regride.
            source.byId[TASK_A] = execution.current
            source.emit(taskEvent(TASK_A, 4))
            runCurrent()
            state.applyWritten(listed.copy(status = "ASSIGNED", version = 3))
            assertEquals("Em andamento", state.tasks?.first()?.status)
        }

    @Test
    fun otherSessionEventUpdatesTheOpenActions() =
        runTest {
            val state = tasksState()
            state.open(TASK_A)
            runCurrent()
            source.byId[TASK_A] = listed.copy(status = "REFUSED", refusalReason = "GUEST_REFUSED", version = 7)
            source.emit(taskEvent(TASK_A, 7))
            runCurrent()
            val actions = assertNotNull(state.execution)
            assertEquals(7L, actions.task.version)
            assertEquals(listOf(ExecutionAction.RETRY), actions.actions)
        }

    @Test
    fun rejectedItemsShowAsACount() =
        runTest {
            val state = tasksState()
            source.byId[TASK_A] = listed.copy(status = "REJECTED", version = 5, rejectedItems = listOf("bed", "tv"))
            state.open(TASK_A)
            runCurrent()
            val lines = assertNotNull(state.detail).lines
            assertTrue("2 itens reprovados" in lines, lines.toString())
            assertTrue(lines.none { "bed" in it })
        }

    @Test
    fun closingTheDetailClosesTheActions() =
        runTest {
            val state = tasksState()
            state.open(TASK_A)
            runCurrent()
            assertNotNull(state.execution)
            state.closeDetail()
            assertNull(state.execution)
        }
}
