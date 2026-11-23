package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val MASKED_CPF = "***.456.789-**"
private const val FULL_CPF = "12345678909"

@OptIn(ExperimentalCoroutinesApi::class)
class GuestSearchStateTest {
    private fun TestScope.state(
        source: FakeGuestSource = FakeGuestSource(),
        permissions: Set<String> = setOf(READ),
    ) = GuestSearchState(source, permissions, backgroundScope)

    @Test
    fun resultsShowOnlyTheMaskedNumber() =
        runTest {
            val maria =
                guest(fullName = "Maria Teste", documents = listOf(GuestDocumentResponse.Type.CPF to MASKED_CPF))
            val source = FakeGuestSource().apply { namePages[null] = Page(listOf(maria), null) }
            val state = state(source)
            state.name = "  Maria "
            state.searchByName()
            runCurrent()

            assertEquals(listOf<Pair<String, String?>>("Maria" to null), source.nameCalls)
            val row = state.results.single()
            assertEquals(maria.id.toString(), row.id)
            assertEquals("Maria Teste", row.name)
            assertEquals("CPF $MASKED_CPF", row.documents)
            assertFalse(state.hasMore)
            assertFalse(state.searching)
            assertNull(state.error)
        }

    @Test
    fun shortNameIsNotSentAndShowsHint() =
        runTest {
            val source = FakeGuestSource()
            val state = state(source)
            state.name = " M "
            state.searchByName()
            runCurrent()

            assertTrue(source.nameCalls.isEmpty())
            assertEquals("Digite ao menos 2 letras do nome.", state.nameHint)
            assertTrue(state.results.isEmpty())
        }

    @Test
    fun loadMoreAsksTheNextCursorAndAppends() =
        runTest {
            val first = guest(fullName = "Maria Um")
            val second = guest(fullName = "Maria Dois")
            val source =
                FakeGuestSource().apply {
                    namePages[null] = Page(listOf(first), "c-2")
                    namePages["c-2"] = Page(listOf(second, first), null)
                }
            val state = state(source)
            state.name = "Maria"
            state.searchByName()
            runCurrent()
            assertTrue(state.hasMore)

            state.loadMore()
            runCurrent()

            assertEquals(listOf<Pair<String, String?>>("Maria" to null, "Maria" to "c-2"), source.nameCalls)
            assertEquals(listOf("Maria Um", "Maria Dois"), state.results.map { it.name })
            assertFalse(state.hasMore)
        }

    @Test
    fun searchByDocumentSendsTypeNumberAndCountry() =
        runTest {
            val found = guest(documents = listOf(GuestDocumentResponse.Type.PASSPORT to "AB***56"))
            val source = FakeGuestSource().apply { byDocument = listOf(found) }
            val state = state(source)
            state.documentType = "PASSPORT"
            state.documentNumber = " AB123456 "
            state.issuingCountry = "ar"
            state.searchByDocument()
            runCurrent()

            val expected = listOf<Triple<String, String, String?>>(Triple("PASSPORT", "AB123456", "AR"))
            assertEquals(expected, source.documentCalls)
            assertEquals("Passaporte AB***56", state.results.single().documents)
        }

    @Test
    fun passportWithoutCountryIsNotSent() =
        runTest {
            val source = FakeGuestSource()
            val state = state(source)
            state.documentType = "PASSPORT"
            state.documentNumber = "AB123456"
            state.searchByDocument()
            runCurrent()

            assertTrue(source.documentCalls.isEmpty())
            assertEquals("Informe o país emissor.", state.countryError)
        }

    @Test
    fun invalidDocumentNumberGoesToTheField() =
        runTest {
            val source =
                FakeGuestSource().apply {
                    searchFailure =
                        ApiError.Problem(
                            400,
                            "DOCUMENT_NUMBER_INVALID",
                            "CPF inválido.",
                            listOf(FieldError("number", "DOCUMENT_NUMBER_INVALID", "CPF inválido.")),
                        )
                }
            val state = state(source)
            state.documentNumber = FULL_CPF
            state.searchByDocument()
            runCurrent()

            assertEquals("O número do documento é inválido.", state.numberError)
            assertNull(state.error)
            assertTrue(state.results.isEmpty())
        }

    @Test
    fun refusalShowsTheCatalogMessage() =
        runTest {
            val source =
                FakeGuestSource().apply { searchFailure = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList()) }
            val state = state(source)
            state.name = "Maria"
            state.searchByName()
            runCurrent()

            assertEquals("Você não tem permissão para esta ação.", state.error)
        }

    @Test
    fun withoutReadPermissionNothingIsSent() =
        runTest {
            val source = FakeGuestSource()
            val state = state(source, permissions = emptySet())
            state.name = "Maria"
            state.searchByName()
            state.documentNumber = FULL_CPF
            state.searchByDocument()
            runCurrent()

            assertFalse(state.canSearch)
            assertTrue(source.nameCalls.isEmpty())
            assertTrue(source.documentCalls.isEmpty())
        }

    @Test
    fun toStringHidesTheTypedNumber() =
        runTest {
            val state = state()
            state.documentNumber = FULL_CPF
            state.name = "Maria Teste"

            assertFalse(FULL_CPF in state.toString())
            assertFalse("Maria" in state.toString())
        }

    @Test
    fun refreshRedoesTheLastSearchByName() =
        runTest {
            val before = guest(fullName = "Maria Teste")
            val source = FakeGuestSource().apply { namePages[null] = Page(listOf(before), "c-2") }
            val state = state(source)
            state.name = "Maria"
            state.searchByName()
            runCurrent()
            state.name = "Outro nome digitado"
            source.namePages[null] = Page(listOf(before.copy(fullName = "Maria Nova", vip = true)), null)

            state.refresh()
            runCurrent()

            assertEquals(listOf<Pair<String, String?>>("Maria" to null, "Maria" to null), source.nameCalls)
            val row = state.results.single()
            assertEquals("Maria Nova", row.name)
            assertTrue(row.vip)
            assertFalse(state.hasMore)
            assertEquals("Outro nome digitado", state.name)
        }

    @Test
    fun refreshRedoesTheLastSearchByDocumentAndKeepsTheTypedNumber() =
        runTest {
            val source = FakeGuestSource().apply { byDocument = listOf(guest()) }
            val state = state(source)
            state.documentType = "PASSPORT"
            state.documentNumber = "AB123456"
            state.issuingCountry = "ar"
            state.searchByDocument()
            runCurrent()
            state.documentType = "CPF"
            state.documentNumber = FULL_CPF

            state.refresh()
            runCurrent()

            val sent = Triple<String, String, String?>("PASSPORT", "AB123456", "AR")
            assertEquals(listOf(sent, sent), source.documentCalls)
            assertEquals(FULL_CPF, state.documentNumber, "o número digitado saiu do campo")
            assertFalse(FULL_CPF in state.toString())
            assertFalse("AB123456" in state.toString())
        }

    @Test
    fun refreshWithoutASearchOrAfterARejectedOneDoesNothing() =
        runTest {
            val source = FakeGuestSource()
            val state = state(source)
            state.refresh()
            runCurrent()
            assertTrue(source.nameCalls.isEmpty())

            state.name = "Maria"
            state.searchByName()
            runCurrent()
            state.name = "M"
            state.searchByName()
            state.refresh()
            runCurrent()

            assertEquals(1, source.nameCalls.size, "refez uma busca que o usuário já trocou")
            assertEquals("Digite ao menos 2 letras do nome.", state.nameHint)

            state.close()
            state.refresh()
            runCurrent()
            assertEquals(1, source.nameCalls.size)
        }
}
