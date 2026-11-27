package com.zeny.desktop.app.notifications

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.rememberSessionBell
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.HotelInfo
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Ataque do testador de etapa (M6 E05) ao sino da casca: a troca direta de uma sessão ativa para outra (sem passar
 * por `LoggedOut`), lacuna do ledger da Task 2.
 */
@OptIn(ExperimentalTestApi::class)
class NotificationsShellAtaqueTest {
    private class Connection(
        private val notifications: NotificationsSource,
    ) : ServerConnection {
        override val state = MutableStateFlow<SessionState>(SessionState.LoggedOut)

        override suspend fun login(
            login: String,
            password: String,
        ) = error("não usado")

        override suspend fun changePassword(
            current: String,
            new: String,
        ) = error("não usado")

        override suspend fun retryPasswordChangeRefresh() = Unit

        override suspend fun logout() {
            state.value = SessionState.LoggedOut
        }

        override suspend fun me(): Me = Me("u-1", "ana", "Ana Souza", emptySet())

        override suspend fun hotel(): HotelInfo = HotelInfo("Hotel Mar Azul", configured = true)

        override suspend fun businessDate(): BusinessDate = BusinessDate(LocalDate.of(2026, 11, 27))

        override suspend fun grant(
            required: ApiError.ApprovalRequired,
            input: ApprovalInput,
        ): String = error("não usado")

        override fun notificationsSource(): NotificationsSource = notifications

        override fun close() = Unit
    }

    @Test
    fun directSessionSwapStartsAFreshBellAndCancelsTheOldSubscription() =
        runComposeUiTest {
            val source = FakeNotificationsSource()
            source.server += notification(1)
            val connection = Connection(source)
            connection.state.value = SessionState.Active("u-ana", "s-1", false)
            val shellSession = mutableStateOf("s-1")
            setContent {
                val scope = rememberCoroutineScope()
                ZenyTheme { rememberSessionBell(connection, shellSession.value, scope)() }
            }
            waitForIdle()
            source.emit(RealtimeEvent.Ready)
            waitForIdle()
            onNodeWithTag("notifications-badge").assertTextEquals("1")
            assertEquals(1, source.activeSubscriptions)

            // Outra sessão ativa direto, com a casca já nela: estado novo, sem o contador da anterior.
            source.server.add(0, notification(2))
            source.server.add(0, notification(3))
            connection.state.value = SessionState.Active("u-bia", "s-2", false)
            shellSession.value = "s-2"
            waitForIdle()

            assertEquals(2, source.subscriptions, "a sessão nova assina de novo")
            assertEquals(1, source.activeSubscriptions, "a assinatura da sessão velha é cancelada")
            onNodeWithTag("notifications-bell").assertExists()
            onNodeWithTag("notifications-badge").assertDoesNotExist()

            source.emit(RealtimeEvent.Ready)
            waitForIdle()
            onNodeWithTag("notifications-badge").assertTextEquals("3")
        }
}
