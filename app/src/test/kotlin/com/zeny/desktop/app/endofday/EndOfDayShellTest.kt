package com.zeny.desktop.app.endofday

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.AppController
import com.zeny.desktop.app.AppRoot
import com.zeny.desktop.app.AreaContent
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.app.shell.Area
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.HotelInfo
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.facade.ProbeResult
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** A área "Fechamento do dia" ligada à casca: as permissões, a porta, a sessão ativa e o fim dos estados. */
@OptIn(ExperimentalTestApi::class)
class EndOfDayShellTest {
    private class Settings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "device-1"
    }

    private class Fake(
        private val permissions: Set<String>,
        private val endOfDay: EndOfDaySource?,
        loggedIn: Boolean = false,
    ) : ServerConnection {
        override val state =
            MutableStateFlow(if (loggedIn) SessionState.Active(ME_ID, "s-1", false) else SessionState.LoggedOut)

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

        var businessDate = BusinessDate(LocalDate.of(2026, 11, 27))

        override suspend fun businessDate(): BusinessDate = businessDate

        override suspend fun grant(
            required: ApiError.ApprovalRequired,
            input: ApprovalInput,
        ): String = error("não usado")

        override fun endOfDaySource(): EndOfDaySource? = endOfDay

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
        onNodeWithText(EndOfDayText.AREA).performClick()
        waitForIdle()
    }

    @Test
    fun endOfDayAreaFollowsItsPermissions() {
        val source = FakeEndOfDaySource()
        shell(Fake(setOf("rooms.status.read"), source)) {
            onNodeWithText(EndOfDayText.AREA).assertDoesNotExist()
            assertEquals(0, source.pendingRequests, "leu sem a permissão")
        }

        shell(Fake(setOf(PENDING_READ, RUNS_READ), source)) {
            assertEquals(0, source.pendingRequests, "leu antes de a área abrir")
            openArea()

            onNodeWithTag("eod-tab-pending").assertIsSelected()
            onNodeWithTag("eod-tab-runs").assertExists()
            assertEquals(1, source.pendingRequests)
            onNodeWithTag("eod-pending-folio-0").assertExists()
            onNodeWithTag("eod-tab-runs").performClick()
            waitForIdle()
            onNodeWithTag("eod-tab-runs").assertIsSelected()
            onNodeWithTag("eod-pending-folio-0").assertDoesNotExist()
        }
    }

    @Test
    fun withOnePermissionOnlyItsTab() {
        val pendingOnly = FakeEndOfDaySource()
        shell(Fake(setOf(PENDING_READ), pendingOnly)) {
            openArea()

            onNodeWithTag("eod-tab-pending").assertIsSelected()
            onNodeWithTag("eod-tab-runs").assertDoesNotExist()
            onNodeWithTag("eod-pending-folio-0").assertExists()
        }

        val runsOnly = FakeEndOfDaySource()
        shell(Fake(setOf(RUNS_READ), runsOnly)) {
            openArea()

            onNodeWithTag("eod-tab-runs").assertIsSelected()
            onNodeWithTag("eod-tab-pending").assertDoesNotExist()
            assertEquals(0, runsOnly.pendingRequests, "leu as pendências sem reporting.pending.read")
        }
    }

    @Test
    fun withoutThePortShowsUnavailable() {
        shell(Fake(setOf(PENDING_READ), null)) {
            openArea()

            onNodeWithText(EndOfDayText.UNAVAILABLE).assertExists()
        }
    }

    @Test
    fun otherActiveSessionDrawsNothing() =
        runComposeUiTest {
            val source = FakeEndOfDaySource()
            val fake = Fake(MANAGER, source, loggedIn = true)
            setContent { ZenyTheme { AreaContent(Area.END_OF_DAY, fake, "outra-sessao", MANAGER) } }
            waitForIdle()

            onNodeWithTag("eod-tab-pending").assertDoesNotExist()
            onNodeWithText(EndOfDayText.UNAVAILABLE).assertDoesNotExist()
            assertEquals(0, source.pendingRequests, "leu com o conjunto de outra sessão")
        }

    @Test
    fun leavingTheAreaClosesTheStates() =
        runComposeUiTest {
            val source = FakeEndOfDaySource().apply { hold = CompletableDeferred() }
            val fake = Fake(MANAGER, source, loggedIn = true)
            var area by mutableStateOf(Area.END_OF_DAY)
            setContent {
                ZenyTheme { AreaContent(area, fake, "s-1", MANAGER, user = SessionUser(ME_ID, "Ana Souza")) }
            }
            waitForIdle()
            assertEquals(1, source.pendingRequests)

            area = Area.SCHEDULE
            waitForIdle()

            assertEquals(1, source.cancelledReads, "a leitura em voo não foi cancelada ao sair da área")
        }

    /** Depois de fechar o dia na aba "Execuções", voltar à aba "Pendências" relê as pendências (uma vez por volta). */
    @Test
    fun pendingRereadsWhenTheTabIsShownAgain() =
        runComposeUiTest {
            val source = FakeEndOfDaySource()
            val fake = Fake(MANAGER, source, loggedIn = true)
            setContent {
                ZenyTheme { AreaContent(Area.END_OF_DAY, fake, "s-1", MANAGER, user = SessionUser(ME_ID, "Ana Souza")) }
            }
            waitForIdle()
            assertEquals(1, source.pendingRequests, "a aba leu mais de uma vez ao abrir")

            onNodeWithTag("eod-tab-runs").performClick()
            waitForIdle()
            assertEquals(1, source.pendingRequests, "sair da aba releu as pendências")
            source.pending = NOTHING_PENDING
            onNodeWithTag("eod-tab-pending").performClick()
            waitForIdle()

            assertEquals(2, source.pendingRequests, "voltar à aba não releu as pendências")
            onNodeWithTag("eod-pending-empty-folios").assertExists()
        }

    @Test
    fun goToCashierOpensTheAccountsArea() {
        val source = FakeEndOfDaySource()
        shell(Fake(setOf(PENDING_READ, CASHIER_OPERATE), source)) {
            openArea()

            onNodeWithTag("eod-open-cashier-0").performClick()
            waitForIdle()

            onNodeWithText("Caixa indisponível nesta conexão.").assertExists()
        }
    }

    @Test
    fun completedRunAdvancesTheTopDate() {
        val source = FakeEndOfDaySource()
        val fake = Fake(setOf(PENDING_READ, RUNS_READ, "rooms.status.read"), source)
        shell(fake) {
            onNodeWithText("Data operacional: 27/11/2026").assertExists()

            fake.businessDate = BusinessDate(LocalDate.of(2026, 11, 28))
            source.runsById[RUN_ID] = eodRun(date = day(27), status = "COMPLETED", version = 12)
            source.emit(runEvent(version = 12))
            waitForIdle()
            onNodeWithText("Data operacional: 28/11/2026").assertExists()

            openArea()
            onNodeWithTag("eod-tab-runs").performClick()
            waitForIdle()
            fake.businessDate = BusinessDate(LocalDate.of(2026, 11, 29))
            source.emit(runEvent(version = 13))
            waitForIdle()

            onNodeWithText("Data operacional: 29/11/2026").assertExists()
            onNodeWithTag("eod-run-0").assertExists()
        }
    }
}
