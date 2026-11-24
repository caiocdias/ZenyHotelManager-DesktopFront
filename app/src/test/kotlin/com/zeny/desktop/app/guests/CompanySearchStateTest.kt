package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Page
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "guests.companies.read"

@OptIn(ExperimentalCoroutinesApi::class)
class CompanySearchStateTest {
    private fun TestScope.state(
        source: FakeCompanySource = FakeCompanySource(),
        permissions: Set<String> = setOf(READ),
    ) = CompanySearchState(source, permissions, backgroundScope)

    @Test
    fun tabIsOfferedOnlyWithCompaniesRead() {
        assertTrue(CompanySearchState.offered(setOf(READ)))
        assertFalse(CompanySearchState.offered(setOf("guests.companies.manage", "guests.profiles.read")))
        assertFalse(CompanySearchState.offered(emptySet()))
    }

    @Test
    fun withoutReadNothingGoesToTheServer() =
        runTest {
            val source = FakeCompanySource()
            val state = state(source, emptySet())
            state.start()
            state.search()
            runCurrent()

            assertTrue(source.searchCalls.isEmpty())
            assertFalse(state.canSearch)
        }

    @Test
    fun startListsTheActiveOnesWithoutFilters() =
        runTest {
            val acme = company(legalName = "Acme Ltda", tradeName = "Acme")
            val source = FakeCompanySource().apply { pages[null] = Page(listOf(acme), null) }
            val state = state(source)
            state.start()
            runCurrent()

            assertEquals(listOf(SearchCall(null, null, true, null)), source.searchCalls)
            assertEquals(CompanyFilter.ACTIVE, state.filter)
            val row = state.results.single()
            assertEquals("Acme", row.name)
            assertEquals("11.222.333/0001-81", row.cnpj)
            assertTrue(row.active)
            assertFalse("Acme" in row.toString())
        }

    @Test
    fun rowShowsTheLegalNameWithoutTradeNameAndMarksTheInactive() =
        runTest {
            val gone = company(legalName = "Velha Ltda", active = false)
            val source = FakeCompanySource().apply { pages[null] = Page(listOf(gone), null) }
            val state = state(source)
            state.selectFilter(CompanyFilter.ALL)
            runCurrent()

            assertEquals(SearchCall(null, null, null, null), source.searchCalls.single())
            assertEquals("Velha Ltda", state.results.single().name)
            assertFalse(state.results.single().active)
        }

    @Test
    fun inactiveFilterSendsActiveFalse() =
        runTest {
            val source = FakeCompanySource()
            val state = state(source)
            state.selectFilter(CompanyFilter.INACTIVE)
            runCurrent()

            assertEquals(false, source.searchCalls.single().active)
        }

    @Test
    fun shortNameListsWithoutTheNameFilter() =
        runTest {
            val source = FakeCompanySource()
            val state = state(source)
            state.name = " A "
            state.search()
            runCurrent()

            assertEquals(listOf(SearchCall(null, null, true, null)), source.searchCalls)
            assertNull(state.error)
        }

    @Test
    fun createdCompanyAppearsEvenWhenThePreviousFilterWouldHideIt() =
        runTest {
            val created = company(legalName = "Nova Ltda", cnpj = OTHER_CNPJ)
            val source = FakeCompanySource().apply { pages[null] = Page(listOf(created), null) }
            val state = state(source)
            state.name = "Acme"
            state.cnpj = "11.222.333/0001-81"
            state.selectFilter(CompanyFilter.INACTIVE)
            runCurrent()
            source.searchCalls.clear()

            state.showCreated(created)
            runCurrent()

            assertEquals(listOf(SearchCall(null, OTHER_CNPJ, null, null)), source.searchCalls)
            assertEquals(CompanyFilter.ALL, state.filter)
            assertEquals("", state.name)
            assertEquals("11.444.777/0001-61", state.cnpj)
            assertEquals(listOf("Nova Ltda"), state.results.map { it.name })

            source.searchCalls.clear()
            state.refresh()
            runCurrent()
            assertEquals(listOf(SearchCall(null, OTHER_CNPJ, null, null)), source.searchCalls)
        }

