package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val CONCURRENT = "Outra operação mexeu neste registro ao mesmo tempo. Tente de novo."
private const val MASKED = "***.456.789-**"

private fun concurrentUpdate() = ApiError.Problem(409, "CONCURRENT_UPDATE", "detalhe cru do servidor", emptyList())

/**
 * Uma porta com portões que ignoram o cancelamento: a busca por documento espera o portão do número, e a busca por
 * nome, o do par nome e cursor. Só a geração do *state holder* descarta a resposta que chega tarde.
 */
private class SearchGates(
    val inner: FakeGuestSource = FakeGuestSource(),
) : GuestSource by inner {
    val documentGates = mutableMapOf<String, CompletableDeferred<List<GuestResponse>>>()
    val nameGates = mutableMapOf<Pair<String, String?>, CompletableDeferred<Page<GuestResponse>>>()

    override suspend fun searchByDocument(
        type: String,
        number: String,
        issuingCountry: String?,
    ): List<GuestResponse> {
        val gate = documentGates[number] ?: return inner.searchByDocument(type, number, issuingCountry)
        inner.documentCalls += Triple(type, number, issuingCountry)
        return withContext(NonCancellable) { gate.await() }
    }

    override suspend fun searchByName(
        name: String,
        cursor: String?,
    ): Page<GuestResponse> {
        val gate = nameGates[name to cursor] ?: return inner.searchByName(name, cursor)
        inner.nameCalls += name to cursor
        return withContext(NonCancellable) { gate.await() }
    }
}

