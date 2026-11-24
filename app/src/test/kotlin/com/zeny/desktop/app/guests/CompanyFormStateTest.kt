package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.CompanyVersion
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.model.CompanyResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val READ = "guests.companies.read"
private const val MANAGE = "guests.companies.manage"
private const val CHANGED_BY_OTHER =
    "A empresa foi alterada por outra pessoa. Os dados foram recarregados; confira e salve de novo."
private const val ALPHANUMERIC_CNPJ = "12ABC34501DE35"

private fun problem(
    status: Int,
    code: String?,
    vararg fields: FieldError,
) = ApiError.Problem(status, code, null, fields.toList())

@OptIn(ExperimentalCoroutinesApi::class)
class CompanyFormStateTest {
    private val changed = mutableListOf<CompanyResponse>()
    private val gone = mutableListOf<String>()

    private fun TestScope.creating(
        source: FakeCompanySource = FakeCompanySource(),
        permissions: Set<String> = setOf(READ, MANAGE),
    ) = CompanyFormState(source, null, permissions, backgroundScope, { changed += it }, { gone += it })

    private fun TestScope.editing(
        source: FakeCompanySource,
        id: String,
        permissions: Set<String> = setOf(READ, MANAGE),
    ) = CompanyFormState(source, id, permissions, backgroundScope, { changed += it }, { gone += it })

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

    private fun CompanyFormState.fillRequired() {
        type("legalName", "Acme Ltda")
        type("cnpj", "11.222.333/0001-81")
    }

    private fun stored(
        source: FakeCompanySource,
        base: CompanyResponse = company(legalName = "Acme Ltda", email = "a@acme.com", creditLimit = "1500.50"),
        etag: String = "\"7\"",
    ): String {
        val id = base.id.toString()
        source.versions[id] = CompanyVersion(base, etag)
        return id
    }

    @Test
    fun createAndEditAreOfferedOnlyWithManage() =
        runTest {
            assertTrue(CompanyFormState.manages(setOf(READ, MANAGE)))
            assertFalse(CompanyFormState.manages(setOf(READ)))
            val source = FakeCompanySource()
            val state = creating(source, setOf(READ))
            state.fillRequired()
            state.save()
            runCurrent()

            assertFalse(state.canSave)
            assertTrue(source.created.isEmpty())
        }

    @Test
    fun cnpjIsNormalizedAndValidatedBeforeTheNetwork() =
        runTest {
            val source = FakeCompanySource()
            val state = creating(source)
            state.type("legalName", "Acme Ltda")

            // Inválidos: nada vai à rede e o erro fica no campo.
            val refused =
                mapOf(
                    "" to "Informe um CNPJ.",
                    "   " to "Informe um CNPJ.",
                    "11.222.333/0001-82" to "CNPJ inválido.",
                    "1122233300018" to "CNPJ inválido.",
                    "112223330001811" to "CNPJ inválido.",
                    "529.982.247-25" to "Informe um CNPJ.",
                )
            refused.forEach { (typed, message) ->
                state.type("cnpj", typed)
                assertEquals(message, state.error("cnpj"), "para '$typed'")
                state.save()
                runCurrent()
            }
            assertTrue(source.created.isEmpty())

            // Válidos: pontuação, espaços e minúsculas do alfanumérico.
            listOf(
                "11.222.333/0001-81" to VALID_CNPJ,
                " 11 222 333 0001 81 " to VALID_CNPJ,
                "12.abc.345/01de-35" to ALPHANUMERIC_CNPJ,
            ).forEach { (typed, sent) ->
                val accepting = FakeCompanySource()
                val fresh = creating(accepting)
                fresh.type("legalName", "Acme Ltda")
                fresh.type("cnpj", typed)
                fresh.save()
                runCurrent()
                assertEquals(sent, accepting.created.single().cnpj, "para '$typed'")
            }
        }

    @Test
    fun legalNameIsRequiredAndLimited() =
        runTest {
            val state = creating()
            assertEquals("Informe a razão social.", state.error("legalName"))
            state.type("legalName", "   ")
            assertEquals("Informe a razão social.", state.error("legalName"))
            state.type("legalName", "a".repeat(201))
            assertEquals("Use até 200 caracteres.", state.error("legalName"))
            state.type("legalName", "a".repeat(200))
            assertNull(state.error("legalName"))
        }

