package com.zeny.desktop.app.guests

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import de.quati.kotlin.util.Option
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val ACME = CompanyChoice("a0000000-0000-0000-0000-000000000001", "Acme Ltda")
private val SUL = CompanyChoice("a0000000-0000-0000-0000-000000000002", "Viagens Sul")
private val PERMISSIONS = setOf("guests.profiles.read", "guests.profiles.manage", "guests.companies.read")

/** A empresa do hóspede na aba Dados: o nome na leitura e a escolha na edição. */
@OptIn(ExperimentalTestApi::class)
class GuestDataTabTest {
    @Test
    fun dataViewShowsTheCompanyName() =
        runComposeUiTest {
            val linked = guest().copy(companyId = Option.Some(Uuid.parse(ACME.id)))
            setContent { ZenyTheme { GuestDataView(linked, "Acme Ltda (desativada)") } }
            waitForIdle()

            onNodeWithText("Empresa: Acme Ltda (desativada)").assertExists()
        }

    @Test
    fun dialogShowsTheNameAndTheEditChoosesAnotherCompany() =
        runComposeUiTest {
            val source = FakeGuestSource()
            val maria = guest().copy(companyId = Option.Some(Uuid.parse(ACME.id)))
            source.profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
            source.companies[ACME.id] = ACME
            source.companyPages[null] = Page(listOf(SUL), null)
            setContent { ZenyTheme { GuestProfileDialog(source, maria.id.toString(), PERMISSIONS) {} } }
            waitForIdle()
            onNodeWithText("Empresa: Acme Ltda").assertExists()

            onNodeWithTag("guest-edit").performClick()
            waitForIdle()
            onNodeWithText("Empresa: Acme Ltda").assertExists()
            onNodeWithTag("guest-company-pick").performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("guest-company-0").performScrollTo().performClick()
            waitForIdle()
            onNodeWithText("Empresa: Viagens Sul").assertExists()
            onNodeWithTag("guest-save").performClick()
            waitForIdle()

            val (_, sent) = source.updateCalls.single()
            assertEquals(SUL.id, sent.companyId)
        }

    @Test
    fun editWithoutCompaniesReadHasNoCompanyChoice() =
        runComposeUiTest {
            val source = FakeGuestSource()
            val maria = guest().copy(companyId = Option.Some(Uuid.parse(ACME.id)))
            source.profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
            setContent {
                ZenyTheme {
                    GuestProfileDialog(source, maria.id.toString(), PERMISSIONS - "guests.companies.read") {}
                }
            }
            waitForIdle()
            onNodeWithText("Empresa: Empresa vinculada").assertExists()

            onNodeWithTag("guest-edit").performClick()
            waitForIdle()

            onNodeWithText("Empresa: Empresa vinculada").assertExists()
            onNodeWithTag("guest-company-pick").assertDoesNotExist()
            onNodeWithTag("guest-company-none").assertDoesNotExist()
        }
}
