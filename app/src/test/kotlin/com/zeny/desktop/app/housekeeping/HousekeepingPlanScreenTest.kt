package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.NotNotified
import com.zeny.desktop.core.facade.PlanItem
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals

/** A tela da aba "Plano do dia": as seções, o seletor de camareira, as ações, a publicação e os avisos. */
@OptIn(ExperimentalTestApi::class)
class HousekeepingPlanScreenTest {
    private val source = FakeHousekeepingTasksSource()

    private fun ComposeUiTest.screen(permissions: Set<String> = PLANNER) {
        setContent {
            val scope = rememberCoroutineScope()
            val tasks = remember { HousekeepingTasksState(source, scope, permissions) }
            val plan = remember { HousekeepingPlanState(source, scope, permissions) { tasks.date } }
            DisposableEffect(tasks, plan) {
                onDispose {
                    plan.close()
                    tasks.close()
                }
            }
            ZenyTheme { HousekeepingPlanScreen(plan, tasks) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun planned() {
        source.pages[day(27) to null] =
            Page(
                listOf(hkTask(TASK_A), hkTask(TASK_B, arrival = true), hkTask(TASK_C, room = null, area = LOBBY)),
                null,
            )
        source.schedules[day(27)] = listOf(shift(HOUSEKEEPER, BIA), shift(HOUSEKEEPER_2, CAU))
        source.plans[day(27)] = hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1)), listOf(TASK_B))
    }

    @Test
    fun missingPlanShowsSuggest() =
        runComposeUiTest {
            source.pages[day(27) to null] = Page(listOf(hkTask(TASK_A)), null)
            source.schedules[day(27)] = listOf(shift(HOUSEKEEPER, BIA))
            screen()

            onNodeWithTag("hk-plan-empty").assertTextContains("Sem plano para esta data.")
            onNodeWithTag("hk-plan-suggest").assertTextContains("Sugerir")
            onNodeWithTag("hk-plan-publish").assertDoesNotExist()
            onNodeWithTag("hk-tasks-date").assertTextContains("27/11/2026")

            click("hk-plan-suggest")
            assertEquals(listOf("suggest 2026-11-27 v=null"), source.writes)
            onNodeWithTag("hk-plan-empty").assertDoesNotExist()
            onNodeWithTag("hk-plan-housekeeper-0").assertTextContains(BIA, substring = true)
        }

    @Test
    fun sectionsMoveIncludeRemoveAndPublish() =
        runComposeUiTest {
            planned()
            source.notified = 1
            source.notNotified = listOf(NotNotified(HOUSEKEEPER, "NO_USER"))
            screen()

            onNodeWithTag("hk-plan-status").assertTextContains("Rascunho")
            onNodeWithTag("hk-plan-housekeeper-0").assertTextContains(BIA, substring = true)
            onNodeWithTag("hk-plan-housekeeper-1").assertTextContains(CAU, substring = true)
            onNodeWithTag("hk-plan-task-0-0").assertTextContains("UH 101", substring = true)
            onNodeWithTag("hk-plan-task-0-0").assertTextContains("Pendente", substring = true)
            onNodeWithTag("hk-plan-unassigned-0").assertTextContains("Chegada prevista", substring = true)
            onNodeWithTag("hk-plan-outside-0").assertTextContains("Lobby", substring = true)

            click("hk-plan-move-0")
            onNodeWithTag("hk-plan-selector").assertTextContains("Mover para", substring = true)
            onNodeWithTag("hk-plan-target-1").assertTextContains(CAU)
            click("hk-plan-target-1")
            assertEquals(
                "adjust 2026-11-27 v=1 Move(taskId=$TASK_A, employeeId=$HOUSEKEEPER_2, position=1)",
                source.writes.last(),
            )
            onNodeWithTag("hk-plan-selector").assertDoesNotExist()
            onNodeWithTag("hk-plan-task-1-0").assertTextContains("UH 101", substring = true)

            click("hk-plan-include-0")
            assertEquals(
                "adjust 2026-11-27 v=2 Move(taskId=$TASK_C, employeeId=null, position=2)",
                source.writes.last(),
            )
            onNodeWithTag("hk-plan-unassigned-1").assertTextContains("Lobby", substring = true)

            click("hk-plan-remove-1")
            assertEquals("adjust 2026-11-27 v=3 Remove(taskId=$TASK_B)", source.writes.last())

            click("hk-plan-publish")
            assertEquals("publish 2026-11-27 v=4", source.writes.last())
            onNodeWithTag("hk-plan-publication").assertTextContains("1 camareira avisada", substring = true)
            onNodeWithTag("hk-plan-publication").assertTextContains("$BIA: Sem usuário no sistema", substring = true)
            onNodeWithTag("hk-plan-status").assertTextContains("Publicado")
            onNodeWithTag("hk-plan-task-1-0").assertTextContains("Atribuída", substring = true)
        }

