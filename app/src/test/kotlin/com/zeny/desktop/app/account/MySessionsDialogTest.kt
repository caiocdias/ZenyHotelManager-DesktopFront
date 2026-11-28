package com.zeny.desktop.app.account

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class MySessionsDialogTest {
    @Test
    fun theCurrentSessionHasNoRevokeAndAnotherOneIsRevokedAfterConfirming() =
        runComposeUiTest {
            val source =
                FakeMySessionsSource(
                    listOf(
                        sessionOf(SESSION_A, "Quarto 12", createdAt = "2026-11-20T10:00:00Z"),
                        sessionOf(SESSION_B, "Balcão", current = true, createdAt = "2026-11-28T10:00:00Z"),
                    ),
                )
            setContent {
                val scope = rememberCoroutineScope()
                val state = remember { MySessionsState(source, scope).also { it.open() } }
                ZenyTheme { MySessionsDialog(state) }
            }
            waitForIdle()

            onNodeWithText("Minhas sessões").assertExists()
            onNodeWithText("Esta sessão").assertExists()
            onNodeWithTag("my-session-revoke-0").assertDoesNotExist()
            onNodeWithTag("my-session-revoke-1").performClick()
            waitForIdle()
            onNodeWithText("Revogar a sessão de Quarto 12? Esse dispositivo precisará entrar de novo.").assertExists()
            assertEquals(emptyList(), source.revoked)

            // "Revogar" da linha e o da confirmação, que abre por cima: o último é o da confirmação.
            onAllNodesWithText("Revogar").onLast().performClick()
            waitForIdle()

            assertEquals(listOf(SESSION_A), source.revoked)
            onNodeWithText("Quarto 12").assertDoesNotExist()
        }
}
