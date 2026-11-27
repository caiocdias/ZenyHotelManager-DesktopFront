package com.zeny.desktop.app.schedule

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** A tela da área "Escala": a data e os botões, os setores, os turnos, as ausências, o vazio e a falha. */
@OptIn(ExperimentalTestApi::class)
class ScheduleScreenTest {
    private val source = FakeScheduleSource()

    private fun ComposeUiTest.screen(permissions: Set<String> = HOUSEKEEPER) {
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { ScheduleState(source, scope, permissions) }
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme { ScheduleScreen(state) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun showsDepartmentsShiftsAndAbsences() =
        runComposeUiTest {
            source.entries[date(27)] =
                listOf(
                    scheduled(1, "Paula Reis", shift = NIGHT),
                    scheduled(2, "Marta Lima", kind = ScheduleKind.SWAP, shift = NIGHT),
                    scheduled(3, "Bruna Costa"),
                    scheduled(4, "Alice Rocha", kind = ScheduleKind.DAY_OFF, shift = null),
                    scheduled(5, "Carla Dias", department = RECEPTION),
                )
            screen()

            onNodeWithTag("schedule-date").assertTextContains("27/11/2026")
            onNodeWithTag("schedule-department-0").assertTextEquals("Governança")
            onNodeWithTag("schedule-shift-0-0").assertTextEquals("Manhã · 07:00–15:00")
            onNodeWithTag("schedule-person-0-0-0").assertTextEquals("Bruna Costa")
            onNodeWithTag("schedule-shift-0-1").assertTextEquals("Noite · 22:00–06:00 (até o dia seguinte)")
            onNodeWithTag("schedule-person-0-1-0").assertTextEquals("Marta Lima · Troca")
            onNodeWithTag("schedule-person-0-1-1").assertTextEquals("Paula Reis")
            onNodeWithTag("schedule-absences-0").assertTextContains("Ausências", substring = true)
            onNodeWithTag("schedule-absences-0").assertTextContains("Alice Rocha · Folga", substring = true)
            onNodeWithTag("schedule-department-1").assertTextEquals("Recepção")
            onNodeWithTag("schedule-person-1-0-0").assertTextEquals("Carla Dias")
            onNodeWithTag("schedule-absences-1").assertDoesNotExist()
            onNodeWithTag("schedule-empty").assertDoesNotExist()
        }

    @Test
    fun buttonsAndFieldChangeTheDate() =
        runComposeUiTest {
            source.entries[date(26)] = listOf(scheduled(1, "Ontem Lima"))
            source.entries[date(28)] = listOf(scheduled(2, "Amanhã Reis"))
            source.entries[date(25)] = listOf(scheduled(3, "Digitada Dias"))
            screen()

            click("schedule-previous")
            onNodeWithTag("schedule-person-0-0-0").assertTextEquals("Ontem Lima")
            click("schedule-next")
            click("schedule-next")
            onNodeWithTag("schedule-person-0-0-0").assertTextEquals("Amanhã Reis")
            click("schedule-today")
            onNodeWithTag("schedule-empty").assertTextEquals("Ninguém escalado nesta data.")
            onNodeWithTag("schedule-date").assertTextContains("27/11/2026")

            onNodeWithTag("schedule-date").performTextClearance()
            onNodeWithTag("schedule-date").performTextInput("31/02/2026")
            waitForIdle()
            onNodeWithTag("error-date").assertExists()
            assertEquals(listOf(date(27), date(26), date(27), date(28), date(27)), source.scheduleRequests)

            onNodeWithTag("schedule-date").performTextClearance()
            onNodeWithTag("schedule-date").performTextInput("25/11/2026")
            waitForIdle()
            onNodeWithTag("error-date").assertDoesNotExist()
            onNodeWithTag("schedule-person-0-0-0").assertTextEquals("Digitada Dias")
        }

    @Test
    fun failureOffersRetry() =
        runComposeUiTest {
            val forbidden = ApiError.Problem(403, "FORBIDDEN", null, emptyList())
            source.scheduleFailure = forbidden
            source.entries[date(27)] = listOf(scheduled(1, "Bruna Costa"))
            screen()

            onNodeWithTag("schedule-error").assertTextEquals(forbidden.userMessage)
            source.scheduleFailure = null
            click("schedule-retry")

            onNodeWithTag("schedule-error").assertDoesNotExist()
            onNodeWithTag("schedule-person-0-0-0").assertTextEquals("Bruna Costa")
        }

    @Test
    fun withoutEmployeesReadTheDepartmentIsGeneric() =
        runComposeUiTest {
            source.entries[date(27)] = listOf(scheduled(1, "Marta Lima"))
            screen(MAID)

            onNodeWithTag("schedule-department-0").assertTextEquals("Setor")
            onNodeWithTag("schedule-person-0-0-0").assertTextEquals("Marta Lima")
        }
}
