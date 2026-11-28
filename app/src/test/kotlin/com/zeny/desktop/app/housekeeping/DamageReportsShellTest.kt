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

private const val DAMAGES_ME_ID = "0190f000-0000-7000-8000-0000000000a1"
private const val DAMAGES_AREA = "Governança"

/** A aba "Danos" ligada à casca: a permissão da aba e a porta. */
@OptIn(ExperimentalTestApi::class)
class DamageReportsShellTest {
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
            state.value = SessionState.Active(DAMAGES_ME_ID, "s-1", false)
        }

        override suspend fun changePassword(
            current: String,
            new: String,
        ) = error("não usado")

        override suspend fun retryPasswordChangeRefresh() = Unit

        override suspend fun logout() {
            state.value = SessionState.LoggedOut
        }

        override suspend fun me(): Me = Me(DAMAGES_ME_ID, "ana", "Ana Souza", permissions)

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
        onNodeWithText(DAMAGES_AREA).performClick()
        waitForIdle()
    }

    @Test
    fun damagesTabFollowsThePermissions() {
        // Quem gere os danos e registra (a Recepção do servidor): a aba, com o registro e a lista.
        val reception = FakeOccurrencesSource()
        reception.damagePages[null] = Page(listOf(dmReport()), null)
        shell(Fake(setOf(TASKS_READ, OCCURRENCES_REPORT, DAMAGES_MANAGE, STATUS_READ), reception)) {
            assertTrue(reception.damageListRequests.isEmpty(), "leu antes de a área abrir")
            openArea()

            onNodeWithTag("hk-tab-tasks").assertIsSelected()
            onNodeWithTag("hk-tab-damages").performClick()
            waitForIdle()
            onNodeWithTag("hk-tab-damages").assertIsSelected()
            onNodeWithTag("dm-item-0").assertTextContains("Registrado", substring = true)
            onNodeWithTag("dm-register").assertExists()
        }

        // Só gerir: a aba, sem o registro.
        val manager = FakeOccurrencesSource()
        shell(Fake(setOf(TASKS_READ, DAMAGES_MANAGE), manager)) {
            openArea()
            onNodeWithTag("hk-tab-damages").performClick()
            waitForIdle()
            onNodeWithTag("dm-empty").assertExists()
            onNodeWithTag("dm-register").assertDoesNotExist()
        }

        // Só registrar (a Governanta nos danos): a aba, com o registro.
        val governess = FakeOccurrencesSource()
        shell(Fake(setOf(TASKS_READ, OCCURRENCES_REPORT), governess)) {
            openArea()
            onNodeWithTag("hk-tab-damages").performClick()
            waitForIdle()
            onNodeWithTag("dm-register").assertExists()
        }

        // Só gerir os achados: a aba "Achados", sem a dos danos nem a leitura deles.
        val lostFoundOnly = FakeOccurrencesSource()
        shell(Fake(setOf(TASKS_READ, LOSTFOUND_MANAGE), lostFoundOnly)) {
            openArea()
            onNodeWithTag("hk-tab-lostfound").assertExists()
            onNodeWithTag("hk-tab-damages").assertDoesNotExist()
            assertEquals(emptyList(), lostFoundOnly.damageListRequests)
        }

        // Sem a porta na conexão: nem a aba.
        shell(Fake(setOf(TASKS_READ, DAMAGES_MANAGE), null)) {
            openArea()
            onNodeWithTag("hk-tab-damages").assertDoesNotExist()
        }
    }
}
