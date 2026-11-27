package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A tela da aba "Tarefas": a data e os botões, as linhas, o detalhe, o vazio, "Carregar mais" e a falha. */
@OptIn(ExperimentalTestApi::class)
class HousekeepingTasksScreenTest {
    private val source = FakeHousekeepingTasksSource()

    private fun ComposeUiTest.screen(permissions: Set<String> = GOVERNESS) {
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { HousekeepingTasksState(source, scope, permissions) }
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme { HousekeepingTasksScreen(state) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun rowsAndDetail() =
        runComposeUiTest {
            source.pages[day(27) to null] =
                Page(
                    listOf(
                        hkTask(TASK_A, status = "ASSIGNED", arrival = true, employee = HOUSEKEEPER, notes = NOTES),
                        hkTask(TASK_B, room = null, area = LOBBY, credits = 1),
                    ),
                    null,
                )
            screen()

            onNodeWithTag("hk-tasks-date").assertTextContains("27/11/2026")
            onNodeWithTag("hk-task-0").assertTextContains("UH 101", substring = true)
            onNodeWithTag("hk-task-0").assertTextContains("Atribuída", substring = true)
            onNodeWithTag("hk-task-0").assertTextContains("Limpeza de saída", substring = true)
            onNodeWithTag("hk-task-0").assertTextContains("Camareira", substring = true)
            onNodeWithTag("hk-task-0").assertTextContains("2 créditos", substring = true)
            onNodeWithTag("hk-task-0").assertTextContains("Chegada prevista", substring = true)
            onNodeWithTag("hk-task-1").assertTextContains("Lobby", substring = true)
            onNodeWithTag("hk-task-1").assertTextContains("1 crédito", substring = true)
            assertFailsWith<AssertionError>("observação na linha") {
                onNodeWithTag("hk-task-0").assertTextContains(NOTES, substring = true)
            }
        }

    @Test
    fun openAndCloseTheDetail() =
        runComposeUiTest {
            source.pages[day(27) to null] =
                Page(listOf(hkTask(TASK_A, notes = NOTES, refusal = "DO_NOT_DISTURB")), null)
            screen()
            onNodeWithTag("hk-task-detail").assertDoesNotExist()

            click("hk-task-0")
            onNodeWithTag("hk-task-detail").assertTextContains("Observações: $NOTES", substring = true)
            onNodeWithTag("hk-task-detail").assertTextContains("Recusa: Não perturbe", substring = true)
            onNodeWithTag("hk-task-detail").assertTextContains("Criada em 27/11/2026 06:00", substring = true)

            click("hk-task-detail-close")
            onNodeWithTag("hk-task-detail").assertDoesNotExist()
        }

    @Test
    fun dateButtonsAndFieldChangeTheDate() =
        runComposeUiTest {
            source.pages[day(26) to null] = Page(listOf(hkTask(TASK_A, date = day(26), status = "DONE")), null)
            source.pages[day(28) to null] = Page(listOf(hkTask(TASK_B, date = day(28), status = "PAUSED")), null)
            source.pages[day(25) to null] = Page(listOf(hkTask(TASK_C, date = day(25), status = "REJECTED")), null)
            screen()

            click("hk-tasks-previous")
            onNodeWithTag("hk-task-0").assertTextContains("Concluída", substring = true)
            click("hk-tasks-next")
            click("hk-tasks-next")
            onNodeWithTag("hk-task-0").assertTextContains("Pausada", substring = true)
            onNodeWithTag("hk-tasks-date").performTextClearance()
            onNodeWithTag("hk-tasks-date").performTextInput("25/11/2026")
            waitForIdle()
            onNodeWithTag("hk-task-0").assertTextContains("Reprovada", substring = true)
            click("hk-tasks-today")
            onNodeWithTag("hk-tasks-date").assertTextContains("27/11/2026")
            assertEquals(
                listOf(day(27), day(26), day(27), day(28), day(25), day(27)),
                source.listRequests.map { it.first },
            )
        }

    @Test
    fun emptyMoreRefreshAndRetry() =
        runComposeUiTest {
            screen()
            onNodeWithTag("hk-tasks-empty").assertTextContains("Nenhuma tarefa nesta data.")
            onNodeWithTag("hk-tasks-more").assertDoesNotExist()

            source.pages[day(27) to null] = Page(listOf(hkTask(TASK_A)), "c2")
            source.pages[day(27) to "c2"] = Page(listOf(hkTask(TASK_B)), null)
            click("hk-tasks-refresh")
            onNodeWithTag("hk-tasks-empty").assertDoesNotExist()
            onNodeWithTag("hk-task-0").assertExists()
            click("hk-tasks-more")
            onNodeWithTag("hk-task-1").assertExists()
            onNodeWithTag("hk-tasks-more").assertDoesNotExist()

            source.tasksFailure = ApiError.Network(IOException("fora"))
            click("hk-tasks-refresh")
            onNodeWithTag("hk-tasks-retry").assertExists()
            source.tasksFailure = null
            click("hk-tasks-retry")
            onNodeWithTag("hk-tasks-retry").assertDoesNotExist()
            onNodeWithTag("hk-task-0").assertExists()
        }
}