    @Test
    fun nameFilterIsTrimmed() =
        runTest {
            val source = FakeCompanySource()
            val state = state(source)
            state.name = "  Acme "
            state.search()
            runCurrent()

            assertEquals("Acme", source.searchCalls.single().name)
        }

    @Test
    fun cnpjFilterIsSentWithoutPunctuation() =
        runTest {
            val source = FakeCompanySource()
            val state = state(source)
            state.cnpj = "11.222.333/0001-81"
            state.search()
            runCurrent()

            assertEquals(VALID_CNPJ, source.searchCalls.single().cnpj)
        }

    @Test
    fun invalidCnpjFilterIsRefusedLocally() =
        runTest {
            val source = FakeCompanySource()
            val state = state(source)

            state.cnpj = "11.222.333/0001"
            state.search()
            runCurrent()
            assertEquals("CNPJ inválido.", state.cnpjError)

            state.cnpj = "11222333000182"
            state.search()
            runCurrent()
            assertEquals("CNPJ inválido.", state.cnpjError)

            state.cnpj = "529.982.247-25"
            state.search()
            runCurrent()
            assertEquals("Informe um CNPJ.", state.cnpjError)

            assertTrue(source.searchCalls.isEmpty())
            assertTrue(state.results.isEmpty())
        }

    @Test
    fun loadMoreAsksTheNextCursorAndAppendsWithoutRepeating() =
        runTest {
            val first = company(legalName = "Um Ltda")
            val second = company(legalName = "Dois Ltda", cnpj = OTHER_CNPJ)
            val source =
                FakeCompanySource().apply {
                    pages[null] = Page(listOf(first), "c-2")
                    pages["c-2"] = Page(listOf(second, first), null)
                }
            val state = state(source)
            state.start()
            runCurrent()
            assertTrue(state.hasMore)

            state.loadMore()
            runCurrent()

            assertEquals("c-2", source.searchCalls.last().cursor)
            assertEquals(listOf("Um Ltda", "Dois Ltda"), state.results.map { it.name })
            assertFalse(state.hasMore)
        }

    @Test
    fun staleSearchIsDiscarded() =
        runTest {
            val old = company(legalName = "Antiga Ltda")
            val fresh = company(legalName = "Nova Ltda", cnpj = OTHER_CNPJ)
            val source = FakeCompanySource().apply { pages[null] = Page(listOf(old), null) }
            val gate = CompletableDeferred<Unit>()
            source.searchGate = gate
            val state = state(source)
            state.name = "Antiga"
            state.search()
            runCurrent()

            source.searchGate = null
            source.pages[null] = Page(listOf(fresh), null)
            state.name = "Nova"
            state.search()
            runCurrent()
            gate.complete(Unit)
            runCurrent()

            assertEquals(listOf("Nova Ltda"), state.results.map { it.name })
            assertFalse(state.searching)
        }

    @Test
    fun failureShowsTheCatalogMessage() =
        runTest {
            val source = FakeCompanySource().apply { searchFailure = ApiError.Network(RuntimeException("x")) }
            val state = state(source)
            state.start()
            runCurrent()

            assertEquals("Não foi possível falar com o servidor. Confira o endereço e a rede.", state.error)
            assertFalse(state.searched)
        }

    @Test
    fun refreshRepeatsTheLastSearchAsItWasSent() =
        runTest {
            val source = FakeCompanySource()
            val state = state(source)
            state.name = "Acme"
            state.search()
            runCurrent()
            state.name = "outra coisa"

            state.refresh()
            runCurrent()

            assertEquals(listOf("Acme", "Acme"), source.searchCalls.map { it.name })
        }

    @Test
    fun closeCancelsTheSearchInFlight() =
        runTest {
            val source = FakeCompanySource().apply { searchGate = CompletableDeferred() }
            val state = state(source)
            state.start()
            runCurrent()
            state.close()
            state.refresh()
            runCurrent()

            assertEquals(1, source.searchCalls.size)
            assertTrue(state.results.isEmpty())
        }

    @Test
    fun toStringDoesNotShowWhatWasTyped() =
        runTest {
            val state = state()
            state.name = "Segredo SA"
            state.cnpj = VALID_CNPJ

            assertFalse("Segredo" in state.toString())
            assertFalse(VALID_CNPJ in state.toString())
        }
}
