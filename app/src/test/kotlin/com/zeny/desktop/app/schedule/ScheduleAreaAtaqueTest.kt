package com.zeny.desktop.app.schedule

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.AreaContent
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.app.shell.Area
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.HotelInfo
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Ataques à área "Escala" na casca (`AreaContent`) e na tela: o quadro vazio enquanto a sessão ativa não é a da
 * casca, a troca de sessão, e os textos fixos do vazio, do "Tentar de novo", das ausências e do turno da noite.
 */
@OptIn(ExperimentalTestApi::class)
class ScheduleAreaAtaqueTest {
    private val source = FakeScheduleSource()

    private class Conn(
        private val schedule: ScheduleSource?,
        session: SessionState,
    ) : ServerConnection {
        override val state = MutableStateFlow(session)

        override suspend fun login(
            login: String,
            password: String,
        ) = error("não usado")

        override suspend fun changePassword(
            current: String,
            new: String,
        ) = error("não usado")

        override suspend fun retryPasswordChangeRefresh() = Unit

        override suspend fun logout() = Unit

        override suspend fun me(): Me = error("não usado: a área não lê o me")

        override suspend fun hotel(): HotelInfo = error("não usado")

        override suspend fun businessDate(): BusinessDate = error("não usado")

        override suspend fun grant(
            required: ApiError.ApprovalRequired,
            input: ApprovalInput,
        ): String = error("não usado")

        override fun scheduleSource(): ScheduleSource? = schedule

        override fun close() = Unit
    }

    private fun active(session: String) = SessionState.Active("u-1", session, false)

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun boardStaysBlankWhileTheActiveSessionIsNotTheShells() =
        runComposeUiTest {
            source.entries[date(27)] = listOf(scheduled(1, "Marta Lima"))
            val conn = Conn(source, active("s-2"))
            setContent { ZenyTheme { AreaContent(Area.SCHEDULE, conn, "s-1", HOUSEKEEPER) } }
            waitForIdle()

            onNodeWithTag("schedule-date").assertDoesNotExist()
            onNodeWithTag("schedule-person-0-0-0").assertDoesNotExist()
            assertEquals(0, source.dayRequests, "leu com a sessão de outra casca")
            assertEquals(emptyList(), source.scheduleRequests)

            conn.state.value = active("s-1")
            waitForIdle()
            onNodeWithTag("schedule-person-0-0-0").assertTextEquals("Marta Lima")
            assertEquals(1, source.dayRequests)
        }

    @Test
    fun loggedOutOrNullShellSessionShowsNothingAndReadsNothing() =
        runComposeUiTest {
            val conn = Conn(source, SessionState.LoggedOut)
            var shellSession by mutableStateOf<String?>(null)
            setContent { ZenyTheme { AreaContent(Area.SCHEDULE, conn, shellSession, HOUSEKEEPER) } }
            waitForIdle()
            conn.state.value = active("s-1")
            waitForIdle()

            onNodeWithTag("schedule-date").assertDoesNotExist()
            assertEquals(0, source.dayRequests, "leu sem a sessão da casca")

            shellSession = "s-1"
            waitForIdle()
            onNodeWithTag("schedule-date").assertExists()
            assertEquals(1, source.dayRequests)
        }

    @Test
    fun sessionSwitchClearsTheBoardAndDropsTheLateResponse() =
        runComposeUiTest {
            source.holds[date(27)] = CompletableDeferred()
            source.entries[date(27)] = listOf(scheduled(1, "Marta Lima"))
            val conn = Conn(source, active("s-1"))
            setContent { ZenyTheme { AreaContent(Area.SCHEDULE, conn, "s-1", HOUSEKEEPER) } }
            waitForIdle()
            assertEquals(listOf(date(27)), source.scheduleRequests)

            conn.state.value = active("s-2")
            waitForIdle()
            source.holds.getValue(date(27)).complete(Unit)
            waitForIdle()

            onNodeWithTag("schedule-date").assertDoesNotExist()
            onNodeWithTag("schedule-person-0-0-0").assertDoesNotExist()
            assertEquals(1, source.dayRequests, "a sessão nova leu antes de a casca entregar as permissões dela")
        }

    @Test
    fun emptyDateShowsTheFixedText() =
        runComposeUiTest {
            val conn = Conn(source, active("s-1"))
            setContent { ZenyTheme { AreaContent(Area.SCHEDULE, conn, "s-1", HOUSEKEEPER) } }
            waitForIdle()

            onNodeWithTag("schedule-empty").assertTextEquals("Ninguém escalado nesta data.")
            onNodeWithTag("schedule-department-0").assertDoesNotExist()
        }

    @Test
    fun failureShowsTheRetryLabelAndRetryReloads() =
        runComposeUiTest {
            source.scheduleFailure = ApiError.Network(IOException("fora do ar"))
            source.entries[date(27)] = listOf(scheduled(1, "Marta Lima"))
            val conn = Conn(source, active("s-1"))
            setContent { ZenyTheme { AreaContent(Area.SCHEDULE, conn, "s-1", HOUSEKEEPER) } }
            waitForIdle()

            onNodeWithTag("schedule-retry").assertTextEquals("Tentar de novo")
            onNodeWithTag("schedule-empty").assertDoesNotExist()
            source.scheduleFailure = null
            click("schedule-retry")

            assertEquals(listOf(date(27), date(27)), source.scheduleRequests)
            onNodeWithTag("schedule-retry").assertDoesNotExist()
            onNodeWithTag("schedule-person-0-0-0").assertTextEquals("Marta Lima")
        }

    @Test
    fun absencesAndOvernightSwapShowTheirFixedLabels() =
        runComposeUiTest {
            source.entries[date(27)] =
                listOf(
                    scheduled(1, "Nina Rocha", kind = ScheduleKind.SWAP, shift = NIGHT),
                    scheduled(2, "Alice Rocha", kind = ScheduleKind.VACATION, shift = null),
                    scheduled(3, "Diana Melo", kind = ScheduleKind.ABSENCE, shift = null),
                    scheduled(4, "Bruna Costa", kind = ScheduleKind.DAY_OFF, shift = null),
                )
            val conn = Conn(source, active("s-1"))
            setContent { ZenyTheme { AreaContent(Area.SCHEDULE, conn, "s-1", HOUSEKEEPER) } }
            waitForIdle()

            onNodeWithTag("schedule-shift-0-0").assertTextEquals("Noite · 22:00–06:00 (até o dia seguinte)")
            onNodeWithTag("schedule-person-0-0-0").assertTextContains("Nina Rocha", substring = true)
            onNodeWithTag("schedule-person-0-0-0").assertTextContains("Troca", substring = true)
            val absences = onNodeWithTag("schedule-absences-0")
            absences.assertTextContains("Ausências")
            absences.assertTextContains("Alice Rocha · Férias")
            absences.assertTextContains("Bruna Costa · Folga")
            absences.assertTextContains("Diana Melo · Falta")
        }
}