    @Test
    fun selectorShowsTheHousekeeperRefusal() =
        runComposeUiTest {
            planned()
            source.writeFailure = ApiError.Problem(422, "ASSIGNMENT_EMPLOYEE_NOT_SCHEDULED", "detalhe", emptyList())
            screen()

            click("hk-plan-move-0")
            click("hk-plan-target-1")
            onNodeWithTag("hk-plan-selector")
                .assertTextContains("Só recebe tarefa quem está na escala do dia.", substring = true)
            onNodeWithTag("hk-plan-notice").assertDoesNotExist()
            click("hk-plan-target-cancel")
            onNodeWithTag("hk-plan-selector").assertDoesNotExist()
        }

    @Test
    fun withoutScheduleTheSelectorIsEmpty() =
        runComposeUiTest {
            planned()
            screen(PLANNER - EMPLOYEES_READ)

            onNodeWithTag("hk-plan-schedule-notice").assertTextContains("Sem acesso à escala da data.")
            click("hk-plan-move-0")
            onNodeWithTag("hk-plan-target-0").assertDoesNotExist()
            onNodeWithTag("hk-plan-target-none").assertTextContains("Sem camareira")
            onNodeWithTag("hk-plan-selector").assertTextContains("Sem acesso à escala da data.", substring = true)
        }

    @Test
    fun staleNoticeErrorAndRefresh() =
        runComposeUiTest {
            planned()
            screen()
            source.plans[day(27)] = hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER_2, 1)), version = 2)

            click("hk-plan-publish")
            onNodeWithTag("hk-plan-notice").assertTextContains(HousekeepingText.STALE_PLAN)
            onNodeWithTag("hk-plan-task-1-0").assertTextContains("UH 101", substring = true)

            source.planFailure = ApiError.Network(IllegalStateException("rede"))
            click("hk-plan-refresh")
            onNodeWithTag("hk-plan-error").assertExists()
            source.planFailure = null
            click("hk-plan-retry")
            onNodeWithTag("hk-plan-error").assertDoesNotExist()
        }

    @Test
    fun writeButtonsAreDisabledInFlight() =
        runComposeUiTest {
            planned()
            val held = CompletableDeferred<Unit>()
            source.heldWrites += held
            screen()

            click("hk-plan-suggest")
            onNodeWithTag("hk-plan-suggest").assertIsNotEnabled()
            onNodeWithTag("hk-plan-publish").assertIsNotEnabled()
            onNodeWithTag("hk-plan-move-0").assertIsNotEnabled()
            onNodeWithTag("hk-plan-remove-0").assertIsNotEnabled()
            onNodeWithTag("hk-plan-include-0").assertIsNotEnabled()
            held.complete(Unit)
            waitForIdle()
            onNodeWithTag("hk-plan-suggest").assertIsEnabled()
        }

    @Test
    fun unavailableTaskOnlyRemoves() =
        runComposeUiTest {
            source.pages[day(27) to null] = Page(emptyList(), null)
            source.taskFailure = ApiError.Problem(404, "HOUSEKEEPING_TASK_NOT_FOUND", "detalhe", emptyList())
            source.plans[day(27)] = hkPlan(unassigned = listOf(TASK_B))
            screen()

            onNodeWithTag("hk-plan-unassigned-0").assertTextContains("Tarefa indisponível", substring = true)
            onNodeWithTag("hk-plan-move-0").assertDoesNotExist()
            onNodeWithTag("hk-plan-remove-0").assertExists()
        }

    @Test
    fun theDateFollowsTheTasksTab() =
        runComposeUiTest {
            planned()
            source.plans[day(28)] = hkPlan(status = "PUBLISHED", date = day(28))
            screen()

            click("hk-tasks-next")
            onNodeWithTag("hk-tasks-date").assertTextContains("28/11/2026")
            onNodeWithTag("hk-plan-status").assertTextContains("Publicado")
            assertEquals(listOf(day(27), day(28)), source.planReads)
        }
}
