package com.zeny.desktop.app.notifications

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
import com.zeny.desktop.app.rememberSessionBell
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.HotelInfo
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.facade.PreferenceChange
import com.zeny.desktop.core.facade.ProbeResult
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** O sino no topo da casca: para todo usuário autenticado (sem permissão), uma assinatura por sessão. */
@OptIn(ExperimentalTestApi::class)
class NotificationsShellTest {
    private class Settings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "device-1"
    }

    private class Fake(
        private val notifications: NotificationsSource?,
    ) : ServerConnection {
        private var sessions = 0
        override val state = MutableStateFlow<SessionState>(SessionState.LoggedOut)

        override suspend fun login(
            login: String,
            password: String,
        ) {
            sessions++
            state.value = SessionState.Active("u-$login", "s-$sessions", false)
        }

        override suspend fun changePassword(
            current: String,
            new: String,
        ) = error("não usado")

        override suspend fun retryPasswordChangeRefresh() = Unit

        override suspend fun logout() {
            state.value = SessionState.LoggedOut
        }

        // Nenhuma permissão: o sino não depende do `me`.
        override suspend fun me(): Me = Me("u-1", "ana", "Ana Souza", emptySet())

        override suspend fun hotel(): HotelInfo = HotelInfo("Hotel Mar Azul", configured = true)

        override suspend fun businessDate(): BusinessDate = BusinessDate(LocalDate.of(2026, 11, 27))

        override suspend fun grant(
            required: ApiError.ApprovalRequired,
            input: ApprovalInput,
        ): String = error("não usado")

        override fun notificationsSource(): NotificationsSource? = notifications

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
        login()
        after()
    }

    private fun ComposeUiTest.login() {
        onNodeWithTag("login-user").performTextInput("ana")
        onNodeWithTag("login-password").performTextInput("segredo-123")
        onNodeWithText("Entrar").performClick()
        waitForIdle()
    }

    @Test
    fun bellShowsTheCountAndOpensThePanel() {
        val source = FakeNotificationsSource()
        source.server += listOf(notification(3), notification(2), notification(1))
        shell(Fake(source)) {
            assertEquals(1, source.subscriptions)
            assertEquals(listOf(setOf("notifications")), source.subscribedTopics)
            source.emit(RealtimeEvent.Ready)
            waitForIdle()

            onNodeWithTag("notifications-badge").assertTextEquals("3")

            source.arrive(4)
            waitForIdle()
            onNodeWithTag("notifications-badge").assertTextEquals("4")

            onNodeWithTag("notifications-bell").performClick()
            waitForIdle()
            onNodeWithTag("notifications-panel").assertExists()
            onNodeWithTag("notification-row-0").assertExists()
        }
    }

    @Test
    fun withoutThePortThereIsNoBell() =
        shell(Fake(null)) {
            onNodeWithText("Sair").assertExists()
            onNodeWithTag("notifications-bell").assertDoesNotExist()
        }

    @Test
    fun logoutCancelsAndTheNextSessionSubscribesAgain() {
        val source = FakeNotificationsSource()
        source.server += notification(1)
        shell(Fake(source)) {
            source.emit(RealtimeEvent.Ready)
            waitForIdle()
            onNodeWithTag("notifications-badge").assertTextEquals("1")

            onNodeWithText("Sair").performClick()
            waitForIdle()
            assertEquals(0, source.activeSubscriptions, "a assinatura da sessão encerrada é cancelada")

            source.server.clear()
            login()
            assertEquals(2, source.subscriptions)
            assertEquals(1, source.activeSubscriptions)
            onNodeWithTag("notifications-badge").assertDoesNotExist()
            source.emit(RealtimeEvent.Ready)
            waitForIdle()
            onNodeWithTag("notifications-badge").assertDoesNotExist()
        }
    }

    @Test
    fun preferencesOpenFromThePanelAndSave() {
        val source = FakeNotificationsSource()
        source.preferences = CATALOG_PREFERENCES
        shell(Fake(source)) {
            onNodeWithTag("notifications-bell").performClick()
            waitForIdle()
            onNodeWithTag("notifications-preferences").performClick()
            waitForIdle()

            onNodeWithTag("notification-preferences-dialog").assertExists()
            onNodeWithTag("preference-mandatory-0").assertTextEquals("Obrigatório")
            onNodeWithTag("preference-push-2").performClick()
            onNodeWithTag("preferences-save").performClick()
            waitForIdle()

            assertEquals(
                listOf(listOf(PreferenceChange("notifications.task-assigned", inApp = true, push = true))),
                source.updateCalls,
            )
            onNodeWithTag("notification-preferences-dialog").assertDoesNotExist()
            onNodeWithTag("notifications-panel").assertExists()
        }
    }

    @Test
    fun bellOnlyWhileTheActiveSessionIsTheShells() =
        runComposeUiTest {
            val source = FakeNotificationsSource()
            source.server += notification(1)
            val fake = Fake(source)
            fake.state.value = SessionState.Active("u-ana", "s-1", false)
            setContent {
                val scope = rememberCoroutineScope()
                ZenyTheme { rememberSessionBell(fake, "s-1", scope)() }
            }
            waitForIdle()
            onNodeWithTag("notifications-bell").assertExists()
            assertEquals(1, source.activeSubscriptions)

            // A conexão já está noutra sessão e a casca ainda é a da anterior: nada da sessão velha aparece.
            fake.state.value = SessionState.Active("u-bia", "s-2", false)
            waitForIdle()
            onNodeWithTag("notifications-bell").assertDoesNotExist()
            assertEquals(0, source.activeSubscriptions, "a assinatura da casca velha é cancelada")

            fake.state.value = SessionState.LoggedOut
            waitForIdle()
            onNodeWithTag("notifications-bell").assertDoesNotExist()
            assertEquals(1, source.subscriptions, "fora da sessão da casca, nada assina")

            fake.state.value = SessionState.Active("u-ana", "s-1", false)
            waitForIdle()
            onNodeWithTag("notifications-bell").assertExists()
        }
}
