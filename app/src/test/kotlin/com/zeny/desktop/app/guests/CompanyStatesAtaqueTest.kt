package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CompanyEdit
import com.zeny.desktop.core.facade.CompanyVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.CompanyResponse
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
private const val MANAGE = "guests.companies.manage"
private const val ALPHANUMERIC_CNPJ = "12ABC34501DE35"

/**
 * Uma porta com estado: a busca respeita o filtro de situação e as escritas mudam a empresa guardada, como o servidor.
 * Cada escrita pode ser presa num portão para o teste soltá-la depois.
 */
private class LedgerSource(
    initial: List<CompanyResponse>,
) : CompanySource {
    val stored = initial.associateBy { it.id.toString() }.toMutableMap()
    val etags = initial.associate { it.id.toString() to "\"1\"" }.toMutableMap()
    var counter = 1
    val updates = mutableListOf<Pair<CompanyVersion, CompanyEdit>>()
    val deactivations = mutableListOf<String>()
    val reactivations = mutableListOf<String>()
    var lifecycleGate: CompletableDeferred<Unit>? = null
    var updateGate: CompletableDeferred<Unit>? = null
    var lifecycleFailure: ApiError? = null

    override suspend fun search(
        name: String?,
        cnpj: String?,
        active: Boolean?,
        cursor: String?,
    ): Page<CompanyResponse> = Page(stored.values.filter { active == null || it.active == active }, null)

    override suspend fun profile(id: String): CompanyVersion = CompanyVersion(stored.getValue(id), etags.getValue(id))

    override suspend fun create(edit: CompanyEdit): CompanyVersion = error("não usado")

    override suspend fun update(
        current: CompanyVersion,
        edit: CompanyEdit,
    ): CompanyVersion {
        updates += current to edit
        updateGate?.await()
        return write(current.company.copy(legalName = edit.legalName))
    }

    override suspend fun deactivate(id: String): CompanyVersion {
        deactivations += id
        lifecycleGate?.await()
        lifecycleFailure?.let { throw it }
        return write(stored.getValue(id).copy(active = false))
    }

    override suspend fun reactivate(id: String): CompanyVersion {
        reactivations += id
        lifecycleGate?.await()
        lifecycleFailure?.let { throw it }
        return write(stored.getValue(id).copy(active = true))
    }

    private fun write(next: CompanyResponse): CompanyVersion {
        val id = next.id.toString()
        stored[id] = next
        etags[id] = "\"${++counter}\""
        return CompanyVersion(next, etags.getValue(id))
    }
}

