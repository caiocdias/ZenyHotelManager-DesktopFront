package com.zeny.desktop.app.guests

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.CompanyVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val READ = "guests.companies.read"
private const val MANAGE = "guests.companies.manage"
private const val GUESTS_READ = "guests.profiles.read"

@OptIn(ExperimentalTestApi::class)
class CompaniesScreenTest {
    private val acme = company(legalName = "Acme Ltda", tradeName = "Acme Hotéis")
    private val velha = company(legalName = "Velha Ltda", cnpj = OTHER_CNPJ, active = false)

    private fun source() =
        FakeCompanySource().apply {
            pages[null] = Page(listOf(acme, velha), null)
            versions[acme.id.toString()] = CompanyVersion(acme, "\"1\"")
            versions[velha.id.toString()] = CompanyVersion(velha, "\"2\"")
        }

    private fun ComposeUiTest.screen(
        source: FakeCompanySource,
        permissions: Set<String> = setOf(READ, MANAGE),
    ) {
        setContent {
            val scope = rememberCoroutineScope()
            val search = remember { CompanySearchState(source, permissions, scope) }
            ZenyTheme { CompaniesScreen(search, source, permissions) }
        }
        waitForIdle()
    }

    /** Rola até o nó quando ele está numa área rolável (o corpo do diálogo); fora dela, o nó já está visível. */
    private fun ComposeUiTest.reveal(tag: String): SemanticsNodeInteraction {
        val node = onNodeWithTag(tag)
        runCatching { node.performScrollTo() }
        return node
    }

