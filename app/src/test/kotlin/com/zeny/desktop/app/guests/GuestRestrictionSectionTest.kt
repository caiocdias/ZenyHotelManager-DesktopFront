package com.zeny.desktop.app.guests

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.GuestRestrictionResponse
import de.quati.kotlin.util.Option
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val RESTRICTIONS_MANAGE = "guests.restrictions.manage"
private const val SINCE = "2026-11-20T13:00:00Z"

/** A seção "Lista de restrição" no corpo do perfil, acima das abas. */
@OptIn(ExperimentalTestApi::class)
class GuestRestrictionSectionTest {
    private val maria = guest(fullName = "Maria Teste")

    private val inList =
        GuestVersion(
            maria.copy(
                restriction = Option.Some(GuestRestrictionResponse("Conduta inadequada", Option.Undefined, SINCE)),
            ),
            "\"1\"",
        )

    private fun ComposeUiTest.open(
        source: FakeGuestSource,
        permissions: Set<String> = setOf(READ, RESTRICTIONS_MANAGE),
    ) {
        setContent { ZenyTheme { GuestProfileDialog(source, maria.id.toString(), permissions) {} } }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    @Test
    fun showsTheNoticeWithReasonAndSinceAboveTheTabs() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] = inList
            open(source)

            onNodeWithTag("guest-restriction-notice").assertExists()
            onNodeWithText("Hóspede na lista de restrição: Conduta inadequada").assertExists()
            onNodeWithText("Desde 20/11/2026 10:00").assertExists()
            val notice = onNodeWithTag("guest-restriction-notice").fetchSemanticsNode().positionInRoot.y
            val tabs = onNodeWithTag("guest-tab-data").fetchSemanticsNode().positionInRoot.y
            assert(notice < tabs) { "o aviso fica acima das abas" }
        }

    @Test
    fun withoutPermissionOnlyTheNoticeShows() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] = inList
            open(source, setOf(READ))

            onNodeWithTag("guest-restriction-notice").assertExists()
            onNodeWithTag("guest-restrict").assertDoesNotExist()
            onNodeWithTag("guest-restriction-lift").assertDoesNotExist()
        }

    @Test
    fun restrictsWithTheReason() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
            open(source)
            onNodeWithTag("guest-restriction-notice").assertDoesNotExist()

            click("guest-restrict")
            onNodeWithTag("guest-restriction-reason").performScrollTo().performTextInput("   ")
            click("guest-restriction-confirm")
            onNodeWithText("Informe o motivo.").assertExists()
            onNodeWithTag("guest-restriction-reason").performTextInput(" Barulho")
            click("guest-restriction-confirm")

            assertEquals("Barulho", source.restrictCalls.single().second)
            onNodeWithText("Hóspede na lista de restrição: Barulho").assertExists()
            onNodeWithTag("guest-restriction-confirm").assertDoesNotExist()
            onNodeWithText("Trocar o motivo").assertExists()
            onNodeWithTag("guest-close").assertIsEnabled()
        }

    @Test
    fun liftAsksForConfirmationAndClearsTheNotice() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] = inList
            open(source)

            click("guest-restriction-lift")
            onNodeWithText("Retirar o hóspede da lista de restrição?").assertExists()
            assertEquals(0, source.restrictCalls.size)
            onNodeWithTag("guest-restriction-lift-confirm").performClick()
            waitForIdle()

            assertEquals(1, source.restrictCalls.size)
            onNodeWithTag("guest-restriction-notice").assertDoesNotExist()
            onNodeWithTag("guest-restrict").assertExists()
        }

    @Test
    fun closingAfterARestrictionChangeCallsOnClosedAfterSave() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
            var closed = 0
            var afterSave = 0
            setContent {
                ZenyTheme {
                    GuestProfileDialog(
                        source,
                        maria.id.toString(),
                        setOf(READ, RESTRICTIONS_MANAGE),
                        onClosedAfterSave = { afterSave++ },
                    ) { closed++ }
                }
            }
            waitForIdle()
            click("guest-restrict")
            onNodeWithTag("guest-restriction-reason").performTextInput("Motivo")
            click("guest-restriction-confirm")
            onNodeWithTag("guest-close").performClick()
            waitForIdle()

            assertEquals(1, closed)
            assertEquals(1, afterSave)
        }

    @Test
    fun closeIsDisabledWhileTheWriteIsInFlight() =
        runComposeUiTest {
            val source = FakeGuestSource()
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            source.restrictGate = gate
            source.profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
            open(source)

            click("guest-restrict")
            onNodeWithTag("guest-restriction-reason").performTextInput("Motivo")
            click("guest-restriction-confirm")

            onNodeWithTag("guest-close").assertIsNotEnabled()
            gate.complete(Unit)
            waitForIdle()
            onNodeWithTag("guest-close").assertIsEnabled()
        }

    @Test
    fun liftConfirmIsDisabledWhenAnotherProfileWriteStartsWithTheDialogOpen() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] = inList
            lateinit var profile: GuestProfileState
            setContent {
                val scope = rememberCoroutineScope()
                profile =
                    remember {
                        GuestProfileState(source, maria.id.toString(), setOf(READ, RESTRICTIONS_MANAGE), scope)
                    }
                ZenyTheme { GuestRestrictionSection(profile.restriction) }
            }
            waitForIdle()
            onNodeWithTag("guest-restriction-lift").performClick()
            waitForIdle()
            onNodeWithTag("guest-restriction-lift-confirm").assertIsEnabled()

            assertTrue(profile.tryBeginWrite(), "outra escrita do perfil começa")
            waitForIdle()

            onNodeWithTag("guest-restriction-lift-confirm").assertIsNotEnabled()
        }
}
