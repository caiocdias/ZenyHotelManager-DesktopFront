package com.zeny.desktop.app.guests

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** O ataque à seção "Lista de restrição" pela tela: o campo "Motivo" nos limites. */
@OptIn(ExperimentalTestApi::class)
class GuestRestrictionSectionAtaqueTest {
    private val maria = guest(fullName = "Maria Teste")
    private val permissions = setOf("guests.profiles.read", "guests.restrictions.manage")

    @Test
    fun reasonWith501CharactersShowsTheErrorOnTheFieldAndSendsNothing() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
            setContent { ZenyTheme { GuestProfileDialog(source, maria.id.toString(), permissions) {} } }
            waitForIdle()

            onNodeWithTag("guest-restrict").performScrollTo().performClick()
            onNodeWithTag("guest-restriction-reason").performScrollTo().performTextInput("a".repeat(501))
            onNodeWithTag("guest-restriction-confirm").performScrollTo().performClick()
            waitForIdle()

            onNodeWithText("O motivo tem no máximo 500 caracteres.").assertExists()
            onNodeWithTag("guest-restriction-error").assertExists()
            assertTrue(source.restrictCalls.isEmpty(), "nada foi enviado")
            onNodeWithTag("guest-restriction-confirm").assertIsEnabled()
        }

    @Test
    fun reasonWith500CharactersIsSentFromTheScreen() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
            setContent { ZenyTheme { GuestProfileDialog(source, maria.id.toString(), permissions) {} } }
            waitForIdle()

            onNodeWithTag("guest-restrict").performScrollTo().performClick()
            onNodeWithTag("guest-restriction-reason").performScrollTo().performTextInput("a".repeat(500))
            onNodeWithTag("guest-restriction-confirm").performScrollTo().performClick()
            waitForIdle()

            assertEquals(
                500,
                source.restrictCalls
                    .single()
                    .second
                    ?.length,
            )
            onNodeWithTag("guest-restriction-error").assertDoesNotExistCompat()
        }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistCompat() = assertDoesNotExist()