/**
 * Ataque do testador (M5 E01, segunda rodada) à concorrência da área Hóspedes: o `409 CONCURRENT_UPDATE` nas escritas
 * do perfil, a resposta antiga da busca por documento e do `loadMore`, a escrita de documento contra a edição dos Dados
 * e o perfil ilegível (enum fora do contrato) na tela.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestConcurrencyAtaqueTest {
    private val maria = guest(fullName = "Maria Teste", documents = listOf(GuestDocumentResponse.Type.CPF to MASKED))
    private val documentId =
        maria.documents
            .single()
            .id
            .toString()

    private fun source() = FakeGuestSource().apply { profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"") }

    private fun TestScope.profile(source: GuestSource) =
        GuestProfileState(source, maria.id.toString(), setOf(READ, MANAGE), backgroundScope).also { runCurrent() }

    private fun TestScope.search(source: GuestSource) = GuestSearchState(source, setOf(READ), backgroundScope)

    // --- 409 CONCURRENT_UPDATE ---

    @Test
    fun concurrentUpdateOnEditKeepsTheTypedEditAndTheRetrySendsItWithTheSameVersion() =
        runTest {
            val source = source()
            source.updateFailures += concurrentUpdate()
            val profile = profile(source)
            profile.startEdit()
            val edit = assertNotNull(profile.edit)
            val fullName = edit.form.fields.first { it.name == "fullName" }
            fullName.onChange("Maria Digitada")
            edit.vip = true

            edit.save()
            runCurrent()

            assertEquals(CONCURRENT, edit.message)
            assertFalse("CONCURRENT_UPDATE" in edit.message.orEmpty(), edit.message)
            assertFalse("detalhe cru" in edit.message.orEmpty(), edit.message)
            val kept = edit.form.fields.first { it.name == "fullName" }
            assertEquals("Maria Digitada", kept.text)
            assertTrue(edit.vip, "o vip marcado se perdeu")
            assertTrue(edit.canSave, "sem nova tentativa depois do 409")
            assertEquals(1, source.profileCalls.size, "o 409 releu o perfil como se fosse o 412")
            assertEquals("\"1\"", profile.version?.etag)

            edit.save()
            runCurrent()

            assertEquals(2, source.updateCalls.size)
            val (sent, typed) = source.updateCalls.last()
            assertEquals("\"1\"", sent.etag)
            assertEquals("Maria Digitada", typed.fullName)
            assertTrue(typed.vip)
            assertNull(profile.edit, "o sucesso da nova tentativa não fechou a edição")
            assertEquals("\"2\"", profile.version?.etag)
        }

    @Test
    fun concurrentUpdateOnAddKeepsTheDraftAndTheRetryAdds() =
        runTest {
            val source = source()
            val profile = profile(source)
            profile.selectTab(GuestTab.DOCUMENTS)
            val documents = profile.documents
            documents.draftType = "PASSPORT"
            documents.draftNumber = "AB123456"
            documents.draftCountry = "AR"
            source.documentFailure = concurrentUpdate()

            documents.add()
            runCurrent()

            assertEquals(CONCURRENT, documents.error)
            assertNull(documents.numberError)
            assertNull(documents.countryError)
            assertEquals("AB123456", documents.draftNumber, "o número digitado se perdeu no 409")
            assertEquals("AR", documents.draftCountry)
            assertFalse(documents.busy)
            assertTrue(documents.canManage, "sem nova tentativa depois do 409")
            assertEquals("\"1\"", profile.version?.etag, "o 409 trocou a versão guardada")

            documents.add()
            runCurrent()

            assertEquals(2, source.addCalls.size)
            assertNull(documents.error)
            assertEquals("\"2\"", profile.version?.etag)
            assertEquals(
                2,
                profile.version
                    ?.guest
                    ?.documents
                    ?.size,
            )
        }

    @Test
    fun concurrentUpdateOnRemoveKeepsTheDocumentAndTheRetryRemoves() =
        runTest {
            val source = source()
            val profile = profile(source)
            profile.selectTab(GuestTab.DOCUMENTS)
            val documents = profile.documents
            source.documentFailure = concurrentUpdate()

            documents.remove(documentId)
            documents.confirmRemoval()
            runCurrent()

            assertEquals(CONCURRENT, documents.error)
            val listed = profile.version?.guest?.documents
            assertEquals(listOf(documentId), listed?.map { it.id.toString() })
            assertTrue(documents.canManage)

            documents.remove(documentId)
            documents.confirmRemoval()
            runCurrent()

            assertEquals(2, source.removeCalls.size)
            assertNull(documents.error)
            assertEquals(
                emptyList(),
                profile.version
                    ?.guest
                    ?.documents,
            )
        }

    // --- respostas antigas na busca ---

    @Test
    fun staleDocumentResponseNeverReplacesTheNewerDocumentSearch() =
        runTest {
            val gated = SearchGates()
            gated.documentGates["11111111111"] = CompletableDeferred()
            val state = search(gated)
            state.documentNumber = "11111111111"
            state.searchByDocument()
            runCurrent()
            assertTrue(state.searching)

            gated.inner.byDocument = listOf(guest(fullName = "Joana Nova"))
            state.documentNumber = "22222222222"
            state.searchByDocument()
            runCurrent()
            assertEquals(listOf("Joana Nova"), state.results.map { it.name })

            gated.documentGates.getValue("11111111111").complete(listOf(guest(fullName = "Maria Antiga")))
            runCurrent()

            assertEquals(listOf("Joana Nova"), state.results.map { it.name })
            assertFalse(state.searching)
            assertNull(state.error)
        }

    @Test
    fun staleDocumentResponseNeverReplacesANewerNameSearch() =
        runTest {
            val gated = SearchGates()
            gated.documentGates["11111111111"] = CompletableDeferred()
            val state = search(gated)
            state.documentNumber = "11111111111"
            state.searchByDocument()
            runCurrent()

            gated.inner.namePages[null] = Page(listOf(guest(fullName = "Joana Nova")), "c2")
            state.name = "Joana"
            state.searchByName()
            runCurrent()

            gated.documentGates.getValue("11111111111").complete(listOf(guest(fullName = "Maria Antiga")))
            runCurrent()

            assertEquals(listOf("Joana Nova"), state.results.map { it.name })
            assertTrue(state.hasMore, "a resposta antiga apagou o cursor da busca por nome")
        }

    @Test
    fun staleLoadMoreNeverAppendsToTheNewerSearch() =
        runTest {
            val gated = SearchGates()
            val state = search(gated)
            gated.inner.namePages[null] = Page(listOf(guest(fullName = "Maria Um")), "c-maria")
            state.name = "Maria"
            state.searchByName()
            runCurrent()
            assertTrue(state.hasMore)

            gated.nameGates["Maria" to "c-maria"] = CompletableDeferred()
            state.loadMore()
            runCurrent()
            assertTrue(state.searching)

            gated.inner.namePages[null] = Page(listOf(guest(fullName = "Joana Nova")), null)
            state.name = "Joana"
            state.searchByName()
            runCurrent()
            assertEquals(listOf("Joana Nova"), state.results.map { it.name })

            gated.nameGates
                .getValue("Maria" to "c-maria")
                .complete(Page(listOf(guest(fullName = "Maria Dois")), "c-maria-3"))
            runCurrent()

            assertEquals(listOf("Joana Nova"), state.results.map { it.name })
            assertFalse(state.hasMore, "o cursor da página antiga passou a valer na busca nova")
            assertFalse(state.searching)
        }

    @Test
    fun staleLoadMoreFailureNeverShowsOverTheNewerSearch() =
        runTest {
            val gated = SearchGates()
            val state = search(gated)
            gated.inner.namePages[null] = Page(listOf(guest(fullName = "Maria Um")), "c-maria")
            state.name = "Maria"
            state.searchByName()
            runCurrent()

            val gate = CompletableDeferred<Page<GuestResponse>>()
            gated.nameGates["Maria" to "c-maria"] = gate
            state.loadMore()
            runCurrent()

            gated.inner.namePages[null] = Page(listOf(guest(fullName = "Joana Nova")), null)
            state.name = "Joana"
            state.searchByName()
            runCurrent()

            gate.completeExceptionally(ApiError.Problem(403, "ACCESS_DENIED", null, emptyList()))
            runCurrent()

            assertNull(state.error)
            assertEquals(listOf("Joana Nova"), state.results.map { it.name })
        }

    // --- escrita de documento contra a edição dos Dados ---

    /**
     * Acrescentar e retirar sobem o `ETag`. Com a escrita em voo, "Editar" não abre (nem trocando para a aba Dados);
     * terminada a escrita, a edição abre e salva com o `If-Match` novo, uma vez só.
     */
    private fun TestScope.assertEditWaitsForTheDocumentWrite(write: (GuestDocumentsState) -> Unit) {
        val source = source()
        val profile = profile(source)
        profile.selectTab(GuestTab.DOCUMENTS)
        val documents = profile.documents
        val gate = CompletableDeferred<Unit>()
        source.writeGate = gate
        write(documents)
        runCurrent()
        assertTrue(documents.busy, "a escrita de documento não ficou em voo")

        profile.selectTab(GuestTab.DATA)
        assertFalse(profile.canEdit, "Editar disponível com a escrita de documento em voo")
        profile.startEdit()
        assertNull(profile.edit, "a edição abriu com a escrita de documento em voo")

        gate.complete(Unit)
        runCurrent()
        assertFalse(documents.busy)
        assertEquals("\"2\"", profile.version?.etag)
        assertTrue(profile.canEdit, "Editar não voltou depois da escrita")

        profile.startEdit()
        assertNotNull(profile.edit, "a edição não abriu depois da escrita").save()
        runCurrent()

        assertEquals(listOf("\"2\""), source.updateCalls.map { it.first.etag })
        assertNull(profile.edit, "o salvamento não terminou")
        assertEquals("\"3\"", profile.version?.etag)
    }

    @Test
    fun editOpenedWhileADocumentWriteIsInFlightNeverSavesOverTheOldVersion() =
        runTest {
            assertEditWaitsForTheDocumentWrite { documents ->
                documents.draftType = "RG"
                documents.draftNumber = "123456789"
                documents.add()
            }
        }

    @Test
    fun editOpenedWhileARemovalIsInFlightNeverSavesOverTheOldVersion() =
        runTest {
            assertEditWaitsForTheDocumentWrite { documents ->
                documents.remove(documentId)
                documents.confirmRemoval()
            }
        }

    // --- perfil ilegível (enum fora do contrato fechado) ---

    @Test
    fun incompatibleProfileShowsTheErrorWithoutVersionNorEdit() =
        runTest {
            val source = source()
            source.profileFailure = ApiError.IncompatibleResponse(IllegalStateException("status desconhecido"))
            val profile = profile(source)

            assertNull(profile.version)
            assertFalse(profile.loading)
            assertEquals(
                "O servidor respondeu num formato que esta versão do app não reconhece. Atualize o app.",
                profile.error,
            )
            assertFalse(profile.canEdit)
            profile.startEdit()
            assertNull(profile.edit)
            assertFalse(profile.documents.canManage)
            assertFalse(profile.documents.canReveal)
        }
}
