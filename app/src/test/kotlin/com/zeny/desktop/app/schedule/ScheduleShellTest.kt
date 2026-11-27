package com.zeny.desktop.app.schedule

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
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
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

/** A área "Escala" ligada à casca: aparece com a leitura da escala e, sem a porta na conexão, só avisa. */
@OptIn(ExperimentalTestApi::class)
class ScheduleShellTest {
    private class Settings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "device-1"
    }

    private class Fake(
        private val permissions: Set<String>,
        private val schedule: ScheduleSource?,
    ) : ServerConnection {
        override val state = MutableStateFlow<SessionState>(SessionState.LoggedOut)

        override suspend fun login(
            login: String,
            password: String,
        ) {
            state.value = SessionState.Active("u-1", "s-1", false)
        }

        override suspend fun changePassword(
            current: String,
            new: String,
        ) = error("não usado")

        override suspend fun retryPasswordChangeRefresh() = Unit

        override suspend fun logout() {
            state.value = SessionState.LoggedOut
        }

        override suspend fun me(): Me = Me("u-1", "ana", "Ana Souza", permissions)

        override suspend fun hotel(): HotelInfo = HotelInfo("Hotel Mar Azul", configured = true)

        override suspend fun businessDate(): BusinessDate = date(27)

        override suspend fun grant(
            required: ApiError.ApprovalRequired,
            input: ApprovalInput,
        ): String = error("não usado")

        override fun scheduleSource(): ScheduleSource? = schedule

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
    fun scheduleAreaFollowsTheScheduleRead() {
        val source = FakeScheduleSource()
        source.entries[date(27)] = listOf(scheduled(1, "Marta Lima"))

        shell(Fake(setOf("rooms.status.read", EMPLOYEES_READ), source)) {
            onNodeWithText("Escala").assertDoesNotExist()
            assertEquals(0, source.dayRequests, "leu sem a permissão")
        }

        shell(Fake(HOUSEKEEPER, source)) {
            assertEquals(0, source.dayRequests, "leu antes de a área abrir")
            onNodeWithText("Escala").performClick()
            waitForIdle()

            assertEquals(listOf(date(27)), source.scheduleRequests)
            onNodeWithTag("schedule-department-0").assertTextEquals("Governança")
            onNodeWithTag("schedule-person-0-0-0").assertTextEquals("Marta Lima")
        }
    }

    @Test
    fun withoutThePortTheAreaWarns() {
        shell(Fake(setOf(SCHEDULE_READ), null)) {
            onNodeWithText("Escala").performClick()
            waitForIdle()

            onNodeWithText("Escala indisponível nesta conexão.").assertExists()
        }
    }
}
