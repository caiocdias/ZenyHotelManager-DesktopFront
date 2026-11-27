package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.AppController
import com.zeny.desktop.app.AppRoot
import com.zeny.desktop.app.rooms.FakeRoomsSource
import com.zeny.desktop.app.rooms.RoomsSource
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.HotelInfo
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.facade.ProbeResult
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

private const val ME_ID = "0190f000-0000-7000-8000-0000000000a1"
private const val AREA_LABEL = "Governança"

/** A área Governança ligada à casca com as tarefas: a permissão de cada aba, a porta, a sessão e o fim do estado. */
@OptIn(ExperimentalTestApi::class)
class HousekeepingTasksShellTest {
    private class Settings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "device-1"
    }

    private class Fake(
        private val permissions: Set<String>,
        private val tasks: HousekeepingTasksSource?,
        private val rooms: RoomsSource? = null,
    ) : ServerConnection {
        override val state = MutableStateFlow<SessionState>(SessionState.LoggedOut)

        override suspend fun login(
            login: String,
            password: String,
        ) {
            state.value = SessionState.Active(ME_ID, "s-1", false)
        }

        override suspend fun changePassword(
            current: String,
            new: String,
        ) = error("não usado")

        override suspend fun retryPasswordChangeRefresh() = Unit

        override suspend fun logout() {
            state.value = SessionState.LoggedOut
        }

        override suspend fun me(): Me = Me(ME_ID, "ana", "Ana Souza", permissions)

        override suspend fun hotel(): HotelInfo = HotelInfo("Hotel Mar Azul", configured = true)

        override suspend fun businessDate(): BusinessDate = day(27)

        override suspend fun grant(
            required: ApiError.ApprovalRequired,
            input: ApprovalInput,
        ): String = error("não usado")

        override fun roomsSource(): RoomsSource? = rooms

        override fun housekeepingTasksSource(): HousekeepingTasksSource? = tasks

        override fun close() = Unit
    }

    private fun shell(
        fake: Fake,
        after: ComposeUiTest.() -> Unit,
    ) = runComposeUiTest {
        setContent {
            val scope = rememberCoroutineScope()
            val controller = remember { AppController(Settings(), { fake }, { ProbeResult.Ok("1.0") }, scope) }
            ZenyTheme { AppRoot(controller, devMode = false) }
        }
        onNodeWithTag("login-user").performTextInput("ana")
        onNodeWithTag("login-password").performTextInput("segredo-123")
        onNodeWithText("Entrar").performClick()
        waitForIdle()
        after()
    }

    private fun ComposeUiTest.openArea() {
        onNodeWithText(AREA_LABEL).performClick()
        waitForIdle()
    }

    @Test
    fun housekeepingAreaFollowsTasksRead() {
        // A Camareira (só a execução das tarefas dela) não vê a área.
        val attendant = FakeHousekeepingTasksSource()
        shell(Fake(setOf("housekeeping.tasks.execute", "checklists.executions.read"), attendant)) {
            onNodeWithText(AREA_LABEL).assertDoesNotExist()
            assertEquals(0, attendant.subscriptions)
            assertEquals(0, attendant.listRequests.size)
        }

        // Só com a leitura das tarefas: a área abre em "Tarefas", sem as abas do mapa e sem ler o mapa.
        val tasks = FakeHousekeepingTasksSource()
        tasks.pages[day(27) to null] = Page(listOf(hkTask(TASK_A)), null)
        val rooms = FakeRoomsSource()
        shell(Fake(setOf(TASKS_READ), tasks, rooms)) {
            assertEquals(0, tasks.listRequests.size, "leu antes de a área abrir")
            openArea()

            onNodeWithTag("hk-tab-tasks").assertIsSelected()
            onNodeWithTag("housekeeping-tab-map").assertDoesNotExist()
            onNodeWithTag("housekeeping-tab-discrepancies").assertDoesNotExist()
            onNodeWithTag("housekeeping-tab-blocks").assertDoesNotExist()
            onNodeWithTag("hk-task-0").assertTextContains("Pendente", substring = true)
            assertEquals(0, rooms.statusesCalls, "leu o mapa sem rooms.status.read")
            assertEquals(0, rooms.subscriptions, "assinou o mapa sem rooms.status.read")
            assertEquals(1, tasks.activeSubscriptions)

            // Sair da área fecha o estado: a assinatura cai.
            onNodeWithText("Sair").performClick()
            waitForIdle()
            assertEquals(0, tasks.activeSubscriptions)
        }
    }

    @Test
    fun withBothReadsTheMapComesFirstAndTasksIsATab() {
        val tasks = FakeHousekeepingTasksSource()
        tasks.pages[day(27) to null] = Page(listOf(hkTask(TASK_A, status = "DONE")), null)
        val rooms = FakeRoomsSource()
        shell(Fake(setOf(TASKS_READ, STATUS_READ), tasks, rooms)) {
            openArea()

            onNodeWithTag("housekeeping-tab-map").assertIsSelected()
            onNodeWithTag("housekeeping-tab-discrepancies").assertExists()
            onNodeWithTag("hk-tab-tasks").performClick()
            waitForIdle()
            onNodeWithTag("hk-tab-tasks").assertIsSelected()
            onNodeWithTag("hk-task-0").assertTextContains("Concluída", substring = true)
            onNodeWithTag("hk-task-0").assertTextContains("UH", substring = true)
        }

        // Só rooms.status.read: o mapa, sem a aba "Tarefas" e sem assinar o tópico das tarefas.
        val noTasks = FakeHousekeepingTasksSource()
        shell(Fake(setOf(STATUS_READ), noTasks, FakeRoomsSource())) {
            openArea()

            onNodeWithTag("housekeeping-tab-map").assertIsSelected()
            onNodeWithTag("hk-tab-tasks").assertDoesNotExist()
            assertEquals(0, noTasks.subscriptions)
        }
    }

    @Test
    fun withoutTheTasksPortOnlyTheMapTabs() {
        shell(Fake(setOf(TASKS_READ, STATUS_READ), null, FakeRoomsSource())) {
            openArea()

            onNodeWithTag("housekeeping-tab-map").assertIsSelected()
            onNodeWithTag("hk-tab-tasks").assertDoesNotExist()
        }
        shell(Fake(setOf(TASKS_READ), null, null)) {
            openArea()

            onNodeWithText("Mapa indisponível nesta conexão.").assertDoesNotExist()
            onNodeWithText(HousekeepingText.UNAVAILABLE).assertExists()
        }
    }

    @Test
    fun receptionistSeesListAndRequest() {
        // A Recepcionista do seed: lê e pede as tarefas e, pelo perfil de demo, lê os tipos de limpeza.
        val tasks = FakeHousekeepingTasksSource()
        tasks.pages[day(27) to null] = Page(listOf(hkTask(TASK_A)), null)
        shell(Fake(setOf(TASKS_READ, TASKS_REQUEST, CONFIG_READ), tasks)) {
            openArea()

            onNodeWithTag("hk-tab-tasks").assertIsSelected()
            onNodeWithTag("hk-task-0").assertTextContains("Pendente", substring = true)
            onNodeWithTag("hk-request").assertTextContains("Nova tarefa avulsa")
            onNodeWithTag("hk-request").performClick()
            waitForIdle()
            onNodeWithTag("hk-request-submit").assertExists()
            onNodeWithTag("hk-request-type-0").assertExists()
        }
    }
}