    @Test
    fun contractSizeLimitsAreShownOnTheField() =
        runTest {
            val state = creating()
            val limits =
                mapOf(
                    "tradeName" to 200,
                    "stateRegistration" to 30,
                    "municipalRegistration" to 30,
                    "email" to 254,
                    "billingEmail" to 254,
                    "phone" to 30,
                    "contactName" to 200,
                )
            limits.forEach { (name, max) ->
                state.type(name, "x".repeat(max + 1))
                assertEquals("Use até $max caracteres.", state.error(name), name)
                state.type(name, "x".repeat(max))
                assertNull(state.error(name), name)
            }
        }

    @Test
    fun creditLimitIsParsedAsMoneyOrRefused() =
        runTest {
            val source = FakeCompanySource()
            val state = creating(source)
            state.fillRequired()
            listOf("1,234", "abc", "-5,00", "1.5.0", "R$ 10,5,5").forEach { bad ->
                state.type("creditLimit", bad)
                assertTrue(state.error("creditLimit") != null, "para '$bad'")
                state.save()
                runCurrent()
            }
            state.type("creditLimit", "-5,00")
            assertEquals("O limite de crédito não pode ser negativo.", state.error("creditLimit"))
            assertTrue(source.created.isEmpty())

            state.type("creditLimit", "1.234,50")
            assertNull(state.error("creditLimit"))
            state.save()
            runCurrent()
            assertEquals(Money(BigDecimal("1234.50")), source.created.single().creditLimit)
        }

    @Test
    fun blankOptionalsGoAsNullAndTheRestTrimmed() =
        runTest {
            val source = FakeCompanySource()
            val state = creating(source)
            state.type("legalName", "  Acme Ltda ")
            state.type("cnpj", VALID_CNPJ)
            state.type("tradeName", "   ")
            state.type("email", " a@acme.com ")
            state.save()
            runCurrent()

            val sent = source.created.single()
            assertEquals("Acme Ltda", sent.legalName)
            assertNull(sent.tradeName)
            assertEquals("a@acme.com", sent.email)
            assertNull(sent.creditLimit)
            assertNull(sent.phone)
        }

    @Test
    fun createdCompanyAppearsInTheSearch() =
        runTest {
            val source = FakeCompanySource().apply { listCreated = true }
            val search = CompanySearchState(source, setOf(READ), backgroundScope)
            search.start()
            runCurrent()
            assertTrue(search.results.isEmpty())

            val state =
                CompanyFormState(source, null, setOf(READ, MANAGE), backgroundScope, { search.refresh() }, { })
            state.fillRequired()
            state.save()
            runCurrent()

            assertTrue(state.saved)
            assertTrue(state.finished)
            assertEquals(listOf("Acme Ltda"), search.results.map { it.name })
            assertEquals("11.222.333/0001-81", search.results.single().cnpj)
        }

    @Test
    fun serverCnpjErrorsGoToTheField() =
        runTest {
            val source =
                FakeCompanySource().apply {
                    createFailure =
                        problem(400, "VALIDATION_FAILED", FieldError("cnpj", "INVALID_FORMAT", "invalid format"))
                }
            val state = creating(source)
            state.fillRequired()
            state.save()
            runCurrent()

            assertEquals("CNPJ inválido.", state.error("cnpj"))
            assertNull(state.form.formError)
            assertFalse(state.saved)

            source.createFailure = problem(409, "CNPJ_ALREADY_IN_USE")
            state.type("cnpj", "11.444.777/0001-61")
            state.save()
            runCurrent()

            assertEquals("Já existe uma empresa com este CNPJ.", state.error("cnpj"))
            assertNull(state.form.formError)
        }

