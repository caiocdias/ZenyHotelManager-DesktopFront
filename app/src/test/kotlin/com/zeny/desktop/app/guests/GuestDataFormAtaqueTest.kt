package com.zeny.desktop.app.guests

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.GuestResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val DESCRIPTION = "descrição fictícia"

/** Ataque do testador ao formulário da aba Dados: o chip de gênero, o campo da descrição e os dois avisos. */
@OptIn(ExperimentalTestApi::class)
class GuestDataFormAtaqueTest {
    private fun ComposeUiTest.openEdit(version: GuestVersion): FakeGuestSource {
        val source = FakeGuestSource().apply { profiles[version.guest.id.toString()] = version }
        setContent {
            ZenyTheme { GuestProfileDialog(source, version.guest.id.toString(), setOf(READ, MANAGE)) {} }
        }
        waitForIdle()
        click("guest-edit")
        return source
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun leavingOtherByTheChipHidesTheDescriptionAndWarns() =
        runComposeUiTest {
            val other =
                GuestVersion(guest(gender = GuestResponse.Gender.OTHER, genderDescription = DESCRIPTION), "\"1\"")
            val source = openEdit(other)
            onNodeWithTag("field-genderDescription").assertExists()
            onNodeWithTag("guest-gender-warning").assertDoesNotExist()

            click("guest-gender-MALE")
            onNodeWithTag("field-genderDescription").assertDoesNotExist()
            onNodeWithTag("guest-gender-warning").assertExists()

            click("guest-gender-OTHER")
            onNodeWithTag("field-genderDescription").assertExists()
            onNodeWithTag("guest-gender-warning").assertDoesNotExist()

            click("guest-gender-none")
            onNodeWithTag("guest-gender-warning").assertExists()
            click("guest-save")

            val sent = source.updateCalls.single().second
            assertNull(sent.gender)
            assertNull(sent.genderDescription)
        }

    @Test
    fun choosingOtherShowsTheRequiredDescription() =
        runComposeUiTest {
            val source = openEdit(GuestVersion(guest(gender = GuestResponse.Gender.FEMALE), "\"1\""))
            onNodeWithTag("field-genderDescription").assertDoesNotExist()

            click("guest-gender-OTHER")
            onNodeWithTag("field-genderDescription").assertExists()
            click("guest-save")
            onNodeWithTag("error-genderDescription", useUnmergedTree = true).assertExists()
            assertEquals(0, source.updateCalls.size)
        }

    @Test
    fun residenceWarningFollowsTheCountryFieldWithAddress() =
        runComposeUiTest {
            openEdit(GuestVersion(guest(address = SAMPLE_ADDRESS, residenceCountry = "BR"), "\"1\""))
            onNodeWithTag("guest-residence-warning").assertDoesNotExist()

            onNodeWithTag("field-residenceCountry").performTextReplacement("AR")
            waitForIdle()
            onNodeWithTag("guest-residence-warning").assertExists()

            onNodeWithTag("field-residenceCountry").performTextReplacement("br")
            waitForIdle()
            onNodeWithTag("guest-residence-warning").assertDoesNotExist()
        }

    @Test
    fun residenceWarningNeverShowsWithoutAddress() =
        runComposeUiTest {
            openEdit(GuestVersion(guest(address = null, residenceCountry = "BR"), "\"1\""))
            onNodeWithTag("field-residenceCountry").performTextReplacement("AR")
            waitForIdle()
            onNodeWithTag("guest-residence-warning").assertDoesNotExist()
        }
}