    private fun ComposeUiTest.press(tag: String) {
        reveal(tag).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.type(
        tag: String,
        text: String,
    ) {
        reveal(tag).performTextInput(text)
    }

    private fun ComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun tabsSwitchBetweenTheGuestSearchAndTheCompanies() =
        runComposeUiTest {
            val companies = source()
            val guests = FakeGuestSource()
            setContent {
                val scope = rememberCoroutineScope()
                val search = remember { GuestSearchState(guests, setOf(GUESTS_READ), scope) }
                val area =
                    remember { CompanyArea(CompanySearchState(companies, setOf(READ), scope), companies) }
                ZenyTheme { GuestsScreen(search, guests, setOf(GUESTS_READ, READ), companies = area) }
            }
            waitForIdle()
            assertTrue(exists("guest-search-name"))
            assertFalse(exists("company-search-name"))

            press("guests-tab-companies")
            assertTrue(exists("company-search-name"))
            assertFalse(exists("guest-search-name"))

            press("guests-tab-guests")
            assertTrue(exists("guest-search-name"))
        }

    @Test
    fun withoutTheCompaniesAreaThereAreNoTabs() =
        runComposeUiTest {
            val guests = FakeGuestSource()
            setContent {
                val scope = rememberCoroutineScope()
                val search = remember { GuestSearchState(guests, setOf(GUESTS_READ), scope) }
                ZenyTheme { GuestsScreen(search, guests, setOf(GUESTS_READ)) }
            }
            waitForIdle()

            assertFalse(exists("guests-tab-companies"))
            assertFalse(exists("guests-tab-guests"))
            assertTrue(exists("guest-search-name"))
        }

    @Test
    fun openingTheTabListsTheActiveOnesWithFormattedCnpjAndTheInactiveMark() =
        runComposeUiTest {
            val source = source()
            screen(source)

            assertEquals(true, source.searchCalls.first().active)
            onNodeWithText("Acme Hotéis").assertExists()
            onNodeWithText("11.222.333/0001-81").assertExists()
            onNodeWithTag("company-result-0").assertExists()
            press("company-filter-all")
            assertEquals(null, source.searchCalls.last().active)
            onNodeWithText("Desativada").assertExists()
            onNodeWithText("Velha Ltda").assertExists()
            press("company-filter-inactive")
            assertEquals(false, source.searchCalls.last().active)
            press("company-filter-active")
            assertEquals(true, source.searchCalls.last().active)
        }

    @Test
    fun searchFieldsGoToTheSource() =
        runComposeUiTest {
            val source = source()
            screen(source)
            type("company-search-name", "Acme")
            type("company-search-cnpj", "11.222.333/0001-81")
            press("company-search-submit")

            val call = source.searchCalls.last()
            assertEquals("Acme", call.name)
            assertEquals(VALID_CNPJ, call.cnpj)
        }

    @Test
    fun invalidCnpjSearchShowsTheErrorAndDoesNotCallTheSource() =
        runComposeUiTest {
            val source = source()
            screen(source)
            val before = source.searchCalls.size
            type("company-search-cnpj", "123")
            press("company-search-submit")

            onNodeWithText("CNPJ inválido.").assertExists()
            assertEquals(before, source.searchCalls.size)
        }

    @Test
    fun loadMoreAppendsTheNextPage() =
        runComposeUiTest {
            val other = company(legalName = "Segunda Ltda", cnpj = OTHER_CNPJ)
            val source =
                FakeCompanySource().apply {
                    pages[null] = Page(listOf(acme), "c-2")
                    pages["c-2"] = Page(listOf(other), null)
                }
            screen(source)
            press("company-search-more")

            onNodeWithText("Segunda Ltda").assertExists()
            assertFalse(exists("company-search-more"))
        }

    @Test
    fun readOnlySessionHasNeitherNewNorEdit() =
        runComposeUiTest {
            screen(source(), setOf(READ))

            onNodeWithText("Acme Hotéis").assertExists()
            assertFalse(exists("company-new"))
            assertFalse(exists("company-edit-0"))
        }

    @Test
    fun newCompanyIsValidatedInTheFieldsThenSavedAndListed() =
        runComposeUiTest {
            val source = FakeCompanySource().apply { listCreated = true }
            screen(source)
            press("company-new")
            assertTrue(exists("company-dialog"))

            press("company-save")
            onNodeWithTag("error-legalName", useUnmergedTree = true).assertTextEquals("Informe a razão social.")
            onNodeWithTag("error-cnpj", useUnmergedTree = true).assertTextEquals("Informe um CNPJ.")
            assertTrue(source.created.isEmpty())

            type("field-legalName", "Nova Ltda")
            type("field-cnpj", "11.222.333/0001-81")
            press("company-save")

            assertEquals(VALID_CNPJ, source.created.single().cnpj)
            assertFalse(exists("company-dialog"))
            onNodeWithText("Nova Ltda").assertExists()
        }

    @Test
    fun serverErrorsShowOnTheirFieldTags() =
        runComposeUiTest {
            val source =
                FakeCompanySource().apply {
                    createFailure =
                        ApiError.Problem(
                            400,
                            "VALIDATION_FAILED",
                            null,
                            listOf(
                                FieldError("cnpj", "INVALID_FORMAT", "x"),
                                FieldError("email", "INVALID_FORMAT", "E-mail inválido."),
                                FieldError("billingEmail", "INVALID_FORMAT", "Cobrança inválida."),
                                FieldError("phone", "INVALID_FORMAT", "Telefone inválido."),
                                FieldError("creditLimit", "INVALID_FORMAT", "Limite inválido."),
                            ),
                        )
                }
            screen(source)
            press("company-new")
            type("field-legalName", "Nova Ltda")
            type("field-cnpj", VALID_CNPJ)
            press("company-save")

            onNodeWithTag("error-cnpj", useUnmergedTree = true).assertTextEquals("CNPJ inválido.")
            onNodeWithTag("error-email", useUnmergedTree = true).assertTextEquals("E-mail inválido.")
            onNodeWithTag("error-billingEmail", useUnmergedTree = true).assertTextEquals("Cobrança inválida.")
            onNodeWithTag("error-phone", useUnmergedTree = true).assertTextEquals("Telefone inválido.")
            onNodeWithTag("error-creditLimit", useUnmergedTree = true).assertTextEquals("Limite inválido.")
            assertTrue(exists("company-dialog"))
        }

    @Test
    fun editLoadsTheCompanySavesWithItsEtagAndRefreshesTheList() =
        runComposeUiTest {
            val source = source()
            screen(source)
            press("company-edit-0")
            assertTrue(exists("company-dialog"))
            onNodeWithText("Acme Ltda").assertExists()

            type("field-legalName", " Novo")
            press("company-save")

            assertEquals(
                "\"1\"",
                source.updated
                    .single()
                    .first.etag,
            )
            assertFalse(exists("company-dialog"))
            assertTrue(source.searchCalls.size >= 2)
        }

    @Test
    fun deactivateAsksThenDeactivatesAndReactivateIsOffered() =
        runComposeUiTest {
            val source = source()
            screen(source)
            press("company-edit-0")
            assertFalse(exists("company-reactivate"))

            press("company-deactivate")
            onNodeWithTag("company-deactivate-question").assertTextEquals(
                "Desativar a empresa? Ela deixa de aparecer como pagadora e não pode ser vinculada a novos perfis.",
            )
            assertTrue(source.deactivateCalls.isEmpty())
            press("company-deactivate-confirm")

            assertEquals(1, source.deactivateCalls.size)
            onNodeWithText("Empresa desativada.").assertExists()
            assertFalse(exists("company-deactivate"))
            press("company-reactivate")
            assertEquals(1, source.reactivateCalls.size)
            assertTrue(exists("company-deactivate"))
        }

    @Test
    fun notFoundOnEditClosesTheDialogAndShowsTheMessageInTheList() =
        runComposeUiTest {
            val source = source()
            screen(source)
            press("company-edit-0")
            source.updateFailures += ApiError.Problem(404, "COMPANY_NOT_FOUND", null, emptyList())
            press("company-save")

            assertFalse(exists("company-dialog"))
            onNodeWithTag("company-notice").assertTextEquals("A empresa não foi encontrada.")
        }
}