/**
 * Ataque do testador (M5 E04) aos estados da aba Empresas: a situação com o filtro "Ativas", o CNPJ alfanumérico na
 * edição, escritas concorrentes no mesmo diálogo, salvar depois de um resultado desconhecido e fechar no meio de uma
 * escrita.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CompanyStatesAtaqueTest {
    private val changed = mutableListOf<CompanyResponse>()
    private val gone = mutableListOf<String>()

    private fun TestScope.editing(
        source: CompanySource,
        id: String,
    ) = CompanyFormState(source, id, setOf(READ, MANAGE), backgroundScope, { changed += it }, { gone += it })

    private fun CompanyFormState.type(
        name: String,
        text: String,
    ) = form.fields.first { it.name == name }.onChange(text)

    private fun CompanyFormState.text(name: String) = form.fields.first { it.name == name }.text

    private fun CompanyFormState.error(name: String): String? {
        val field = form.fields.first { it.name == name }
        field.onBlur()
        return field.error
    }

    @Test
    fun deactivatingWithTheActiveFilterTakesTheRowOutOfTheList() =
        runTest {
            val acme = company(legalName = "Acme Ltda")
            val other = company(legalName = "Outra Ltda", cnpj = OTHER_CNPJ)
            val source = LedgerSource(listOf(acme, other))
            val search = CompanySearchState(source, setOf(READ, MANAGE), backgroundScope)
            search.start()
            runCurrent()
            assertEquals(2, search.results.size)

            val form =
                CompanyFormState(
                    source,
                    acme.id.toString(),
                    setOf(READ, MANAGE),
                    backgroundScope,
                    { search.refresh() },
                    { },
                )
            runCurrent()
            form.askDeactivate()
            form.confirmDeactivate()
            runCurrent()

            assertEquals(CompanyFilter.ACTIVE, search.filter)
            assertEquals(listOf("Outra Ltda"), search.results.map { it.name })
            assertEquals(false, form.active)
            assertEquals("Empresa desativada.", form.message)
        }

    @Test
    fun reactivatingWithTheInactiveFilterTakesTheRowOutOfTheList() =
        runTest {
            val old = company(legalName = "Velha Ltda", active = false)
            val source = LedgerSource(listOf(old))
            val search = CompanySearchState(source, setOf(READ, MANAGE), backgroundScope)
            search.selectFilter(CompanyFilter.INACTIVE)
            runCurrent()
            assertEquals(1, search.results.size)

            val form =
                CompanyFormState(source, old.id.toString(), setOf(READ, MANAGE), backgroundScope, { search.refresh() })
            runCurrent()
            form.reactivate()
            runCurrent()

            assertEquals(CompanyFilter.INACTIVE, search.filter)
            assertTrue(search.results.isEmpty())
            assertTrue(search.searched)
        }

    @Test
    fun editingACompanyWithAnAlphanumericCnpjKeepsItAndSendsTheReadEtag() =
        runTest {
            val read = company(legalName = "Acme Ltda", cnpj = ALPHANUMERIC_CNPJ)
            val source = LedgerSource(listOf(read))
            val id = read.id.toString()
            val state = editing(source, id)
            runCurrent()

            assertEquals(ALPHANUMERIC_CNPJ, state.text("cnpj"), "o alfanumérico aparece como veio")
            assertNull(state.error("cnpj"))
            state.type("legalName", "Acme Nova Ltda")
            state.save()
            runCurrent()

            val (sentVersion, sentEdit) = source.updates.single()
            assertEquals("\"1\"", sentVersion.etag)
            assertEquals(ALPHANUMERIC_CNPJ, sentEdit.cnpj)
            assertTrue(state.saved)
        }

    @Test
    fun editingAnAlphanumericCnpjTypedInLowercaseIsSentUppercase() =
        runTest {
            val read = company(legalName = "Acme Ltda", cnpj = ALPHANUMERIC_CNPJ)
            val source = LedgerSource(listOf(read))
            val state = editing(source, read.id.toString())
            runCurrent()
            state.type("cnpj", "12.abc.345/01de-35")
            state.save()
            runCurrent()

            val sentEdit = source.updates.single().second
            assertEquals(ALPHANUMERIC_CNPJ, sentEdit.cnpj)
        }

    @Test
    fun cnpjWithBadCheckDigitsOrBadCharactersOrUnpunctuatedCpfIsRefusedLocally() =
        runTest {
            val read = company(legalName = "Acme Ltda")
            val source = LedgerSource(listOf(read))
            val state = editing(source, read.id.toString())
            runCurrent()
            val refused =
                mapOf(
                    "12ABC34501DE36" to "CNPJ inválido.",
                    "12ABC34501DE3!" to "CNPJ inválido.",
                    "12ABC34501DE" to "CNPJ inválido.",
                    "52998224725" to "Informe um CNPJ.",
                    "00000000000000" to "CNPJ inválido.",
                )
            refused.forEach { (typed, message) ->
                state.type("cnpj", typed)
                assertEquals(message, state.error("cnpj"), "para '$typed'")
                state.save()
                runCurrent()
            }
            assertTrue(source.updates.isEmpty(), "nada vai à rede")
        }

    @Test
    fun deactivateAndReactivateDoNothingWhileAWriteIsInFlight() =
        runTest {
            val read = company(legalName = "Acme Ltda")
            val source = LedgerSource(listOf(read)).apply { updateGate = CompletableDeferred() }
            val state = editing(source, read.id.toString())
            runCurrent()
            state.askDeactivate()
            assertTrue(state.confirmingDeactivate)

            state.save()
            runCurrent()
            assertTrue(state.busy)
            state.confirmDeactivate()
            state.askDeactivate()
            state.reactivate()
            state.save()
            runCurrent()

            assertTrue(source.deactivations.isEmpty(), "desativar com escrita em voo não chama a porta")
            assertTrue(source.reactivations.isEmpty())
            assertEquals(1, source.updates.size, "salvar com escrita em voo não duplica o PUT")
            source.updateGate!!.complete(Unit)
            runCurrent()
            assertTrue(state.saved)
            assertEquals(1, source.updates.size)
        }

    @Test
    fun saveAndSecondLifecycleDoNothingWhileADeactivateIsInFlight() =
        runTest {
            val read = company(legalName = "Acme Ltda")
            val source = LedgerSource(listOf(read)).apply { lifecycleGate = CompletableDeferred() }
            val state = editing(source, read.id.toString())
            runCurrent()
            state.askDeactivate()
            state.confirmDeactivate()
            runCurrent()
            assertTrue(state.busy)

            state.confirmDeactivate()
            state.reactivate()
            state.save()
            runCurrent()

            assertEquals(1, source.deactivations.size)
            assertTrue(source.reactivations.isEmpty())
            assertTrue(source.updates.isEmpty())
            source.lifecycleGate!!.complete(Unit)
            runCurrent()
            assertEquals(false, state.active)
        }

    @Test
    fun saveRightAfterAnUnknownLifecycleResultUsesTheEtagOfTheReread() =
        runTest {
            val read = company(legalName = "Acme Ltda")
            val source =
                LedgerSource(listOf(read)).apply { lifecycleFailure = ApiError.Network(RuntimeException("x")) }
            val id = read.id.toString()
            val state = editing(source, id)
            runCurrent()

            // A mudança chegou ao servidor, mas a resposta se perdeu: a versão guardada é a da releitura.
            source.stored[id] = read.copy(active = false)
            source.etags[id] = "\"77\""
            state.askDeactivate()
            state.confirmDeactivate()
            runCurrent()

            assertEquals("Não foi possível confirmar a alteração.", state.message)
            assertEquals(false, state.active)
            assertEquals(listOf(read.copy(active = false)), changed)
            assertTrue(state.canSave)

            state.save()
            runCurrent()
            val sentVersion = source.updates.single().first
            assertEquals("\"77\"", sentVersion.etag)
        }

    @Test
    fun closingInTheMiddleOfAnUpdateLeavesNothingBehind() =
        runTest {
            val read = company(legalName = "Acme Ltda")
            val source = LedgerSource(listOf(read)).apply { updateGate = CompletableDeferred() }
            val state = editing(source, read.id.toString())
            runCurrent()
            state.save()
            runCurrent()
            assertTrue(state.busy)

            state.close()
            source.updateGate!!.complete(Unit)
            runCurrent()

            assertFalse(state.saved)
            assertFalse(state.busy)
            assertFalse(state.canSave)
            assertTrue(changed.isEmpty(), "ninguém é avisado de uma escrita que o diálogo já esqueceu")
            assertTrue(gone.isEmpty())
            state.save()
            runCurrent()
            assertEquals(1, source.updates.size)
        }

    @Test
    fun closingInTheMiddleOfADeactivateLeavesNothingBehind() =
        runTest {
            val read = company(legalName = "Acme Ltda")
            val source = LedgerSource(listOf(read)).apply { lifecycleGate = CompletableDeferred() }
            val state = editing(source, read.id.toString())
            runCurrent()
            state.askDeactivate()
            state.confirmDeactivate()
            runCurrent()
            assertTrue(state.busy)

            state.close()
            source.lifecycleGate!!.complete(Unit)
            runCurrent()

            assertTrue(changed.isEmpty())
            assertNull(state.message)
            assertFalse(state.busy)
        }
}
