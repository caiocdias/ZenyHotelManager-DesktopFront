package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.checklists.FakePhotoPort
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** O painel das ações no detalhe da tarefa: os botões por status, a recusa, a conclusão e a inspeção. */
@OptIn(ExperimentalTestApi::class)
class HousekeepingExecutionPanelTest {
    private val source = FakeHousekeepingTasksSource()
    private val listed = hkTask(TASK_A, status = "ASSIGNED", employee = HOUSEKEEPER)
    private val execution = FakeHousekeepingExecutionSource(listed.copy(version = 3))

    private fun ComposeUiTest.screen(permissions: Set<String> = EXECUTOR) {
        source.pages[day(27) to null] = Page(listOf(listed), null)
        source.byId[TASK_A] = listed.copy(version = 3)
        setContent {
            val scope = rememberCoroutineScope()
            val state =
                remember {
                    HousekeepingTasksState(
                        source,
                        scope,
                        permissions,
                        executionSource = execution,
                        photos = FakePhotoPort(),
                        openInspections = OpenInspections(),
                    )
                }
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme { HousekeepingTasksScreen(state) }
        }
        waitForIdle()
        click("hk-task-0")
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun startPauseCompleteAndInspect() =
        runComposeUiTest {
            execution.inspectionChecklist = false
            screen()
            onNodeWithTag("hk-task-detail").assertIsDisplayed()
            click("hk-task-start")
            click("hk-task-pause")
            click("hk-task-resume")
            click("hk-task-complete")
            click("hk-task-occupancy-occupied")
            onNodeWithTag("hk-task-guest-count").performTextInput("2")
            click("hk-task-complete-submit")
            assertEquals(listOf("start", "pause", "resume", "complete"), execution.calls)
            assertEquals(2, execution.lastCompletion?.foundGuestCount)
            click("hk-inspection-start")
            onNodeWithTag("hk-inspection-approve").assertIsDisplayed()
            click("hk-inspection-reject")
            assertEquals("REJECTED", execution.current.status)
        }

    @Test
    fun refuseByDoNotDisturbThenRetry() =
        runComposeUiTest {
            screen()
            click("hk-task-refuse")
            click("hk-task-refuse-dnd")
            click("hk-task-retry")
            assertEquals(listOf("refuse:DO_NOT_DISTURB", "retry"), execution.calls)
        }

    @Test
    fun receptionistSeesNoAction() =
        runComposeUiTest {
            screen(GOVERNESS)
            onNodeWithTag("hk-task-detail").assertIsDisplayed()
            onNodeWithTag("hk-task-start").assertDoesNotExist()
        }
}
