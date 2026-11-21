package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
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

private const val MANAGE = "guests.profiles.manage"
private const val SECRET_DESCRIPTION = "Descrição reservada 7Q"
private const val GENDER_CODE = "GENDER_DESCRIPTION_REQUIRES_OTHER_GENDER"
private const val SERVER_GENDER_TEXT = "A descrição do gênero só vale com o gênero OTHER."

@OptIn(ExperimentalCoroutinesApi::class)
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
    ): GuestEditState {
        source.profiles.putIfAbsent(version.guest.id.toString(), version)
        return GuestEditState(
            source = source,
            current = version,
            permissions = permissions,
            scope = backgroundScope,
            onSaved = { recorder.saved += it },
            onReread = { recorder.reread += it },
        )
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
                "O endereço gravado é brasileiro: com outro país de residência, o servidor recusa a alteração.",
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
}
