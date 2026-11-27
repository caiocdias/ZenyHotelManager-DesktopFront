package com.zeny.desktop.app.notifications

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PreferenceChange
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val DIALOG = "notification-preferences-dialog"

@OptIn(ExperimentalTestApi::class)
class NotificationPreferencesScreenTest {
    private fun ComposeUiTest.dialog(source: FakeNotificationsSource): NotificationPreferencesState {
        lateinit var state: NotificationPreferencesState
        setContent {
            val scope = rememberCoroutineScope()
            state = remember { NotificationPreferencesState(source, scope) }
            ZenyTheme { NotificationPreferencesDialog(state) }
        }
        waitForIdle()
        onNodeWithTag(DIALOG).assertDoesNotExist()
        state.open()
        waitForIdle()
        return state
    }

    private fun catalog() = FakeNotificationsSource().apply { preferences = CATALOG_PREFERENCES }

    @Test
    fun dialogListsEveryTypeWithTheChannels() =
        runComposeUiTest {
            dialog(catalog())

            onNodeWithTag(DIALOG).assertExists()
            onNodeWithText("Preferências de notificação").assertExists()
            onNodeWithText("Tipo").assertExists()
            onNodeWithText("No painel").assertExists()
            onNodeWithText("Push").assertExists()
            (0..2).forEach { onNodeWithTag("preference-row-$it").assertExists() }
            onNodeWithTag("preference-row-3").assertDoesNotExist()
            onNodeWithText("Falha de integração").assertExists()
            onNodeWithText("Tarefa atribuída a você").assertExists()

            onNodeWithTag("preference-mandatory-0").assertTextEquals("Obrigatório")
            onNodeWithTag("preference-mandatory-1").assertDoesNotExist()
            onNodeWithTag("preference-in-app-0").assertIsOn().assertIsNotEnabled()
            onNodeWithTag("preference-push-0").assertIsOn().assertIsEnabled()
            onNodeWithTag("preference-in-app-1").assertIsOn().assertIsEnabled()
            onNodeWithTag("preference-push-2").assertIsOff().assertIsEnabled()
            onNodeWithTag("preferences-save").assertTextEquals("Salvar").assertIsEnabled()
            onNodeWithTag("preferences-cancel").assertTextEquals("Cancelar")
            onNodeWithTag("preferences-message").assertDoesNotExist()
        }

    @Test
    fun panelOffTurnsPushOffAndSaveSendsTheChange() =
        runComposeUiTest {
            val source = catalog()
            dialog(source)

            onNodeWithTag("preference-in-app-1").performClick()
            waitForIdle()
            onNodeWithTag("preference-in-app-1").assertIsOff()
            onNodeWithTag("preference-push-1").assertIsOff().assertIsNotEnabled()

            onNodeWithTag("preferences-save").performClick()
            waitForIdle()

            assertEquals(
                listOf(listOf(PreferenceChange("notifications.room-released", inApp = false, push = false))),
                source.updateCalls,
            )
            onNodeWithTag(DIALOG).assertDoesNotExist()
        }

    @Test
    fun cancelClosesWithoutSaving() =
        runComposeUiTest {
            val source = catalog()
            dialog(source)

            onNodeWithTag("preference-push-1").performClick()
            onNodeWithTag("preferences-cancel").performClick()
            waitForIdle()

            onNodeWithTag(DIALOG).assertDoesNotExist()
            assertTrue(source.updateCalls.isEmpty())
        }

    @Test
    fun refusalAndUnknownResultShowTheMessage() =
        runComposeUiTest {
            val source = catalog()
            source.updateError = ApiError.Problem(422, "NOTIFICATION_TYPE_MANDATORY", "type mandatory", emptyList())
            dialog(source)

            onNodeWithTag("preference-push-1").performClick()
            onNodeWithTag("preferences-save").performClick()
            waitForIdle()
            onNodeWithTag("preferences-message")
                .assertTextEquals("Este tipo de notificação é obrigatório e não pode ser desligado.")
            onNodeWithTag(DIALOG).assertExists()

            source.updateError = networkError()
            onNodeWithTag("preferences-save").performClick()
            waitForIdle()
            onNodeWithTag("preferences-message").assertTextEquals("Não foi possível confirmar as preferências.")
            onNodeWithTag("preference-push-1").assertIsOn()
        }

    @Test
    fun buttonsAreDisabledWhileSaving() =
        runComposeUiTest {
            val source = catalog()
            source.holdUpdate = true
            dialog(source)

            onNodeWithTag("preference-push-1").performClick()
            onNodeWithTag("preferences-save").performClick()
            waitForIdle()

            onNodeWithTag("preferences-save").assertIsNotEnabled()
            onNodeWithTag("preferences-cancel").assertIsNotEnabled()
            onNodeWithTag("preference-push-2").assertIsNotEnabled()
            source.heldUpdate.forEach { it.complete(Unit) }
            waitForIdle()
            onNodeWithTag(DIALOG).assertDoesNotExist()
        }
}
