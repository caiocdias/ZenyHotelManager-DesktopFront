package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.core.facade.GuestAddressInput
import com.zeny.desktop.core.facade.GuestPreferencesInput
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.ConsentResponse
import com.zeny.desktop.sdk.model.GuestAddressDto
import com.zeny.desktop.sdk.model.GuestPreferencesDto
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val MANAGE = "guests.profiles.manage"
private const val COMPANIES_READ = "guests.companies.read"
private val ACME = CompanyChoice("a0000000-0000-0000-0000-000000000001", "Acme Ltda")
private val SUL = CompanyChoice("a0000000-0000-0000-0000-000000000002", "Viagens Sul")
private val MAR = CompanyChoice("a0000000-0000-0000-0000-000000000003", "Mar Azul")
private const val SECRET_DESCRIPTION = "Descrição reservada 7Q"
private const val GENDER_CODE = "GENDER_DESCRIPTION_REQUIRES_OTHER_GENDER"
private const val SERVER_GENDER_TEXT = "A descrição do gênero só vale com o gênero OTHER."
private const val DIETARY_TEXT = "Sem glúten"
private const val NEEDS_CONSENT = "Exige o consentimento \"Restrições alimentares\" ativo."
private const val MISSING = "Preencha para gravar o endereço, ou remova o endereço."

private val FULL_ADDRESS =
    GuestAddressDto(
        city = "Florianópolis",
        complement = Option.Some("Apto 12"),
        district = "Centro",
        ibgeCityCode = "4205407",
        number = "100",
        postalCode = "88010-000",
        state = GuestAddressDto.State.SC,
        street = "Rua das Flores",
    )

private val READ_PREFERENCES =
    GuestPreferencesDto(bed = Option.Some("Casal"), floor = Option.Some("Alto"), pillow = Option.Some("Pena"))

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass") // um teste por regra da edição, a empresa do hóspede inclusive
class GuestEditStateTest {
    private class Recorder {
        val saved = mutableListOf<GuestVersion>()
        val reread = mutableListOf<GuestVersion>()
    }

    private fun TestScope.edit(
        version: GuestVersion,
        source: FakeGuestSource = FakeGuestSource(),
        permissions: Set<String> = setOf(MANAGE),
        recorder: Recorder = Recorder(),
        dietaryAllowed: Boolean = false,
    ): GuestEditState {
        source.profiles.putIfAbsent(version.guest.id.toString(), version)
        return GuestEditState(
            source = source,
            current = version,
            permissions = permissions,
            scope = backgroundScope,
            onSaved = { recorder.saved += it },
            onReread = { recorder.reread += it },
            dietaryAllowed = { dietaryAllowed },
        )
    }

    private fun complete(
        address: GuestAddressDto? = FULL_ADDRESS,
        dietary: String? = DIETARY_TEXT,
    ) = GuestVersion(
        guest(address = address).copy(preferences = READ_PREFERENCES, dietaryRestrictions = Option.Some(dietary)),
        "\"1\"",
    )

    private fun TestScope.profileEdit(
        source: FakeGuestSource,
        version: GuestVersion,
    ): GuestEditState {
        source.profiles[version.guest.id.toString()] = version
        val profile = GuestProfileState(source, version.guest.id.toString(), setOf(MANAGE), backgroundScope)
        runCurrent()
        profile.startEdit()
        return assertNotNull(profile.edit)
    }

    private fun GuestEditState.field(name: String) = form.fields.first { it.name == name }

    private fun other(description: String? = SECRET_DESCRIPTION) =
        GuestVersion(guest(gender = GuestResponse.Gender.OTHER, genderDescription = description), "\"1\"")

    @Test
    fun genderDescriptionOnlyShowsWithOther() =
        runTest {
            val state = edit(GuestVersion(guest(gender = GuestResponse.Gender.FEMALE), "\"1\""))
            assertFalse(state.showsGenderDescription)

            state.selectGender("OTHER")

            assertTrue(state.showsGenderDescription)
        }

    @Test
    fun genderDescriptionIsRequiredWithOther() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(GuestVersion(guest(gender = GuestResponse.Gender.FEMALE), "\"1\""), source)
            state.selectGender("OTHER")

            state.save()
            runCurrent()

