package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.http.Page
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
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"

/**
 * Uma porta com portões: cada busca por nome e cada leitura de perfil espera o portão do seu nome ou id, sem atender
 * ao cancelamento (como uma chamada que não coopera). Assim a resposta antiga chega depois da nova, e só a geração do
 * *state holder* a descarta.
 */
private class GatedGuestSource(
    val inner: FakeGuestSource = FakeGuestSource(),
) : GuestSource by inner {
    val nameGates = mutableMapOf<String, CompletableDeferred<Unit>>()
    val profileGates = ArrayDeque<CompletableDeferred<GuestVersion>>()

    override suspend fun searchByName(
        name: String,
        cursor: String?,
    ): Page<GuestResponse> {
        val gate = nameGates[name]
        if (gate != null) withContext(NonCancellable) { gate.await() }
        return inner.searchByName(name, cursor)
    }

    override suspend fun profile(id: String): GuestVersion {
        val gate = profileGates.removeFirstOrNull() ?: return inner.profile(id)
        inner.profileCalls += id
        return withContext(NonCancellable) { gate.await() }
    }
}

/** Ataque do testador aos *state holders* da área Hóspedes (M5 E01): respostas antigas, recusas no campo e o `412`. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestStatesAtaqueTest {
    private fun TestScope.search(source: GuestSource) = GuestSearchState(source, setOf(READ), backgroundScope)

    @Test
    fun documentCountryInvalidGoesToTheCountryField() =
        runTest {
            val source =
                FakeGuestSource().apply {
                    searchFailure =
                        ApiError.Problem(
                            400,
                            "DOCUMENT_COUNTRY_INVALID",
                            "issuingCountry inválido",
                            listOf(FieldError("issuingCountry", "DOCUMENT_COUNTRY_INVALID", "inválido")),
                        )
                }
            val state = search(source)
            state.documentType = "PASSPORT"
            state.documentNumber = "AB123456"
            state.issuingCountry = "ZZ"
            state.searchByDocument()
            runCurrent()

            assertEquals(1, source.documentCalls.size)
            val message = state.countryError
            assertTrue(!message.isNullOrBlank(), "sem erro no campo do país")
            assertFalse("DOCUMENT_COUNTRY_INVALID" in message, message)
            assertNull(state.numberError)
            assertNull(state.error)
        }

    @Test
    fun staleNameResponseNeverReplacesTheNewerSearch() =
        runTest {
            val old = guest(fullName = "Maria Antiga")
            val newer = guest(fullName = "Joana Nova")
            val gated = GatedGuestSource()
            gated.nameGates["Maria"] = CompletableDeferred()
            val state = search(gated)
            state.name = "Maria"
            state.searchByName()
            runCurrent()
            assertTrue(state.searching)

            gated.inner.namePages[null] = Page(listOf(newer), null)
            state.name = "Joana"
            state.searchByName()
            runCurrent()
            assertEquals(listOf("Joana Nova"), state.results.map { it.name })

            // A resposta da busca antiga chega agora, com outro conteúdo e um cursor.
            gated.inner.namePages[null] = Page(listOf(old), "c-velho")
            gated.nameGates.getValue("Maria").complete(Unit)
            runCurrent()

            assertEquals(listOf("Joana Nova"), state.results.map { it.name })
            assertFalse(state.hasMore, "o cursor da busca antiga passou a valer")
            assertFalse(state.searching)
        }

    @Test
    fun staleNameFailureDoesNotShowOverTheNewerSearch() =
        runTest {
            val gated = GatedGuestSource()
            gated.nameGates["Maria"] = CompletableDeferred()
            val state = search(gated)
            state.name = "Maria"
            state.searchByName()
            runCurrent()

            gated.inner.namePages[null] = Page(listOf(guest(fullName = "Joana Nova")), null)
            state.name = "Joana"
            state.searchByName()
            runCurrent()

            gated.inner.searchFailure = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            gated.nameGates.getValue("Maria").complete(Unit)
            runCurrent()

            assertNull(state.error)
            assertEquals(listOf("Joana Nova"), state.results.map { it.name })
        }

    @Test
    fun staleProfileReloadIsDiscarded() =
        runTest {
            val id = Uuid.random()
            val gated = GatedGuestSource()
            val first = CompletableDeferred<GuestVersion>()
            gated.profileGates += first
            val state = GuestProfileState(gated, id.toString(), setOf(READ, MANAGE), backgroundScope)
            runCurrent()
            assertTrue(state.loading)

            val fresh = GuestVersion(guest(id = id, fullName = "Maria Nova"), "\"9\"")
            gated.inner.profiles[id.toString()] = fresh
            state.reload()
            runCurrent()
            assertEquals(fresh, state.version)

            first.complete(GuestVersion(guest(id = id, fullName = "Maria Antiga"), "\"1\""))
            runCurrent()

            assertEquals(fresh, state.version, "a leitura antiga trocou a versão (e o ETag) mais nova")
            assertFalse(state.loading)
        }

    @Test
    fun staleProfileOfTheMergedGuestDoesNotReplaceTheSurvivor() =
        runTest {
            val survivorId = Uuid.random()
            val merged =
                GuestVersion(
                    guest(status = GuestResponse.Status.MERGED, mergedInto = survivorId, fullName = "Unificado"),
                    "\"2\"",
                )
            val survivor = GuestVersion(guest(id = survivorId, fullName = "Sobrevivente"), "\"7\"")
            val gated = GatedGuestSource()
            gated.inner.profiles[merged.guest.id.toString()] = merged
            gated.inner.profiles[survivorId.toString()] = survivor
            val state = GuestProfileState(gated, merged.guest.id.toString(), setOf(READ, MANAGE), backgroundScope)
            runCurrent()

            val late = CompletableDeferred<GuestVersion>()
            gated.profileGates += late
            state.reload()
            runCurrent()
            state.openMergedInto()
            runCurrent()
            assertEquals(survivor, state.version)

            late.complete(merged)
            runCurrent()

            assertEquals(survivor, state.version)
            assertEquals(survivorId.toString(), state.guestId)
            assertTrue(state.canEdit)
        }

    @Test
    fun putAfterPreconditionRereadAsMergedIsBlocked() =
        runTest {
            val source = FakeGuestSource()
            val active = GuestVersion(guest(fullName = "Maria"), "\"1\"")
            val merged =
                GuestVersion(
                    active.guest.copy(status = GuestResponse.Status.MERGED),
                    "\"4\"",
                )
            source.profiles[active.guest.id.toString()] = merged
            source.updateFailures += ApiError.PreconditionFailed(null)
            val reread = mutableListOf<GuestVersion>()
            val state =
                GuestEditState(source, active, setOf(MANAGE), backgroundScope, onReread = { reread += it })

            state.save()
            runCurrent()
            assertEquals(listOf(merged), reread)
            assertFalse(state.canSave, "o perfil relido está unificado e ainda aceita salvar")

            state.save()
            runCurrent()
            assertEquals(1, source.updateCalls.size, "o PUT foi a um perfil unificado")
        }

    @Test
    fun profileEditReopenedAfterRereadAsMergedIsNotOffered() =
        runTest {
            val source = FakeGuestSource()
            val active = GuestVersion(guest(fullName = "Maria"), "\"1\"")
            source.profiles[active.guest.id.toString()] = active
            val profile = GuestProfileState(source, active.guest.id.toString(), setOf(READ, MANAGE), backgroundScope)
            runCurrent()
            profile.startEdit()
            source.profiles[active.guest.id.toString()] =
                GuestVersion(active.guest.copy(status = GuestResponse.Status.MERGED), "\"4\"")
            source.updateFailures += ApiError.PreconditionFailed(null)

            profile.edit!!.save()
            runCurrent()

            assertFalse(profile.canEdit)
            assertFalse(profile.edit?.canSave ?: false)
            assertTrue(profile.statusNotice != null)
        }

    @Test
    fun failedRereadKeepsTheTypedEditAndDoesNotReplaceTheVersion() =
        runTest {
            val source = FakeGuestSource()
            val first = GuestVersion(guest(fullName = "Maria Antiga"), "\"1\"")
            source.updateFailures += ApiError.PreconditionFailed(null)
            source.profileFailure = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val reread = mutableListOf<GuestVersion>()
            val state = GuestEditState(source, first, setOf(MANAGE), backgroundScope, onReread = { reread += it })
            state.form.fields
                .first { it.name == "fullName" }
                .onChange("Maria Digitada")

            state.save()
            runCurrent()

            val message = state.message.orEmpty()
            assertTrue(message.startsWith(GuestText.STALE_NOT_RELOADED), message)
            assertTrue("Você não tem permissão para esta ação." in message, message)
            assertFalse("ACCESS_DENIED" in message, message)
            assertTrue(reread.isEmpty(), "chamou onReread sem perfil relido")
            assertEquals(
                "Maria Digitada",
                state.form.fields
                    .first { it.name == "fullName" }
                    .text,
            )
            assertEquals(1, source.updateCalls.size, "reenviou sozinho depois do 412")
        }

    @Test
    fun blankOptionalFieldsGoAsNullInTheEdit() =
        runTest {
            val source = FakeGuestSource()
            val read = GuestVersion(guest(gender = GuestResponse.Gender.FEMALE), "\"1\"")
            val state = GuestEditState(source, read, setOf(MANAGE), backgroundScope)
            for (name in listOf("socialName", "email", "phone", "notes", "nationality", "residenceCountry")) {
                state.form.fields
                    .first { it.name == name }
                    .onChange("   ")
            }

            state.save()
            runCurrent()

            val sent = source.updateCalls.single().second
            assertNull(sent.socialName)
            assertNull(sent.email)
            assertNull(sent.phone)
            assertNull(sent.notes)
            assertNull(sent.nationality)
            assertNull(sent.residenceCountry)
            assertNull(sent.genderDescription)
        }

    @Test
    fun clearingTheGenderSendsNullGenderAndNullDescription() =
        runTest {
            val source = FakeGuestSource()
            val read =
                GuestVersion(guest(gender = GuestResponse.Gender.OTHER, genderDescription = "descrição"), "\"1\"")
            val state = GuestEditState(source, read, setOf(MANAGE), backgroundScope)
            state.selectGender("")

            state.save()
            runCurrent()

            val sent = source.updateCalls.single().second
            assertNull(sent.gender)
            assertNull(sent.genderDescription)
        }

    @Test
    fun unknownGenderChoiceIsIgnored() =
        runTest {
            val read = GuestVersion(guest(gender = GuestResponse.Gender.FEMALE), "\"1\"")
            val state = GuestEditState(FakeGuestSource(), read, setOf(MANAGE), backgroundScope)
            state.selectGender("QUARANTINE")
            assertEquals("FEMALE", state.gender)
        }
}
