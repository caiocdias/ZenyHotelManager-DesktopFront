package com.zeny.desktop.app.notifications

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val UUID_TEXT = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

@OptIn(ExperimentalTestApi::class)
class NotificationsScreenTest {
    private fun ComposeUiTest.bell(
        source: FakeNotificationsSource,
        onPreferences: (() -> Unit)? = null,
    ): NotificationsState {
        lateinit var state: NotificationsState
        setContent {
            val scope = rememberCoroutineScope()
            state = remember { NotificationsState(source, scope) }
            ZenyTheme { NotificationsBell(state, onPreferences) }
        }
        waitForIdle()
        source.emit(RealtimeEvent.Ready)
        waitForIdle()
        return state
    }

    private fun ComposeUiTest.openPanel() {
        onNodeWithTag("notifications-bell").performClick()
        waitForIdle()
    }

    /** Os textos de todas as janelas (o painel é um diálogo, fora da raiz da casca). */
    private fun ComposeUiTest.texts(): List<String> =
        onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().flatMap { collect(it) }

    private fun collect(node: SemanticsNode): List<String> =
        node.config
            .getOrNull(SemanticsProperties.Text)
            .orEmpty()
            .map { it.text } + node.children.flatMap { collect(it) }

    @Test
    fun bellShowsTheBadgeAndItsDescription() =
        runComposeUiTest {
            val source = FakeNotificationsSource()
            source.server += listOf(notification(2), notification(1))
            bell(source)

            onNodeWithContentDescription("Notificações").assertExists()
            onNodeWithTag("notifications-badge").assertTextEquals("2")
            onNodeWithTag("notifications-panel").assertDoesNotExist()
        }

    @Test
    fun zeroHidesTheBadge() =
        runComposeUiTest {
            bell(FakeNotificationsSource())

            onNodeWithTag("notifications-bell").assertExists()
            onNodeWithTag("notifications-badge").assertDoesNotExist()
        }

    @Test
    fun panelListsAndPages() =
        runComposeUiTest {
            val source = FakeNotificationsSource()
            source.server += listOf(notification(3), notification(2, read = true), notification(1))
            bell(source)
            openPanel()

            onNodeWithTag("notifications-panel").assertExists()
            onNodeWithTag("notification-row-0").assertExists()
            onNodeWithTag("notification-row-1").assertExists()
            onNodeWithTag("notification-row-2").assertDoesNotExist()
            onNodeWithTag("notification-read-0").assertExists()
            onNodeWithTag("notification-read-1").assertDoesNotExist()
            assertTrue("Nova" in texts())
            assertTrue("UH liberada" in texts())
            assertTrue("UH 103 liberada" in texts())
            assertTrue("27/11/2026 10:03" in texts())

            onNodeWithTag("notifications-more").performClick()
            waitForIdle()
            onNodeWithTag("notification-row-2").assertExists()
            onNodeWithTag("notifications-more").assertDoesNotExist()

            onNodeWithTag("notifications-filter-UNREAD").performClick()
            waitForIdle()
            assertEquals(true to null, source.pageCalls.last())
            onNodeWithTag("notifications-filter-ALL").assertExists()
            assertFalse(texts().any { UUID_TEXT.containsMatchIn(it) }, "nenhum id na tela")
        }

    @Test
    fun markOneAndAll() =
        runComposeUiTest {
            val source = FakeNotificationsSource()
            source.server += listOf(notification(2), notification(1))
            bell(source)
            openPanel()

            onNodeWithTag("notification-read-0").performClick()
            waitForIdle()
            assertEquals(listOf(notificationId(2)), source.readCalls)
            onNodeWithTag("notifications-badge").assertTextEquals("1")

            onNodeWithText("Marcar todas como lidas").performClick()
            waitForIdle()
            assertEquals(1, source.readAllCalls)
            onNodeWithTag("notifications-badge").assertDoesNotExist()
            onNodeWithTag("notification-read-0").assertDoesNotExist()
        }

    @Test
    fun readAllIsDisabledWhileSaving() =
        runComposeUiTest {
            val source = FakeNotificationsSource()
            source.server += notification(1)
            source.holdReadAll = true
            bell(source)
            openPanel()

            onNodeWithTag("notifications-read-all").performClick()
            waitForIdle()
            onNodeWithTag("notifications-read-all").assertIsNotEnabled()
            source.heldReadAll.forEach { it.complete(Unit) }
        }

    @Test
    fun emptyPanel() =
        runComposeUiTest {
            bell(FakeNotificationsSource())
            openPanel()

            onNodeWithTag("notifications-empty").assertTextEquals("Nenhuma notificação.")
            onNodeWithText("Fechar").performClick()
            waitForIdle()
            onNodeWithTag("notifications-panel").assertDoesNotExist()
        }

    @Test
    fun detailShowsTitleBodyAndTime() =
        runComposeUiTest {
            val source = FakeNotificationsSource()
            source.server += notification(1)
            bell(source)
            openPanel()

            onNodeWithTag("notification-row-0").performClick()
            waitForIdle()

            onNodeWithTag("notification-detail").assertExists()
            assertTrue("A UH 101 está pronta para o check-in." in texts())
            assertEquals(listOf(notificationId(1)), source.readCalls, "abrir a não lida a marca como lida")
        }

    @Test
    fun unconfirmedReadShowsTheMessage() =
        runComposeUiTest {
            val source = FakeNotificationsSource()
            source.server += notification(1)
            source.readError = networkError()
            bell(source)
            openPanel()

            onNodeWithTag("notification-read-0").performClick()
            waitForIdle()

            onNodeWithTag("notifications-message").assertTextEquals("Não foi possível confirmar a leitura.")
        }

    @Test
    fun listFailureOffersRetry() =
        runComposeUiTest {
            val source = FakeNotificationsSource()
            source.pageError = networkError()
            bell(source)
            openPanel()

            source.pageError = null
            source.server += notification(1)
            onNodeWithText("Tentar de novo").performClick()
            waitForIdle()
            onNodeWithTag("notification-row-0").assertExists()
        }

    @Test
    fun preferencesButtonOnlyWithTheAction() {
        runComposeUiTest {
            bell(FakeNotificationsSource())
            openPanel()
            onNodeWithTag("notifications-preferences").assertDoesNotExist()
        }
        runComposeUiTest {
            var opened = 0
            bell(FakeNotificationsSource()) { opened++ }
            openPanel()
            onNodeWithTag("notifications-preferences").assertTextEquals("Preferências").performClick()
            waitForIdle()
            assertEquals(1, opened)
        }
    }
}
