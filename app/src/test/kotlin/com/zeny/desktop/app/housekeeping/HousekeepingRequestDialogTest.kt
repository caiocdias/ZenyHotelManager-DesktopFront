package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** "Nova tarefa avulsa" na aba "Tarefas": o botão, o aviso, o formulário, o envio, a recusa e o cancelamento. */
@OptIn(ExperimentalTestApi::class)
class HousekeepingRequestDialogTest {
    private val source = FakeHousekeepingTasksSource()

    private fun ComposeUiTest.screen(permissions: Set<String> = GOVERNESS + TASKS_REQUEST) {
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { HousekeepingTasksState(source, scope, permissions) }
            val form = remember { HousekeepingRequestFormState(source, scope, permissions, state::add, state::refresh) }
            DisposableEffect(state) {
                onDispose {
                    form.close()
                    state.close()
                }
            }
            ZenyTheme { HousekeepingTasksScreen(state, form) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun requestFromTheTabAppearsInTheList() =
        runComposeUiTest {
            source.pages[day(27) to null] = Page(listOf(hkTask(TASK_A, status = "DONE")), null)
            screen()
            onNodeWithTag("hk-request").assertTextContains("Nova tarefa avulsa")
            onNodeWithTag("hk-request-unavailable").assertDoesNotExist()

            click("hk-request")
            onNodeWithTag("hk-request-submit").assertIsNotEnabled()
            onNodeWithTag("hk-request-type").assertExists()
            onNodeWithTag("hk-request-room").assertExists()
            onNodeWithTag("hk-request-area").assertExists()
            onNodeWithText("Não escreva dado do hóspede (nome, documento, contato).").assertExists()
            click("hk-request-type-0")
            click("hk-request-room-0")
            onNodeWithTag("hk-request-notes").performTextInput("Toalhas extras")
            waitForIdle()
            click("hk-request-submit")

            onNodeWithTag("hk-request-submit").assertDoesNotExist()
            val sent = source.requests.single()
            assertEquals(ROOM_101, sent.roomId)
            assertNull(sent.areaId)
            assertEquals("Toalhas extras", sent.notes)
            onNodeWithTag("hk-task-0").assertTextContains("Pendente", substring = true)
            onNodeWithTag("hk-task-1").assertTextContains("Concluída", substring = true)
        }

    @Test
    fun refusalStaysInTheFormAndCancelCloses() =
        runComposeUiTest {
            source.requestFailure =
                ApiError.Problem(409, "HOUSEKEEPING_TASK_ALREADY_EXISTS", "detalhe do servidor", emptyList())
            screen()
            click("hk-request")
            click("hk-request-type-0")
            click("hk-request-area-0")
            click("hk-request-submit")

            onNodeWithTag("hk-request-error")
                .assertTextContains("Já existe uma tarefa igual para este local e esta data.")
            assertEquals(LOBBY, source.requests.single().areaId)
            click("hk-request-cancel")
            onNodeWithTag("hk-request-submit").assertDoesNotExist()
        }

    @Test
    fun withoutTheCleaningTypesReadTheTabShowsTheNotice() =
        runComposeUiTest {
            screen(setOf(TASKS_READ, TASKS_REQUEST, REGISTRY_READ, STATUS_READ))

            onNodeWithTag("hk-request").assertDoesNotExist()
            onNodeWithTag("hk-request-unavailable")
                .assertTextContains("Para pedir uma tarefa avulsa, o seu perfil precisa ler os tipos de limpeza.")
        }

    @Test
    fun theButtonFollowsTheWindowOfDates() =
        runComposeUiTest {
            screen()
            onNodeWithTag("hk-request").assertExists()

            click("hk-tasks-previous")
            onNodeWithTag("hk-request").assertDoesNotExist()
            click("hk-tasks-next")
            click("hk-tasks-next")
            onNodeWithTag("hk-request").assertExists()
        }

    @Test
    fun businessDateFailureShowsTheErrorAndTheTabRefreshBringsTheButton() =
        runComposeUiTest {
            source.businessDayFailure = ApiError.Network(IOException("fora"))
            screen()
            onNodeWithTag("hk-request").assertDoesNotExist()
            onNodeWithTag("hk-request-date-error")
                .assertTextContains("Não foi possível ler a data operacional para a tarefa avulsa.")

            // "Tentar de novo" do aviso relê a data.
            click("hk-request-date-retry")
            onNodeWithTag("hk-request").assertDoesNotExist()

            // A falha passou: "Atualizar" da aba relê a data e o botão aparece.
            source.businessDayFailure = null
            click("hk-tasks-refresh")
            onNodeWithTag("hk-request-date-error").assertDoesNotExist()
            onNodeWithTag("hk-request").assertTextContains("Nova tarefa avulsa")
        }
}