            assertEquals("Descreva o gênero.", state.field("genderDescription").error)
            assertTrue(source.updateCalls.isEmpty())
        }

    @Test
    fun genderDescriptionAcceptsUpTo100Characters() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(other(), source)
            state.field("genderDescription").onChange("x".repeat(101))

            state.save()
            runCurrent()

            assertEquals("Use até 100 caracteres.", state.field("genderDescription").error)
            assertTrue(source.updateCalls.isEmpty())

            state.field("genderDescription").onChange("x".repeat(100))
            state.save()
            runCurrent()

            assertEquals(
                "x".repeat(100),
                source.updateCalls
                    .single()
                    .second.genderDescription,
            )
        }

    @Test
    fun leavingOtherHidesTheFieldWarnsAndSendsNull() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(other(), source)
            assertTrue(state.showsGenderDescription)
            assertNull(state.genderDescriptionWarning)

            state.selectGender("MALE")

            assertFalse(state.showsGenderDescription)
            assertEquals("Ao salvar, a descrição do gênero será apagada.", state.genderDescriptionWarning)

            state.save()
            runCurrent()

            val sent = source.updateCalls.single().second
            assertEquals("MALE", sent.gender)
            assertNull(sent.genderDescription)
        }

    @Test
    fun genderRefusalShowsPortugueseTextWithoutTheCode() =
        runTest {
            val source = FakeGuestSource()
            source.updateFailures +=
                ApiError.Problem(
                    400,
                    GENDER_CODE,
                    SERVER_GENDER_TEXT,
                    listOf(FieldError("genderDescription", GENDER_CODE, SERVER_GENDER_TEXT)),
                )
            val state = edit(other(), source)

            state.save()
            runCurrent()

            val shown = state.field("genderDescription").error
            assertEquals("A descrição do gênero só vale quando o gênero é \"Outro\".", shown)
            assertFalse(GENDER_CODE in state.message.orEmpty())
            assertFalse(GENDER_CODE in state.form.formError.orEmpty())
        }

    @Test
    fun preconditionFailedReloadsAndWarns() =
        runTest {
            val recorder = Recorder()
            val source = FakeGuestSource()
            val first = GuestVersion(guest(fullName = "Maria Antiga"), "\"1\"")
            val newer = GuestVersion(first.guest.copy(fullName = "Maria Nova"), "\"5\"")
            source.updateFailures += ApiError.PreconditionFailed(null)
            val state = edit(first, source, recorder = recorder)
            source.profiles[first.guest.id.toString()] = newer
            state.field("fullName").onChange("Maria Editada")

            state.save()
            runCurrent()

            assertEquals(1, source.updateCalls.size, "reenviou sozinho depois do 412")
            assertEquals(listOf(first.guest.id.toString()), source.profileCalls)
            // A tela já releu: o aviso não manda recarregar de novo.
            assertEquals(
                "Alguém alterou este registro; o perfil foi recarregado. Revise e salve de novo.",
                state.message,
            )
            assertEquals("Maria Nova", state.field("fullName").text)
            assertEquals(listOf(newer), recorder.reread)
            assertTrue(recorder.saved.isEmpty())

            state.save()
            runCurrent()

            assertEquals("\"5\"", source.updateCalls[1].first.etag)
        }

    @Test
    fun preconditionFailedWithoutRereadDoesNotClaimTheReload() =
        runTest {
            val source = FakeGuestSource()
            val first = GuestVersion(guest(), "\"1\"")
            source.updateFailures += ApiError.PreconditionFailed(null)
            val state = edit(first, source)
            source.profileFailure = ApiError.Network(java.io.IOException("sem rede"))

            state.save()
            runCurrent()

            val message = assertNotNull(state.message)
            assertFalse("foi recarregado" in message, message)
            assertTrue(message.startsWith("Alguém alterou este registro"), message)
            assertTrue(ApiError.Network(java.io.IOException()).userMessage in message, message)
        }

    @Test
    fun forbiddenShowsTheCatalogMessage() =
        runTest {
            val source = FakeGuestSource()
            source.updateFailures += ApiError.Problem(403, "ACCESS_DENIED", "Forbidden", emptyList())
            val state = edit(GuestVersion(guest(), "\"1\""), source)

            state.save()
            runCurrent()

            assertEquals("Você não tem permissão para esta ação.", state.message)
        }

    @Test
    fun concurrentUpdateShowsTheCatalogMessageAndAllowsRetry() =
        runTest {
            val source = FakeGuestSource()
            source.updateFailures += ApiError.Problem(409, "CONCURRENT_UPDATE", null, emptyList())
            val state = edit(GuestVersion(guest(), "\"1\""), source)

            state.save()
            runCurrent()

            assertEquals("Outra operação mexeu neste registro ao mesmo tempo. Tente de novo.", state.message)
            assertTrue(state.canSave)
        }

    @Test
    fun vipProfileSavedWithoutTouchingVipSendsTrue() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(GuestVersion(guest(vip = true), "\"1\""), source)

            state.save()
            runCurrent()

            assertEquals(
                true,
                source.updateCalls
                    .single()
                    .second.vip,
            )
        }

    @Test
    fun saveSendsTheEditedFields() =
        runTest {
            val recorder = Recorder()
            val source = FakeGuestSource()
            val read = GuestVersion(guest(fullName = "Maria"), "\"3\"")
            val state = edit(read, source, recorder = recorder)
            state.field("fullName").onChange("  Maria Souza ")
            state.field("email").onChange("   ")
            state.field("birthDate").onChange("10/05/1990")
            state.field("nationality").onChange("ar")
            state.field("residenceCountry").onChange("ar")
            state.vip = true

            state.save()
            runCurrent()

            val (current, sent) = source.updateCalls.single()
            assertEquals("\"3\"", current.etag)
            assertEquals("Maria Souza", sent.fullName)
            assertNull(sent.email)
            assertEquals(BusinessDate(LocalDate.of(1990, 5, 10)), sent.birthDate)
            assertEquals("AR", sent.nationality)
            assertEquals("AR", sent.residenceCountry)
            assertTrue(sent.vip)
            assertEquals("\"4\"", recorder.saved.single().etag)
            assertFalse(state.canSave)
        }

    @Test
    fun residenceCountryWarnsWhenAddressIsRecorded() =
        runTest {
            val withAddress = edit(GuestVersion(guest(residenceCountry = "BR", address = SAMPLE_ADDRESS), "\"1\""))
            assertNull(withAddress.residenceCountryWarning)

            withAddress.field("residenceCountry").onChange("AR")

            assertEquals(
                "O endereço é brasileiro: com outro país de residência, o servidor recusa a alteração.",
                withAddress.residenceCountryWarning,
            )

            val withoutAddress = edit(GuestVersion(guest(residenceCountry = "BR", address = null), "\"1\""))
            withoutAddress.field("residenceCountry").onChange("AR")

            assertNull(withoutAddress.residenceCountryWarning)
        }

    @Test
    fun addressRefusalGoesToTheResidenceCountryField() =
        runTest {
            val source = FakeGuestSource()
            source.updateFailures +=
                ApiError.Problem(
                    400,
                    "ADDRESS_REQUIRES_BRAZIL_RESIDENCE",
                    null,
                    listOf(FieldError("address", "ADDRESS_REQUIRES_BRAZIL_RESIDENCE", "residenceCountry BR")),
                )
            val state = edit(GuestVersion(guest(address = SAMPLE_ADDRESS), "\"1\""), source)
            state.field("residenceCountry").onChange("AR")

            state.save()
            runCurrent()

            assertEquals(
                "O endereço brasileiro exige residência no Brasil.",
                state.field("residenceCountry").error,
            )
        }

    @Test
    fun withoutManagePermissionNothingIsSent() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(GuestVersion(guest(), "\"1\""), source, permissions = setOf("guests.profiles.read"))

            state.save()
            runCurrent()

            assertFalse(state.canSave)
            assertTrue(source.updateCalls.isEmpty())
        }

    @Test
    fun descriptionNeverReachesToStringNorTheConsole() =
        runTest {
            val out = ByteArrayOutputStream()
            val err = ByteArrayOutputStream()
            val originalOut = System.out
            val originalErr = System.err
            System.setOut(PrintStream(out, true))
            System.setErr(PrintStream(err, true))
            val state: GuestEditState
            try {
                val source = FakeGuestSource()
                source.updateFailures += ApiError.Problem(400, GENDER_CODE, null, emptyList())
                state = edit(other(description = null), source)
                state.field("genderDescription").onChange(SECRET_DESCRIPTION)
                state.save()
                runCurrent()
                state.save()
                runCurrent()
                assertNotNull(
                    source.updateCalls
                        .last()
                        .second.genderDescription,
                )
            } finally {
                System.setOut(originalOut)
                System.setErr(originalErr)
            }

            assertFalse(SECRET_DESCRIPTION in state.toString())
            assertFalse(SECRET_DESCRIPTION in out.toString())
            assertFalse(SECRET_DESCRIPTION in err.toString())
        }

    @Test
    fun readGenderDescriptionFillsTheField() =
        runTest {
            val read = guest(gender = GuestResponse.Gender.OTHER, genderDescription = SECRET_DESCRIPTION)
            val state = edit(GuestVersion(read.copy(birthDate = Option.Some("1990-05-10")), "\"1\""))

            assertEquals(SECRET_DESCRIPTION, state.field("genderDescription").text)
            assertEquals("10/05/1990", state.field("birthDate").text)
            assertEquals("OTHER", state.gender)
        }

    // --- endereço, preferências e restrição alimentar ---

    @Test
    fun savingWithoutTouchingTheNewFieldsResendsTheReadValues() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(complete(), source, dietaryAllowed = true)

            state.save()
            runCurrent()

            val sent = source.updateCalls.single().second
            assertEquals(
                GuestAddressInput(
                    street = "Rua das Flores",
                    number = "100",
                    complement = "Apto 12",
                    district = "Centro",
                    city = "Florianópolis",
                    ibgeCityCode = "4205407",
                    state = "SC",
                    postalCode = "88010-000",
                ),
                sent.address,
            )
            assertEquals(GuestPreferencesInput(bed = "Casal", floor = "Alto", pillow = "Pena"), sent.preferences)
            assertEquals(DIETARY_TEXT, sent.dietaryRestrictions)
        }

    @Test
    fun profileWithoutAddressAndPreferencesSendsNullAddressAndEmptyPreferences() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(GuestVersion(guest(address = null), "\"1\""), source, dietaryAllowed = true)

            state.save()
            runCurrent()

            val sent = source.updateCalls.single().second
            assertNull(sent.address)
            assertEquals(GuestPreferencesInput(bed = null, floor = null, pillow = null), sent.preferences)
            assertNull(sent.dietaryRestrictions)
        }

    @Test
    fun addressPreferencesAndDietaryAreEditable() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(complete(), source, dietaryAllowed = true)
            assertFalse(state.dietaryLocked)
            assertNull(state.dietaryHint)
            state.field("address.street").onChange(" Avenida Beira-Mar ")
            state.field("address.complement").onChange("")
            state.field("address.postalCode").onChange("88015200")
            state.selectState("SP")
            state.field("preferences.bed").onChange("Solteiro")
            state.field("preferences.pillow").onChange("  ")
            state.field("dietaryRestrictions").onChange("Sem lactose")

            state.save()
            runCurrent()

            val sent = source.updateCalls.single().second
            val address = assertNotNull(sent.address)
            assertEquals("Avenida Beira-Mar", address.street)
            assertNull(address.complement)
            assertEquals("88015200", address.postalCode)
            assertEquals("SP", address.state)
            assertEquals(GuestPreferencesInput(bed = "Solteiro", floor = "Alto", pillow = null), sent.preferences)
            assertEquals("Sem lactose", sent.dietaryRestrictions)
        }

    @Test
    fun stateIsAClosedListOfTheTwentySevenUfs() =
        runTest {
            assertEquals(
                GuestAddressDto.State.entries.map { it.value },
                GuestText.STATES,
            )
            assertEquals(27, GuestText.STATES.size)
            val state = edit(complete())

            state.selectState("XX")
            assertEquals("SC", state.uf)
            state.selectState("sp")
            assertEquals("SC", state.uf)
            state.selectState("RS")
            assertEquals("RS", state.uf)
        }

    @Test
    fun dietaryFieldIsLockedWithoutTheActiveConsent() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(complete(), source, dietaryAllowed = false)

            assertTrue(state.dietaryLocked)
            assertEquals(NEEDS_CONSENT, state.dietaryHint)
            state.field("dietaryRestrictions").onChange("Outra coisa")
            state.save()
            runCurrent()

            assertEquals(
                DIETARY_TEXT,
                source.updateCalls
                    .single()
                    .second.dietaryRestrictions,
            )
        }

    @Test
    fun lockedDietaryFieldResendsTheReadValueWhileConsentsLoad() =
        runTest {
            val source = FakeGuestSource()
            source.consentsGate = CompletableDeferred()
            val version = complete()
            source.consentLists[version.guest.id.toString()] =
                mutableListOf(consent(version.guest.id, ConsentResponse.Purpose.DIETARY_RESTRICTIONS))
            val state = profileEdit(source, version)

            assertTrue(state.dietaryLocked)
            state.save()
            runCurrent()

            assertEquals(
                DIETARY_TEXT,
                source.updateCalls
                    .single()
                    .second.dietaryRestrictions,
            )
        }

    @Test
    fun lockedDietaryFieldResendsTheReadValueWhenConsentsFail() =
        runTest {
            val source = FakeGuestSource()
            source.consentsFailure = ApiError.Network(java.io.IOException("sem rede"))
            val state = profileEdit(source, complete())

            assertTrue(state.dietaryLocked)
            assertEquals(NEEDS_CONSENT, state.dietaryHint)
            state.save()
            runCurrent()

            assertEquals(
                DIETARY_TEXT,
                source.updateCalls
                    .single()
                    .second.dietaryRestrictions,
            )
        }

    @Test
    fun dietaryFieldOpensWithTheActiveConsentLoaded() =
        runTest {
            val source = FakeGuestSource()
            val version = complete()
            source.consentLists[version.guest.id.toString()] =
                mutableListOf(consent(version.guest.id, ConsentResponse.Purpose.DIETARY_RESTRICTIONS))
            val state = profileEdit(source, version)

            assertFalse(state.dietaryLocked)
            state.field("dietaryRestrictions").onChange("   ")
            state.save()
            runCurrent()

            assertNull(
                source.updateCalls
                    .single()
                    .second.dietaryRestrictions,
            )
        }

    @Test
    fun partialAddressIsNotSentAndPointsToTheMissingFields() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(GuestVersion(guest(address = null), "\"1\""), source)
            state.field("address.street").onChange("Rua Nova")
            state.field("address.complement").onChange("Casa 2")

            state.save()
            runCurrent()

            assertTrue(source.updateCalls.isEmpty(), "o endereço parcial foi enviado")
            listOf("number", "district", "city", "ibgeCityCode", "state", "postalCode").forEach {
                assertEquals(MISSING, state.field("address.$it").error, it)
            }
            assertNull(state.field("address.street").error)
            assertNull(state.field("address.complement").error)
        }

    @Test
    fun malformedPostalAndIbgeCodesAreNotSent() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(complete(), source)
            state.field("address.postalCode").onChange("8801-000")
            state.field("address.ibgeCityCode").onChange("420540")

            state.save()
            runCurrent()

            assertTrue(source.updateCalls.isEmpty())
            assertEquals("Use o CEP com 8 dígitos, como 88010-000.", state.field("address.postalCode").error)
            assertEquals(
                "Use os 7 dígitos do código IBGE do município.",
                state.field("address.ibgeCityCode").error,
            )

            state.field("address.postalCode").onChange("88010-00a")
            state.field("address.ibgeCityCode").onChange("42054071")
            state.save()
            runCurrent()
            assertTrue(source.updateCalls.isEmpty())
        }

    @Test
    fun removeAddressSendsNull() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(complete(), source)
            assertTrue(state.hasAddress)

            state.removeAddress()

            assertFalse(state.hasAddress)
            assertEquals("", state.uf)
            state.save()
            runCurrent()
            assertNull(
                source.updateCalls
                    .single()
                    .second.address,
            )
        }

    @Test
    fun addressFieldErrorsGoToTheirFields() =
        runTest {
            val source = FakeGuestSource()
            source.updateFailures +=
                ApiError.Problem(
                    400,
                    "VALIDATION_ERROR",
                    null,
                    listOf(
                        FieldError("address.postalCode", "PATTERN", "CEP inválido"),
                        FieldError("preferences.bed", "SIZE", "Até 60"),
                    ),
                )
            source.updateFailures +=
                ApiError.Problem(
                    400,
                    "INVALID_ADDRESS",
                    "address invalid",
                    listOf(FieldError("address", "INVALID_ADDRESS", "address invalid")),
                )
            val state = edit(complete(), source)

            state.save()
            runCurrent()

            assertEquals("CEP inválido", state.field("address.postalCode").error)
            assertEquals("Até 60", state.field("preferences.bed").error)
            assertNull(state.addressMessage)

            state.save()
            runCurrent()

            assertEquals("O endereço informado é inválido.", state.addressMessage)
            assertNull(state.form.formError)
            assertNull(state.field("address.postalCode").error)
        }

    @Test
    fun dietaryConsentRefusalGoesToTheDietaryField() =
        runTest {
            val source = FakeGuestSource()
            source.updateFailures +=
                ApiError.Problem(422, "DIETARY_RESTRICTIONS_REQUIRE_CONSENT", "consent required", emptyList())
            val state = edit(complete(), source, dietaryAllowed = true)

            state.save()
            runCurrent()

            assertEquals(
                "Restrições alimentares exigem o consentimento do hóspede.",
                state.field("dietaryRestrictions").error,
            )
            assertNull(state.message)
        }

    @Test
    fun preferencesAndDietaryLengthsAreChecked() =
        runTest {
            val source = FakeGuestSource()
            val state = edit(complete(), source, dietaryAllowed = true)
            state.field("preferences.floor").onChange("x".repeat(61))
            state.field("dietaryRestrictions").onChange("x".repeat(501))

            state.save()
            runCurrent()

            assertTrue(source.updateCalls.isEmpty())
            assertEquals("Use até 60 caracteres.", state.field("preferences.floor").error)
            assertEquals("Use até 500 caracteres.", state.field("dietaryRestrictions").error)
        }

    @Test
    fun addressAndDietaryNeverReachToString() =
        runTest {
            val state = edit(complete(), dietaryAllowed = true)

            assertFalse("Flores" in state.toString())
            assertFalse(DIETARY_TEXT in state.toString())
        }

    private fun linkedTo(choice: CompanyChoice?) =
        GuestVersion(guest().copy(companyId = Option.Some(choice?.let { Uuid.parse(it.id) })), "\"1\"")

    private fun TestScope.withCompanies(
        version: GuestVersion,
        source: FakeGuestSource,
    ) = edit(version, source, permissions = setOf(MANAGE, COMPANIES_READ)).also { runCurrent() }

    private fun FakeGuestSource.sentCompanyId(): String? {
        val (_, edit) = updateCalls.single()
        return edit.companyId
    }

    @Test
    fun companyIsChosenAmongTheActiveOnes() =
        runTest {
            val source = FakeGuestSource()
            source.companies[ACME.id] = ACME
            source.companyPages[null] = Page(listOf(SUL), "c2")
            source.companyPages["c2"] = Page(listOf(MAR), null)
            val state = withCompanies(linkedTo(ACME), source)
            assertTrue(state.canChooseCompany)
            assertEquals(listOf(ACME.id), source.companyCalls)
            assertEquals("Acme Ltda", state.companyLabel)

            state.openCompanyPicker()
            runCurrent()
            val picker = assertNotNull(state.companyPicker)
            assertEquals(listOf(SUL), picker.rows)
            assertTrue(state.pickingCompany)
            picker.loadMore()
            runCurrent()
            assertEquals(listOf(SUL, MAR), picker.rows)
            assertEquals(listOf<Pair<String?, String?>>(null to null, null to "c2"), source.activeCompanyCalls)

            picker.query = "viag"
            picker.search()
            runCurrent()
            assertEquals("viag" to null, source.activeCompanyCalls.last())

            state.chooseCompany(SUL)
            assertEquals("Viagens Sul", state.companyLabel)
            assertFalse(state.pickingCompany)
            state.save()
            runCurrent()

            assertEquals(SUL.id, source.sentCompanyId())
        }

    @Test
    fun companyIsNeverClearedByOmission() =
        runTest {
            val source = FakeGuestSource()
            // A leitura do nome falha, e o campo mostra o texto genérico, mas salvar reenvia o vínculo lido.
            val failing = withCompanies(linkedTo(ACME), source)
            assertEquals("Empresa vinculada", failing.companyLabel)
            failing.field("fullName").onChange("Maria Editada")
            failing.save()
            runCurrent()
            assertEquals(ACME.id, source.sentCompanyId())

            val explicit = FakeGuestSource()
            explicit.companies[ACME.id] = ACME
            val state = withCompanies(linkedTo(ACME), explicit)
            state.chooseCompany(null)
            assertNull(state.companyId)
            assertEquals("Sem empresa", state.companyLabel)
            state.save()
            runCurrent()

            assertNull(explicit.sentCompanyId())
        }

    @Test
    fun savingBeforeTheCompanyNameArrivesStillSendsTheLinkedOne() =
        runTest {
            val source = FakeGuestSource()
            source.companies[ACME.id] = ACME
            val gate = CompletableDeferred<Unit>()
            source.companyGates += gate
            val state = withCompanies(linkedTo(ACME), source)

            state.save()
            runCurrent()
            gate.complete(Unit)
            runCurrent()

            assertEquals(ACME.id, source.sentCompanyId())
        }

    @Test
    fun savingWithoutTouchingTheCompanyResendsTheOneRead() =
        runTest {
            val source = FakeGuestSource()
            source.companies[ACME.id] = ACME
            val linked = withCompanies(linkedTo(ACME), source)
            linked.field("notes").onChange("Chega tarde")
            linked.save()
            runCurrent()
            assertEquals(ACME.id, source.sentCompanyId())

            val bare = FakeGuestSource()
            val none = withCompanies(linkedTo(null), bare)
            assertEquals("Sem empresa", none.companyLabel)
            none.save()
            runCurrent()
            assertNull(bare.sentCompanyId())

            val undefined = FakeGuestSource()
            val unset = withCompanies(GuestVersion(guest(), "\"1\""), undefined)
            unset.save()
            runCurrent()
            assertNull(undefined.sentCompanyId())
            assertTrue(undefined.companyCalls.isEmpty())
        }

    @Test
    fun companyIsKeptWithoutCompaniesRead() =
        runTest {
            val source = FakeGuestSource()
            source.companies[ACME.id] = ACME
            val state = edit(linkedTo(ACME), source)
            runCurrent()

            assertFalse(state.canChooseCompany)
            assertNull(state.companyPicker)
            assertEquals("Empresa vinculada", state.companyLabel)
            state.openCompanyPicker()
            state.chooseCompany(SUL)
            state.chooseCompany(null)
            assertFalse(state.pickingCompany)
            state.save()
            runCurrent()

            assertEquals(ACME.id, source.sentCompanyId())
            assertTrue(source.companyCalls.isEmpty())
            assertTrue(source.activeCompanyCalls.isEmpty())
        }

    @Test
    fun linkedInactiveCompanyIsShownAndKeptOnSave() =
        runTest {
            val source = FakeGuestSource()
            val old = ACME.copy(active = false)
            source.companies[ACME.id] = old
            val state = withCompanies(linkedTo(old), source)
            assertEquals("Acme Ltda (desativada)", state.companyLabel)

            state.field("fullName").onChange("Maria Editada")
            state.save()
            runCurrent()

            assertEquals(ACME.id, source.sentCompanyId())
            assertEquals(GuestText.SAVED, state.message)
            assertNull(state.companyMessage)
            assertTrue(state.saved)
        }

    @Test
    fun inactiveCompanyRefusalGoesToTheField() =
        runTest {
            val source = FakeGuestSource()
            source.companies[ACME.id] = ACME
            source.updateFailures += ApiError.Problem(422, "COMPANY_INACTIVE", "x", emptyList())
            source.updateFailures += ApiError.Problem(422, "UNKNOWN_COMPANY", "y", emptyList())
            val state = withCompanies(linkedTo(ACME), source)
            state.chooseCompany(SUL)

            state.save()
            runCurrent()
            assertEquals("A empresa está inativa.", state.companyMessage)
            assertNull(state.message)
            assertFalse(state.saved)

            state.save()
            runCurrent()
            assertEquals("A empresa informada não existe.", state.companyMessage)

            state.chooseCompany(MAR)
            assertNull(state.companyMessage)
        }

    @Test
    fun preconditionFailedRereadsTheLinkedCompany() =
        runTest {
            val source = FakeGuestSource()
            source.companies[ACME.id] = ACME
            source.companies[SUL.id] = SUL
            source.updateFailures += ApiError.PreconditionFailed(null)
            val first = linkedTo(ACME)
            val newer = GuestVersion(first.guest.copy(companyId = Option.Some(Uuid.parse(SUL.id))), "\"5\"")
            val state = withCompanies(first, source)
            source.profiles[first.guest.id.toString()] = newer

            state.save()
            runCurrent()

            assertEquals(SUL.id, state.companyId)
            assertEquals("Viagens Sul", state.companyLabel)
        }
}
