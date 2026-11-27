package com.zeny.desktop.app.rooms

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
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
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val WRONG_PIN = "0000"
private const val RIGHT_PIN = "1234"
private val AREA = setOf("rooms.status.read", "rooms.outoforder.read")

/**
 * Ataques do testador de etapa (M6 E02) à aprovação real da casca nos bloqueios: cancelar o diálogo e errar o PIN
 * não executam a escrita de novo.
 */
@OptIn(ExperimentalTestApi::class)
class OutOfOrderShellAtaqueTest {
    private class Settings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "device-1"
    }

    /** A conexão de mentira: o PIN [WRONG_PIN] é recusado pelo servidor; o outro dá o token. */
    private class Connection(
        private val rooms: RoomsSource,
    ) : ServerConnection {
        val grants = mutableListOf<ApprovalInput>()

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

        override suspend fun me(): Me = Me("u-1", "ana", "Ana Souza", AREA)

        override suspend fun hotel(): HotelInfo = HotelInfo("Hotel Mar Azul", configured = true)

        override suspend fun businessDate(): BusinessDate = BusinessDate(LocalDate.of(2026, 11, 12))

        override suspend fun grant(
            required: ApiError.ApprovalRequired,
            input: ApprovalInput,
        ): String {
            grants += input
            val refused = ApiError.Problem(401, "APPROVAL_CREDENTIALS_INVALID", null, emptyList())
            if (input.approverPin == WRONG_PIN) throw refused
            return "token-1"
        }

        override fun roomsSource(): RoomsSource = rooms

        override fun close() = Unit
    }

    private fun shell(
        connection: Connection,
        after: ComposeUiTest.() -> Unit,
    ) = runComposeUiTest {
        setContent {
            val scope = rememberCoroutineScope()
            val controller =
                remember { AppController(Settings(), { connection }, { ProbeResult.Ok("1.0") }, scope) }
            ZenyTheme { AppRoot(controller, false) }
        }
        onNodeWithTag("login-user").performTextInput("ana")
        onNodeWithTag("login-password").performTextInput("segredo-123")
        onNodeWithText("Entrar").performClick()
        waitForIdle()
        after()
    }

    private fun source(): FakeRoomsSource =
        FakeRoomsSource().apply {
            put(roomStatus(roomId(1), "101"))
            blocks += blockPeriod(1, roomId(1))
            blockRequiresApproval =
                ApiError.ApprovalRequired("rooms.out-of-order.release", "rooms.outoforder.manage", "room", null, null)
        }

    private fun ComposeUiTest.openBlocksAndAskToRelease(rooms: FakeRoomsSource) {
        onNodeWithText("Governança").performClick()
        waitForIdle()
        rooms.emit(RealtimeEvent.Ready)
        waitForIdle()
        onNodeWithTag("housekeeping-tab-blocks").performClick()
        waitForIdle()
        onNodeWithTag("block-release-0").performClick()
        waitForIdle()
        onNodeWithTag("block-release-confirm").performClick()
        waitForIdle()
        onNodeWithText("Aprovação de superior").assertExists()
    }

    private fun ComposeUiTest.answer(pin: String) {
        onNodeWithTag("approval-login").performTextInput("joana.gerente")
        onNodeWithTag("approval-pin").performTextInput(pin)
        onNodeWithTag("approval-reason").performTextInput("Vazamento resolvido")
        onNodeWithTag("approval-confirm").performClick()
        waitForIdle()
    }

    @Test
    fun cancellingTheShellDialogSendsNothingAndKeepsTheLine() {
        val rooms = source()
        val connection = Connection(rooms)
        shell(connection) {
            openBlocksAndAskToRelease(rooms)
            onNodeWithText("Cancelar").performClick()
            waitForIdle()

            onNodeWithText("Aprovação de superior").assertDoesNotExist()
            assertEquals(listOf<String?>(null), rooms.blockRuns.map { it.token }, "executou de novo sem aprovação")
            assertTrue(connection.grants.isEmpty())
            onNodeWithTag("block-row-0").assert(hasText("Em vigor"))
            onNodeWithTag("block-release-0").assertExists()
            onNodeWithTag("blocks-message").assertDoesNotExist()
        }
    }

    @Test
    fun wrongPinShowsTheDialogMessageWithoutASecondRun() {
        val rooms = source()
        val connection = Connection(rooms)
        shell(connection) {
            openBlocksAndAskToRelease(rooms)
            answer(WRONG_PIN)

            onNodeWithTag("approval-message").assert(hasText("Login ou senha do aprovador incorretos."))
            assertEquals(listOf<String?>(null), rooms.blockRuns.map { it.token }, "repetiu com o PIN recusado")
            assertEquals(1, connection.grants.size)
            onNodeWithText(WRONG_PIN).assertDoesNotExist()

            // O PIN certo, no mesmo diálogo, faz a única repetição, com o token.
            onNodeWithTag("approval-pin").performTextInput(RIGHT_PIN)
            onNodeWithTag("approval-confirm").performClick()
            waitForIdle()
            assertEquals(listOf(null, "token-1"), rooms.blockRuns.map { it.token })
            onNodeWithTag("block-row-0").assert(hasText("Liberado em 12/11/2026"))
        }
    }
}
