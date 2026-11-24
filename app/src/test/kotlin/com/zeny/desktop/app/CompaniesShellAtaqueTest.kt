package com.zeny.desktop.app

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.guests.CompanySource
import com.zeny.desktop.app.guests.FakeCompanySource
import com.zeny.desktop.app.guests.FakeGuestSource
import com.zeny.desktop.app.guests.VALID_CNPJ
import com.zeny.desktop.app.guests.company
import com.zeny.desktop.app.reception.PfConn
import com.zeny.desktop.app.reception.PfSettings
import com.zeny.desktop.app.reception.pfGuests
import com.zeny.desktop.app.reception.pfPerms
import com.zeny.desktop.app.reception.pfReception
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ProbeResult
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val COMPANIES_READ = "guests.companies.read"
private const val COMPANIES_MANAGE = "guests.companies.manage"

/** Ataque do testador (M5 E04) à aba Empresas pela casca real (`AppRoot`). */
@OptIn(ExperimentalTestApi::class)
class CompaniesShellAtaqueTest {
    private class CompaniesConn(
        base: PfConn,
        private val companies: CompanySource?,
    ) : ServerConnection by base {
        override fun companySource(): CompanySource? = companies
    }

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

    private fun ComposeUiTest.press(tag: String) {
        val node = onNodeWithTag(tag)
        runCatching { node.performScrollTo() }
        node.performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.type(
        tag: String,
        text: String,
    ) {
        val node = onNodeWithTag(tag)
        runCatching { node.performScrollTo() }
        node.performTextInput(text)
    }

    @Test
    fun registeringACompanyWithTheInactiveFilterOnShowsItInTheList() {
        val source = FakeCompanySource().apply { listCreated = true }
        shell(setOf(COMPANIES_READ, COMPANIES_MANAGE), source) {
            press("guests-tab-companies")
            press("company-filter-inactive")
            assertEquals(false, source.searchCalls.last().active)

            press("company-new")
            type("field-legalName", "Recém Cadastrada Ltda")
            type("field-cnpj", "11.222.333/0001-81")
            press("company-save")

            assertEquals(VALID_CNPJ, source.created.single().cnpj)
            assertFalse(exists("company-dialog"))
            val last = source.searchCalls.last()
            assertEquals(null, last.active, "o filtro passa a Todas")
            assertEquals(VALID_CNPJ, last.cnpj, "a busca é pelo CNPJ da empresa nova")
            onNodeWithText("Recém Cadastrada Ltda").assertExists()
        }
    }

    @Test
    fun companiesReadWithoutThePortOnTheConnectionShowsTheUnavailableNotice() {
        val guests = pfGuests()
        shell(setOf(COMPANIES_READ), null, pfPerms - "guests.profiles.read", guests) {
            onNodeWithText("Hóspedes indisponível nesta conexão.").assertExists()
            assertFalse(exists("guests-tab-companies"))
            assertFalse(exists("guest-search-name"))
            assertTrue(guests.nameCalls.isEmpty())
            assertTrue(guests.documentCalls.isEmpty())
        }
    }

    @Test
    fun forbiddenSearchShowsTheCatalogMessageAndNoRawCode() {
        val failure = ApiError.Problem(403, "FORBIDDEN", null, emptyList())
        val source = FakeCompanySource().apply { searchFailure = failure }
        shell(setOf(COMPANIES_READ), source) {
            press("guests-tab-companies")

            onNodeWithText(failure.userMessage).assertExists()
            assertTrue(onAllNodesWithTag("company-result-0").fetchSemanticsNodes().isEmpty())
            val shown =
                onAllNodesWithTag("company-search-name").fetchSemanticsNodes().isNotEmpty()
            assertTrue(shown, "a aba segue utilizável")
            assertTrue(company().legalName.isNotEmpty())
        }
    }
}
