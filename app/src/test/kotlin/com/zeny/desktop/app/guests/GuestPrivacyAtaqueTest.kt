package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.SensitiveDataInput
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.ConsentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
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
import kotlin.uuid.Uuid

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val DOMAINS = "fnrh.domains.read"
private const val DIETARY = "DIETARY_RESTRICTIONS"
private const val READ_DIETARY = "sem glúten"

/** Uma porta cuja gravação dos dados sensíveis espera o portão sem atender ao cancelamento. */
private class StubbornSensitiveSource(
    val inner: FakeGuestSource = FakeGuestSource(),
) : GuestSource by inner {
    val gate = CompletableDeferred<Unit>()

    override suspend fun recordSensitiveData(
        guestId: String,
        input: SensitiveDataInput,
    ): GuestVersion {
        withContext(NonCancellable) { gate.await() }
        return inner.recordSensitiveData(guestId, input)
    }
}

/**
 * Ataque à M5 E06: a aba Dados FNRH fora do caminho feliz (troca de aba, releitura, fechar, sobrevivente), a falha da
 * revogação, o fechamento com a releitura em voo, a restrição alimentar entre a releitura e a lista e o endereço.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass") // um teste por comportamento atacado
class GuestPrivacyAtaqueTest {
    private val active = GuestVersion(guest(), "\"1\"")

    private fun TestScope.profile(
        source: GuestSource,
        version: GuestVersion = active,
        permissions: Set<String> = setOf(READ, MANAGE, DOMAINS),
        fake: FakeGuestSource = source as FakeGuestSource,
    ): GuestProfileState {
        fake.profiles[version.guest.id.toString()] = version
        return GuestProfileState(source, version.guest.id.toString(), permissions, backgroundScope).also {
            runCurrent()
        }
    }

    private fun GuestProfileState.onSensitiveTab(): GuestProfileState = apply { selectTab(GuestTab.SENSITIVE) }

    private fun GuestEditState.field(name: String) = form.fields.first { it.name == name }

    // --- Dados FNRH ---

    @Test
    fun aSensitiveWriteThatFailsWhileAwayFromTheTabIsStillShownOnReturn() =
        runTest {
            val source = FakeGuestSource()
            source.sensitiveGate = CompletableDeferred()
            source.sensitiveFailure = ApiError.Problem(500, "INTERNAL", "falhou", emptyList())
            val state = profile(source).onSensitiveTab()
            runCurrent()
            state.sensitive.chooseRaceColor("BROWN")
            state.sensitive.save()
            runCurrent()
            assertTrue(state.writeBusy)

            state.selectTab(GuestTab.DATA)
            source.sensitiveGate!!.complete(Unit)
            runCurrent()
            state.selectTab(GuestTab.SENSITIVE)
            runCurrent()

            assertFalse(state.writeBusy)
            assertNotNull(
                state.sensitive.error,
                "a gravação falhou com o usuário fora da aba, e ao voltar nada diz que ela não foi feita",
            )
        }

    @Test
    fun survivorOpenedOnTheSensitiveTabReadsTheDisabilityChoices() =
        runTest {
            val source = FakeGuestSource()
            val survivor = GuestVersion(guest(), "\"1\"")
            source.profiles[survivor.guest.id.toString()] = survivor
            val merged =
                GuestVersion(guest(status = GuestResponse.Status.MERGED, mergedInto = survivor.guest.id), "\"1\"")
            val state = profile(source, merged).onSensitiveTab()
            runCurrent()
            assertEquals(0, source.disabilityCalls, "o perfil MERGED não tem formulário nem lê as escolhas")

            state.openMergedInto()
            runCurrent()

            assertEquals(GuestTab.SENSITIVE, state.tab)
            assertTrue(state.sensitive.canRecord)
            assertEquals(1, source.disabilityCalls, "o sobrevivente, ativo, abre na aba sem ler as escolhas da FNRH")
            assertFalse(state.sensitive.disabilityAsText, "com fnrh.domains.read, a deficiência cai no campo de texto")
        }

    @Test
    fun reloadClearsTheChosenSensitiveValues() =
        runTest {
            val state = profile(FakeGuestSource()).onSensitiveTab()
            runCurrent()
            state.sensitive.chooseRaceColor("BLACK")
            state.sensitive.chooseDisability("VISUAL")

            state.reload()
            runCurrent()

            assertEquals("", state.sensitive.raceColor)
            assertEquals("", state.sensitive.disability)
        }

    @Test
    fun closingWithASensitiveWriteInFlightNeverAppliesTheLateAnswer() =
        runTest {
            val stubborn = StubbornSensitiveSource()
            val state = profile(stubborn, fake = stubborn.inner).onSensitiveTab()
            runCurrent()
            state.sensitive.chooseRaceColor("YELLOW")
            state.sensitive.save()
            runCurrent()
            assertTrue(state.writeBusy)

            state.close()
            stubborn.gate.complete(Unit)
            runCurrent()

            assertEquals("\"1\"", state.version?.etag, "a resposta chegada depois de fechar trocou a versão")
            assertNull(state.sensitive.notice)
            assertEquals("", state.sensitive.raceColor)
            assertFalse(state.writeBusy)
        }

    @Test
    fun aDisabilityFieldErrorWithAnotherCodeGoesToTheDisabilityField() =
        runTest {
            val source = FakeGuestSource()
            source.sensitiveFailure =
                ApiError.Problem(
                    400,
                    "VALIDATION_ERROR",
                    "inválido",
                    listOf(FieldError("disability", "Pattern", "Código de deficiência inválido.")),
                )
            val state = profile(source, permissions = setOf(READ, MANAGE)).onSensitiveTab()
            runCurrent()
            state.sensitive.typeDisability("xx")
            state.sensitive.save()
            runCurrent()

            assertEquals("Código de deficiência inválido.", state.sensitive.disabilityError)
            assertNull(state.sensitive.error)
            assertFalse(state.writeBusy)
        }

    @Test
    fun forbiddenSensitiveWriteShowsTheCatalogMessageAndReleasesTheLock() =
        runTest {
            val forbidden = ApiError.Problem(403, "FORBIDDEN", "proibido", emptyList())
            val source = FakeGuestSource()
            source.sensitiveFailure = forbidden
            val state = profile(source).onSensitiveTab()
            runCurrent()
            state.sensitive.chooseRaceColor("WHITE")
            state.sensitive.save()
            runCurrent()

            assertEquals(forbidden.userMessage, state.sensitive.error)
            assertFalse(
                state.sensitive.error
                    .orEmpty()
                    .contains("FORBIDDEN"),
            )
            assertNull(state.sensitive.disabilityError)
            assertFalse(state.writeBusy)
            assertTrue(state.canEdit)
            assertEquals("\"1\"", state.version?.etag)
        }

    @Test
    fun typedDisabilityCodeIsTrimmedAndBlankCountsAsEmpty() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, permissions = setOf(READ, MANAGE)).onSensitiveTab()
            runCurrent()
            state.sensitive.typeDisability("   ")
            assertFalse(state.sensitive.canSave, "só espaços não é valor a gravar num perfil sem dados gravados")

            state.sensitive.typeDisability("  FISICA  ")
            state.sensitive.save()
            runCurrent()

            assertEquals(listOf(SensitiveDataInput(null, "FISICA")), source.sensitiveCalls.map { it.second })
        }

    // --- Consentimentos ---

    @Test
    fun revokeFailureReleasesTheLockShowsTheMessageAndRereadsNothing() =
        runTest {
            val source = FakeGuestSource()
            val dietary = consent(active.guest.id, ConsentResponse.Purpose.DIETARY_RESTRICTIONS)
            source.consentLists[active.guest.id.toString()] = mutableListOf(dietary)
            val refused = ApiError.Problem(404, "CONSENT_NOT_FOUND", "não achou", emptyList())
            source.consentFailure = refused
            val state = profile(source)
            val profileReads = source.profileCalls.size
            val listReads = source.consentCalls.size

            state.consents.revoke(dietary.id.toString())
            state.consents.chooseRevokeSource("PHONE")
            state.consents.confirmRevoke()
            runCurrent()

            assertEquals(1, source.revokeCalls.size)
            assertEquals(refused.userMessage, state.consents.error)
            assertFalse(
                state.consents.error
                    .orEmpty()
                    .contains("CONSENT_NOT_FOUND"),
            )
            assertFalse(state.writeBusy)
            assertFalse(state.consents.busy)
            assertEquals(profileReads, source.profileCalls.size, "a revogação recusada releu o perfil")
            assertEquals(listReads, source.consentCalls.size, "a revogação recusada releu a lista")
            assertTrue(state.consents.hasActiveDietaryConsent)
            assertTrue(state.canEdit)
        }

    @Test
    fun closingWithTheRereadAfterAConsentInFlightReleasesTheLockAndKeepsTheVersion() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            val reread = CompletableDeferred<Unit>()
            source.profileGates += reread
            state.consents.grantPurpose = "MARKETING"
            state.consents.grantSource = "PHONE"
            state.consents.grant()
            runCurrent()
            assertEquals(1, source.grantCalls.size)
            assertTrue(state.writeBusy, "a escrita termina só com a releitura")

            state.close()
            reread.complete(Unit)
            runCurrent()

            assertFalse(state.writeBusy)
            assertEquals("\"1\"", state.version?.etag, "a releitura chegada depois de fechar trocou a versão")
        }

    @Test
    fun editOpenedBetweenTheRereadAndTheListAfterGrantingDietaryUnlocksWhenTheListArrives() =
        runTest {
            val withDietary =
                GuestVersion(guest().copy(dietaryRestrictions = Option.Some(READ_DIETARY)), "\"1\"")
            val source = FakeGuestSource()
            val state = profile(source, withDietary)
            val list = CompletableDeferred<Unit>()
            source.consentsGate = list
            state.consents.grantPurpose = DIETARY
            state.consents.grantSource = "IN_PERSON"
            state.consents.grant()
            runCurrent()
            assertFalse(state.writeBusy, "a releitura do perfil terminou")
            assertTrue(state.consents.loading, "a lista ainda está a caminho")

            state.startEdit()
            val edit = assertNotNull(state.edit)
            assertTrue(edit.dietaryLocked, "com a lista carregando, a restrição fica travada")

            list.complete(Unit)
            runCurrent()

            assertFalse(edit.dietaryLocked, "a lista chegou com o consentimento ativo e o campo continua travado")
            edit.field("dietaryRestrictions").onChange("sem lactose")
            edit.save()
            runCurrent()
            assertEquals(
                "sem lactose",
                source.updateCalls
                    .single()
                    .second.dietaryRestrictions,
            )
            assertEquals(
                "\"2\"",
                source.updateCalls
                    .single()
                    .first.etag,
                "a edição salvou com o ETag velho",
            )
        }

    @Test
    fun lockedDietaryFieldWithLocalTextStillResendsTheReadValue() =
        runTest {
            val withDietary =
                GuestVersion(guest().copy(dietaryRestrictions = Option.Some(READ_DIETARY)), "\"1\"")
            val source = FakeGuestSource()
            val state = profile(source, withDietary)
            state.startEdit()
            val edit = assertNotNull(state.edit)
            assertTrue(edit.dietaryLocked)

            edit.field("dietaryRestrictions").onChange("")
            edit.save()
            runCurrent()

            assertEquals(
                READ_DIETARY,
                source.updateCalls
                    .single()
                    .second.dietaryRestrictions,
            )
        }

    // --- Endereço ---

    @Test
    fun residenceWarningFollowsATypedAddressAndVanishesAfterRemovingIt() =
        runTest {
            val abroad = GuestVersion(guest(residenceCountry = "AR"), "\"1\"")
            val state = profile(FakeGuestSource(), abroad)
            state.startEdit()
            val edit = assertNotNull(state.edit)
            assertNull(edit.residenceCountryWarning)

            edit.field("address.street").onChange("Rua A")
            assertEquals(GuestText.ADDRESS_NEEDS_BRAZIL, edit.residenceCountryWarning)

            edit.removeAddress()
            assertNull(edit.residenceCountryWarning)
            assertFalse(edit.hasAddress)
        }

    @Test
    fun onlyTheComplementTypedCountsAsAPartialAddress() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            state.startEdit()
            val edit = assertNotNull(state.edit)

            edit.field("address.complement").onChange("ap 12")
            edit.save()
            runCurrent()

            assertTrue(source.updateCalls.isEmpty(), "um endereço só com o complemento foi enviado")
            assertNotNull(edit.field("address.street").error)
            assertNotNull(edit.field("address.postalCode").error)
        }

    @Test
    fun wholeAddressErrorWithAnotherCodeShowsTheFieldMessageInTheAddressBlock() =
        runTest {
            val source = FakeGuestSource()
            source.updateFailures +=
                ApiError.Problem(
                    400,
                    "VALIDATION_ERROR",
                    "inválido",
                    listOf(FieldError("address", "NotValid", "Endereço incompleto.")),
                )
            val state = profile(source, GuestVersion(guest(address = SAMPLE_ADDRESS), "\"1\""))
            state.startEdit()
            val edit = assertNotNull(state.edit)

            edit.save()
            runCurrent()

            assertEquals("Endereço incompleto.", edit.addressMessage)
            assertNull(edit.message)
        }

    @Test
    fun addressOfAnotherGuestIdNeverLeaksIntoTheEditOfANewOne() =
        runTest {
            val source = FakeGuestSource()
            val survivor = GuestVersion(guest(id = Uuid.random()), "\"1\"")
            source.profiles[survivor.guest.id.toString()] = survivor
            val merged =
                GuestVersion(
                    guest(
                        address = SAMPLE_ADDRESS,
                        status = GuestResponse.Status.MERGED,
                        mergedInto = survivor.guest.id,
                    ),
                    "\"1\"",
                )
            val state = profile(source, merged)

            state.openMergedInto()
            runCurrent()
            state.startEdit()
            val edit = assertNotNull(state.edit)

            assertFalse(edit.hasAddress, "o endereço do perfil unificado apareceu na edição do sobrevivente")
        }

    // --- Busca refeita depois de salvar ---

    @Test
    fun refreshAfterLoadingMorePagesStartsAgainFromTheFirstPage() =
        runTest {
            val first = guest(fullName = "Maria Um")
            val second = guest(fullName = "Maria Dois")
            val source =
                FakeGuestSource().apply {
                    namePages[null] = Page(listOf(first), "c-2")
                    namePages["c-2"] = Page(listOf(second), null)
                }
            val search = GuestSearchState(source, setOf(READ), backgroundScope)
            search.name = "Maria"
            search.searchByName()
            runCurrent()
            search.loadMore()
            runCurrent()
            assertEquals(2, search.results.size)

            search.refresh()
            runCurrent()

            assertEquals(listOf("Maria" to null, "Maria" to "c-2", "Maria" to null), source.nameCalls)
            assertEquals(listOf("Maria Um"), search.results.map { it.name })
            assertTrue(search.hasMore, "a busca refeita perdeu a próxima página")
        }

    @Test
    fun aFailingRefreshShowsTheCatalogMessageAndCanBeRetried() =
        runTest {
            val source = FakeGuestSource().apply { namePages[null] = Page(listOf(guest()), null) }
            val search = GuestSearchState(source, setOf(READ), backgroundScope)
            search.name = "Maria"
            search.searchByName()
            runCurrent()
            val down = ApiError.Problem(503, "SERVICE_UNAVAILABLE", "fora", emptyList())
            source.searchFailure = down

            search.refresh()
            runCurrent()

            assertEquals(down.userMessage, search.error)
            assertFalse(search.searching)
            source.searchFailure = null
            search.refresh()
            runCurrent()
            assertNull(search.error)
            assertEquals(3, source.nameCalls.size, "a busca que falhou deixou de ser a última a refazer")
            assertEquals(1, search.results.size)
        }
}
