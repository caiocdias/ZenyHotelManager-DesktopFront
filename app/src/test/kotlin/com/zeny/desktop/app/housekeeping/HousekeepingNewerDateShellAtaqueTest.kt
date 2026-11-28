package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.AppController
import com.zeny.desktop.app.AppRoot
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

private const val GOVERNESS_ID = "0190f000-0000-7000-8000-0000000000a1"
private const val HOUSEKEEPING_AREA = "Governança"

/**
 * Ataque da M7 E18 à ligação da casca real com a governança (`onNewerBusinessDate = state::refreshBusinessDate`
 * no `AppRoot`): a Governanta sem `endofday.runs.read` vê a virada do dia no topo pela tarefa de data mais nova, sem
 * trocar de área.
 */
@OptIn(ExperimentalTestApi::class)
class HousekeepingNewerDateShellAtaqueTest {
    private class Settings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "device-1"
    }

    private class Fake(
        private val permissions: Set<String>,
        private val tasks: HousekeepingTasksSource,
    ) : ServerConnection {
        override val state = MutableStateFlow<SessionState>(SessionState.LoggedOut)

        var businessDate: BusinessDate = day(27)
        var businessDateReads = 0

        override suspend fun login(
            login: String,
            password: String,
        ) {
            state.value = SessionState.Active(GOVERNESS_ID, "s-1", false)
        }

        override suspend fun changePassword(
            current: String,
            new: String,
        ) = error("não usado")

        override suspend fun retryPasswordChangeRefresh() = Unit

        override suspend fun logout() {
            state.value = SessionState.LoggedOut
        }

        override suspend fun me(): Me = Me(GOVERNESS_ID, "ana", "Ana Souza", permissions)

        override suspend fun hotel(): HotelInfo = HotelInfo("Hotel Mar Azul", configured = true)

        override suspend fun businessDate(): BusinessDate {
            businessDateReads++
            return businessDate
        }

        override suspend fun grant(
            required: ApiError.ApprovalRequired,
            input: ApprovalInput,
        ): String = error("não usado")

        override fun housekeepingTasksSource(): HousekeepingTasksSource = tasks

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

    @Test
    fun newerTaskDateAdvancesTheTopDateWithoutLeavingTheArea() {
        val source = FakeHousekeepingTasksSource()
        source.pages[day(27) to null] = Page(listOf(hkTask(TASK_A)), null)
        val fake = Fake(GOVERNESS, source)
        shell(fake) {
            onNodeWithText(HOUSEKEEPING_AREA).performClick()
            waitForIdle()
            onNodeWithText("Data operacional: 27/11/2026").assertExists()
            val readsBefore = fake.businessDateReads

            // A virada sem o tópico do fechamento: o servidor já está no dia 28 e a tarefa nova chega pela governança.
            fake.businessDate = day(28)
            source.businessDate = day(28)
            source.pages[day(28) to null] = Page(listOf(hkTask(TASK_B, date = day(28))), null)
            source.byId[TASK_B] = hkTask(TASK_B, date = day(28), version = 1)
            source.emit(taskEvent(TASK_B, 1))
            waitForIdle()

            onNodeWithText("Data operacional: 28/11/2026").assertExists()
            onNodeWithText("Data operacional: 27/11/2026").assertDoesNotExist()
            assertEquals(readsBefore + 1, fake.businessDateReads, "a casca não releu a data uma vez")
        }
    }
}
