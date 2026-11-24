package com.zeny.desktop.app

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.guests.CompanySource
import com.zeny.desktop.app.guests.FakeCompanySource
import com.zeny.desktop.app.guests.FakeGuestSource
import com.zeny.desktop.app.guests.company
import com.zeny.desktop.app.reception.PfConn
import com.zeny.desktop.app.reception.PfSettings
import com.zeny.desktop.app.reception.pfGuests
import com.zeny.desktop.app.reception.pfPerms
import com.zeny.desktop.app.reception.pfReception
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.facade.ProbeResult
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val COMPANIES_READ = "guests.companies.read"
private const val COMPANIES_MANAGE = "guests.companies.manage"

/** A aba Empresas pela casca real (AppRoot): a porta vem da conexão, e as permissões vêm do construtor (ADR 0013). */
@OptIn(ExperimentalTestApi::class)
class CompaniesShellTest {
    private class CompaniesConn(
        base: PfConn,
        private val companies: CompanySource?,
    ) : ServerConnection by base {
        override fun companySource(): CompanySource? = companies
    }

    private val acme = company(legalName = "Acme Ltda", tradeName = "Acme Hotéis")

    private fun source() = FakeCompanySource().apply { pages[null] = Page(listOf(acme), null) }

    private fun shell(
        permissions: Set<String>,
        companies: CompanySource?,
        basePermissions: Set<String> = pfPerms,
        guests: FakeGuestSource = pfGuests(),
        after: ComposeUiTest.() -> Unit,
    ) = runComposeUiTest {
        val perms = basePermissions + permissions
        val base = PfConn(pfReception().apply { this.permissions = perms }, perms, guests)
        val conn = CompaniesConn(base, companies)
        setContent {
            val scope = rememberCoroutineScope()
            val controller = remember { AppController(PfSettings(), { conn }, { ProbeResult.Ok("1.0") }, scope) }
            ZenyTheme { AppRoot(controller, devMode = false) }
        }
        onNodeWithTag("login-user").performTextInput("ana")
        onNodeWithTag("login-password").performTextInput("segredo-123")
        onNodeWithText("Entrar").performClick()
        waitForIdle()
        onNodeWithText("Hóspedes").performClick()
        waitForIdle()
        after()
    }

    private fun ComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun companiesTabOpensWithCompaniesRead() {
        val source = source()
        shell(setOf(COMPANIES_READ, COMPANIES_MANAGE), source) {
            assertTrue(exists("guests-tab-companies"))
            onNodeWithTag("guests-tab-companies").performClick()
            waitForIdle()

            assertTrue(exists("company-search-name"))
            assertTrue(exists("company-new"))
            onNodeWithText("Acme Hotéis").assertExists()
            assertEquals(true, source.searchCalls.first().active)

            onNodeWithTag("guests-tab-guests").performClick()
            waitForIdle()
            assertTrue(exists("guest-search-name"))
        }
    }

    @Test
    fun companiesTabIsAbsentWithoutCompaniesRead() {
        val source = source()
        shell(setOf(COMPANIES_MANAGE), source) {
            assertFalse(exists("guests-tab-companies"))
            assertTrue(exists("guest-search-name"))
            assertTrue(source.searchCalls.isEmpty())
        }
    }

    @Test
    fun companiesTabIsAbsentWithoutThePortOnTheConnection() {
        shell(setOf(COMPANIES_READ, COMPANIES_MANAGE), null) {
            assertFalse(exists("guests-tab-companies"))
            assertTrue(exists("guest-search-name"))
        }
    }

    @Test
    fun companiesOnlySessionOpensTheAreaOnTheCompaniesTab() {
        val source = source()
        val guests = pfGuests()
        shell(setOf(COMPANIES_READ), source, pfPerms - "guests.profiles.read", guests) {
            assertTrue(exists("guests-tab-companies"))
            assertFalse(exists("guests-tab-guests"))
            assertFalse(exists("guest-search-name"))
            assertTrue(exists("company-search-name"))
            onNodeWithText("Acme Hotéis").assertExists()
            assertTrue(guests.nameCalls.isEmpty())
            assertTrue(guests.documentCalls.isEmpty())
            assertTrue(guests.profileCalls.isEmpty())
        }
    }

    @Test
    fun readOnlyTabShowsNoWriteActions() {
        shell(setOf(COMPANIES_READ), source()) {
            onNodeWithTag("guests-tab-companies").performClick()
            waitForIdle()

            onNodeWithText("Acme Hotéis").assertExists()
            assertFalse(exists("company-new"))
            assertFalse(exists("company-edit-0"))
        }
    }
}
