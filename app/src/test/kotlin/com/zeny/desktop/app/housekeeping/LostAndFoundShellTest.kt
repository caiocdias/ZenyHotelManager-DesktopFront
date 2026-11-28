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
import kotlin.test.assertTrue

private const val ME_ID = "0190f000-0000-7000-8000-0000000000a1"
private const val AREA_LABEL = "Governança"

/** A aba "Achados" ligada à casca: a permissão da aba, a porta e a regra da área (a da E09). */
@OptIn(ExperimentalTestApi::class)
class LostAndFoundShellTest {
    private class Settings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "device-1"
    }

    private class Fake(
        private val permissions: Set<String>,
        private val occurrences: OccurrencesSource?,
        private val tasks: HousekeepingTasksSource? = FakeHousekeepingTasksSource(),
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

        override fun housekeepingTasksSource(): HousekeepingTasksSource? = tasks

        override fun occurrencesSource(): OccurrencesSource? = occurrences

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
    fun lostAndFoundTabFollowsThePermissions() {
        // Quem registra e gere (a Governanta do servidor): a aba, com o registro e a lista.
        val governess = FakeOccurrencesSource()
        governess.pages[null to null] = Page(listOf(lfItem()), null)
        shell(Fake(setOf(TASKS_READ, OCCURRENCES_REPORT, LOSTFOUND_MANAGE, STATUS_READ), governess)) {
            assertTrue(governess.listRequests.isEmpty(), "leu antes de a área abrir")
            openArea()

            onNodeWithTag("hk-tab-tasks").assertIsSelected()
            onNodeWithTag("hk-tab-lostfound").performClick()
            waitForIdle()
            onNodeWithTag("hk-tab-lostfound").assertIsSelected()
            onNodeWithTag("lf-item-0").assertTextContains("Guardado", substring = true)
            onNodeWithTag("lf-register").assertExists()
        }

        // Só gerir: a aba, sem o registro.
        val manager = FakeOccurrencesSource()
        shell(Fake(setOf(TASKS_READ, LOSTFOUND_MANAGE), manager)) {
            openArea()
            onNodeWithTag("hk-tab-lostfound").performClick()
            waitForIdle()
            onNodeWithTag("lf-empty").assertExists()
            onNodeWithTag("lf-register").assertDoesNotExist()
        }

        // Sem nenhuma das duas: nem a aba nem a leitura.
        val none = FakeOccurrencesSource()
        shell(Fake(setOf(TASKS_READ), none)) {
            openArea()
            onNodeWithTag("hk-tab-tasks").assertIsSelected()
            onNodeWithTag("hk-tab-lostfound").assertDoesNotExist()
            assertEquals(emptyList(), none.listRequests)
        }

        // Sem a porta na conexão: nem a aba.
        shell(Fake(setOf(TASKS_READ, OCCURRENCES_REPORT), null)) {
            openArea()
            onNodeWithTag("hk-tab-lostfound").assertDoesNotExist()
        }
    }

    @Test
    fun theAreaKeepsTheE09Rule() {
        // A Camareira registra (OWN), mas não lê as UHs, as áreas nem as tarefas: não vê a área.
        val attendant = FakeOccurrencesSource()
        shell(Fake(setOf("housekeeping.tasks.execute", OCCURRENCES_REPORT), attendant)) {
            onNodeWithText(AREA_LABEL).assertDoesNotExist()
            assertEquals(emptyList(), attendant.listRequests)
        }

        // Só as ocorrências, sem rooms.status.read nem housekeeping.tasks.read: também não.
        val occurrencesOnly = FakeOccurrencesSource()
        shell(Fake(setOf(OCCURRENCES_REPORT, LOSTFOUND_MANAGE, REGISTRY_READ), occurrencesOnly)) {
            onNodeWithText(AREA_LABEL).assertDoesNotExist()
            assertEquals(emptyList(), occurrencesOnly.listRequests)
        }
    }
}