    @Test
    fun serverFieldErrorsGoToTheirFields() =
        runTest {
            val source =
                FakeCompanySource().apply {
                    createFailure =
                        problem(
                            400,
                            "VALIDATION_FAILED",
                            FieldError("email", "INVALID_FORMAT", "E-mail inválido."),
                            FieldError("billingEmail", "INVALID_FORMAT", "E-mail de cobrança inválido."),
                            FieldError("phone", "INVALID_FORMAT", "Telefone inválido."),
                            FieldError("creditLimit", "INVALID_FORMAT", "Limite inválido."),
                            FieldError("address.city", "REQUIRED", "Cidade obrigatória."),
                        )
                }
            val state = creating(source)
            state.fillRequired()
            state.save()
            runCurrent()

            assertEquals("E-mail inválido.", state.error("email"))
            assertEquals("E-mail de cobrança inválido.", state.error("billingEmail"))
            assertEquals("Telefone inválido.", state.error("phone"))
            assertEquals("Limite inválido.", state.error("creditLimit"))
            assertEquals("Cidade obrigatória.", state.form.formError)
        }

    @Test
    fun unknownCreateResultWarnsAndDoesNotRepeat() =
        runTest {
            val source = FakeCompanySource().apply { createFailure = ApiError.Network(RuntimeException("x")) }
            val state = creating(source)
            state.fillRequired()
            state.save()
            runCurrent()

            assertEquals(1, source.created.size)
            assertEquals(
                "Não foi possível confirmar o cadastro. Busque pelo CNPJ antes de cadastrar de novo.",
                state.message,
            )
            assertFalse(state.finished)
            assertFalse(state.busy)
        }

    @Test
    fun forbiddenCreateShowsTheCatalogMessage() =
        runTest {
            val source = FakeCompanySource().apply { createFailure = problem(403, "FORBIDDEN") }
            val state = creating(source)
            state.fillRequired()
            state.save()
            runCurrent()

            assertEquals(source.createFailure!!.userMessage, state.form.formError)
            assertFalse("FORBIDDEN" in state.form.formError.orEmpty())
        }

    @Test
    fun editOpensWithTheDataReadByProfile() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source, company(legalName = "Acme Ltda", tradeName = "Acme", creditLimit = "1500.50"))
            val state = editing(source, id)
            runCurrent()

            assertEquals(listOf(id), source.profileCalls)
            assertEquals("Acme Ltda", state.text("legalName"))
            assertEquals("Acme", state.text("tradeName"))
            assertEquals("11.222.333/0001-81", state.text("cnpj"))
            assertEquals("R$ 1.500,50", state.text("creditLimit"))
            assertFalse(state.loading)
        }

    @Test
    fun loadFailureShowsTheMessageAndReloadRetries() =
        runTest {
            val source = FakeCompanySource().apply { profileFailure = ApiError.Network(RuntimeException("x")) }
            val id = stored(source)
            val state = editing(source, id)
            runCurrent()
            assertEquals("Não foi possível falar com o servidor. Confira o endereço e a rede.", state.loadError)
            assertFalse(state.canSave)

            source.profileFailure = null
            state.reload()
            runCurrent()

            assertNull(state.loadError)
            assertTrue(state.canSave)
        }

    @Test
    fun saveSendsTheReadEtag() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source, etag = "\"7\"")
            val state = editing(source, id)
            runCurrent()
            state.type("legalName", "Acme Novo Ltda")
            state.save()
            runCurrent()

            val (sent, edit) = source.updated.single()
            assertEquals("\"7\"", sent.etag)
            assertEquals("Acme Novo Ltda", edit.legalName)
            assertTrue(state.saved)
            assertEquals(listOf("Acme Novo Ltda"), changed.map { it.legalName })
        }

    @Test
    fun preconditionFailedRereadsAndKeepsTheDialog() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source, etag = "\"7\"")
            val state = editing(source, id)
            runCurrent()
            state.type("legalName", "Minha versão")
            source.updateFailures += ApiError.PreconditionFailed(null)
            val server = company(id = Uuid.parse(id), legalName = "Versão do servidor")
            source.versions[id] = CompanyVersion(server, "\"8\"")
            state.save()
            runCurrent()

            assertEquals(
                "A empresa foi alterada por outra pessoa. Os dados foram recarregados; confira e salve de novo.",
                state.message,
            )
            assertEquals("Versão do servidor", state.text("legalName"))
            assertFalse(state.finished)
            assertEquals(2, source.profileCalls.size)

            state.save()
            runCurrent()

            assertEquals(listOf("\"7\"", "\"8\""), source.updated.map { it.first.etag })
            assertTrue(state.saved)
        }

    @Test
    fun preconditionFailedWithFailedRereadSaysSo() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source)
            val state = editing(source, id)
            runCurrent()
            source.updateFailures += ApiError.PreconditionFailed(null)
            source.profileFailure = ApiError.Network(RuntimeException("x"))
            state.save()
            runCurrent()

            assertTrue(state.message.orEmpty().startsWith("A empresa foi alterada por outra pessoa, e não foi"))
            assertFalse(state.finished)
        }

    @Test
    fun notFoundClosesTheDialogAndRefreshes() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source)
            val state = editing(source, id)
            runCurrent()
            source.updateFailures += problem(404, "COMPANY_NOT_FOUND")
            state.save()
            runCurrent()

            assertEquals(listOf("A empresa não foi encontrada."), gone)
            assertTrue(state.finished)
        }

    @Test
    fun notFoundOnLoadClosesTheDialog() =
        runTest {
            val source = FakeCompanySource().apply { profileFailure = problem(404, "COMPANY_NOT_FOUND") }
            val id = stored(source)
            val state = editing(source, id)
            runCurrent()

            assertEquals(listOf("A empresa não foi encontrada."), gone)
            assertTrue(state.finished)
        }

    @Test
    fun dialogDoesNotDismissWhileWriting() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source)
            val gate = CompletableDeferred<Unit>()
            val state = editing(source, id)
            runCurrent()
            assertTrue(state.canDismiss)
            source.updateGate = gate
            state.save()
            runCurrent()

            assertTrue(state.busy)
            assertFalse(state.canDismiss)
            assertFalse(state.canSave)
            gate.complete(Unit)
            runCurrent()
            assertTrue(state.canDismiss)
        }

    @Test
    fun deactivateAsksForConfirmation() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source)
            val state = editing(source, id)
            runCurrent()

            state.askDeactivate()
            assertTrue(state.confirmingDeactivate)
            assertTrue(source.deactivateCalls.isEmpty())
            state.cancelDeactivate()
            assertFalse(state.confirmingDeactivate)

            state.askDeactivate()
            state.confirmDeactivate()
            runCurrent()

            assertEquals(listOf(id), source.deactivateCalls)
            assertEquals(false, state.active)
            assertEquals(listOf(false), changed.map { it.active })
            assertFalse(state.confirmingDeactivate)
            assertEquals("Empresa desativada.", state.message)
        }

    @Test
    fun confirmWithoutAskingDoesNothing() =
        runTest {
            val source = FakeCompanySource()
            val state = editing(source, stored(source))
            runCurrent()
            state.confirmDeactivate()
            runCurrent()

            assertTrue(source.deactivateCalls.isEmpty())
        }

    @Test
    fun editAfterDeactivateUsesTheReturnedEtag() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source, etag = "\"7\"")
            val state = editing(source, id)
            runCurrent()
            state.askDeactivate()
            state.confirmDeactivate()
            runCurrent()
            val returned = source.versions.getValue(id).etag
            state.save()
            runCurrent()

            assertEquals(
                returned,
                source.updated
                    .single()
                    .first.etag,
            )
            assertTrue(returned != "\"7\"")
        }

    @Test
    fun reactivateGoesWithoutConfirmationAndUpdatesTheVersion() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source, company(active = false))
            val state = editing(source, id)
            runCurrent()
            assertTrue(state.canReactivate)
            assertFalse(state.canDeactivate)

            state.reactivate()
            runCurrent()

            assertEquals(listOf(id), source.reactivateCalls)
            assertEquals(true, state.active)
            assertEquals("Empresa reativada.", state.message)
            assertEquals(listOf(true), changed.map { it.active })
        }

    @Test
    fun lifecycleNeedsManage() =
        runTest {
            val source = FakeCompanySource()
            val state = editing(source, stored(source), setOf(READ))
            runCurrent()

            state.askDeactivate()
            state.reactivate()
            runCurrent()

            assertFalse(state.canDeactivate)
            assertFalse(state.confirmingDeactivate)
            assertTrue(source.deactivateCalls.isEmpty() && source.reactivateCalls.isEmpty())
        }

    @Test
    fun unknownLifecycleResultWarnsAndRereads() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source)
            val state = editing(source, id)
            runCurrent()
            source.lifecycleFailure = ApiError.Network(RuntimeException("x"))
            source.versions[id] = CompanyVersion(company(id = Uuid.parse(id), active = false), "\"9\"")
            state.askDeactivate()
            state.confirmDeactivate()
            runCurrent()

            assertEquals("Não foi possível confirmar a alteração.", state.message)
            assertEquals(2, source.profileCalls.size)
            assertEquals(false, state.active)
            assertFalse(state.finished)
        }

    @Test
    fun successfulLifecycleChangeOverAConcurrentEditRebuildsTheFormAndWarns() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source, company(legalName = "Acme Ltda", creditLimit = "1500.50"))
            val state = editing(source, id)
            runCurrent()
            // B altera o limite entre a leitura de A e o desativar de A.
            val byB =
                source.versions
                    .getValue(id)
                    .company
                    .copy(creditLimit = Option.Some("9000.00"))
            source.versions[id] = CompanyVersion(byB, "\"8\"")
            state.askDeactivate()
            state.confirmDeactivate()
            runCurrent()

            assertEquals("R$ 9.000,00", state.text("creditLimit"))
            assertEquals(false, state.active)
            assertTrue(state.message.orEmpty().contains(CHANGED_BY_OTHER))
            assertTrue(state.message.orEmpty().contains("Empresa desativada."))

            state.save()
            runCurrent()

            assertEquals(
                Money(BigDecimal("9000.00")),
                source.updated
                    .single()
                    .second.creditLimit,
            )
        }

    @Test
    fun successfulLifecycleChangeWithoutConcurrentEditKeepsWhatWasTyped() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source)
            val state = editing(source, id)
            runCurrent()
            state.type("legalName", "Digitado por mim")
            state.askDeactivate()
            state.confirmDeactivate()
            runCurrent()

            assertEquals("Digitado por mim", state.text("legalName"))
            assertEquals("Empresa desativada.", state.message)

            state.save()
            runCurrent()

            assertEquals(
                "Digitado por mim",
                source.updated
                    .single()
                    .second.legalName,
            )
        }

    @Test
    fun unknownLifecycleResultRebuildsTheFormFromTheReread() =
        runTest {
            val source = FakeCompanySource()
            val id = stored(source)
            val state = editing(source, id)
            runCurrent()
            state.type("legalName", "Digitado por mim")
            source.lifecycleFailure = ApiError.Network(RuntimeException("x"))
            source.versions[id] = CompanyVersion(company(id = Uuid.parse(id), legalName = "Do servidor"), "\"9\"")
            state.askDeactivate()
            state.confirmDeactivate()
            runCurrent()
            assertEquals("Do servidor", state.text("legalName"))

            state.save()
            runCurrent()

            assertEquals(
                "\"9\"",
                source.updated
                    .single()
                    .first.etag,
            )
            assertEquals(
                "Do servidor",
                source.updated
                    .single()
                    .second.legalName,
            )
        }

    @Test
    fun forbiddenShowsTheCatalogMessage() =
        runTest {
            val source = FakeCompanySource()
            val state = editing(source, stored(source))
            runCurrent()
            val denied = problem(403, "FORBIDDEN")
            source.lifecycleFailure = denied
            state.askDeactivate()
            state.confirmDeactivate()
            runCurrent()

            assertEquals(denied.userMessage, state.message)
            assertEquals(true, state.active)
            assertEquals(1, source.profileCalls.size)
        }

    @Test
    fun toStringDoesNotShowTheFields() =
        runTest {
            val state = creating()
            state.type("legalName", "Segredo SA")
            state.type("email", "pessoa@segredo.com")

            assertFalse("Segredo" in state.toString())
            assertFalse("pessoa" in state.toString())
        }
}
