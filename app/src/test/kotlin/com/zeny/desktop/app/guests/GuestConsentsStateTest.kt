package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.sdk.model.ConsentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val DIETARY = "DIETARY_RESTRICTIONS"
private const val WAIT = "Aguarde a gravação terminar para editar."

/** A aba Consentimentos e a trava única de escrita do perfil. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestConsentsStateTest {
    private fun FakeGuestSource.with(version: GuestVersion) = apply { profiles[version.guest.id.toString()] = version }

    private fun TestScope.profile(
        source: FakeGuestSource,
        version: GuestVersion,
        permissions: Set<String> = setOf(READ, MANAGE),
    ): GuestProfileState {
        source.with(version)
        return GuestProfileState(source, version.guest.id.toString(), permissions, backgroundScope).also {
            runCurrent()
        }
    }

    private fun FakeGuestSource.withConsents(
        version: GuestVersion,
        vararg items: ConsentResponse,
    ) = apply { consentLists[version.guest.id.toString()] = items.toMutableList() }

    private fun GuestProfileState.grant(
        purpose: String = "MARKETING",
        source: String = "PHONE",
    ) {
        consents.grantPurpose = purpose
        consents.grantSource = source
        consents.grant()
    }

    private fun GuestProfileState.revoke(
        consentId: String,
        source: String = "EMAIL",
    ) {
        consents.revoke(consentId)
        consents.chooseRevokeSource(source)
        consents.confirmRevoke()
    }

    private val active = GuestVersion(guest(), "\"1\"")

    @Test
    fun loadsTheListWithTheProfileAndOnReload() =
        runTest {
            val source = FakeGuestSource()
            source.withConsents(active, consent(active.guest.id))
            val state = profile(source, active)

            assertEquals(listOf(active.guest.id.toString()), source.consentCalls)
            assertEquals(1, state.consents.items.size)
            assertFalse(state.consents.loading)

            state.reload()
            runCurrent()

            assertEquals(2, source.consentCalls.size)
        }

    @Test
    fun loadFailureShowsTheCatalogMessage() =
        runTest {
            val source = FakeGuestSource()
            source.consentsFailure = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val state = profile(source, active)

            assertEquals("Você não tem permissão para esta ação.", state.consents.loadError)
            assertFalse(state.consents.hasActiveDietaryConsent)
        }

    @Test
    fun grantSendsPurposeAndSourceAndRereadsTheListAndTheProfile() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, active)
            assertTrue(state.consents.canGrant)
            assertFalse(state.consents.hasActiveDietaryConsent)

            state.grant(DIETARY, "PHONE")
            runCurrent()

            assertEquals(listOf(Triple(active.guest.id.toString(), DIETARY, "PHONE")), source.grantCalls)
            assertEquals(2, source.consentCalls.size)
            assertEquals(2, source.profileCalls.size)
            assertEquals("\"2\"", state.version?.etag)
            assertTrue(state.consents.hasActiveDietaryConsent)
            assertFalse(state.writeBusy)
            assertFalse(state.consents.busy)
        }

    @Test
    fun grantNeedsPurposeAndSource() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, active)
            state.consents.grantPurpose = "MARKETING"

            state.consents.grant()
            runCurrent()

            assertTrue(source.grantCalls.isEmpty())
            assertEquals("Escolha a finalidade e a origem.", state.consents.error)
        }

    @Test
    fun grantFailureShowsTheCatalogMessageAndReleasesTheLock() =
        runTest {
            val source = FakeGuestSource()
            source.consentFailure = ApiError.Problem(403, "ACCESS_DENIED", "Forbidden", emptyList())
            val state = profile(source, active)

            state.grant()
            runCurrent()

            assertEquals("Você não tem permissão para esta ação.", state.consents.error)
            assertFalse(state.writeBusy)
            assertTrue(state.canEdit)
            assertEquals("\"1\"", state.version?.etag)
        }

    @Test
    fun grantIsOnlyOfferedOnAnActiveProfile() =
        runTest {
            val merged = GuestVersion(guest(status = GuestResponse.Status.MERGED), "\"1\"")
            val source = FakeGuestSource()
            val state = profile(source, merged)

            assertFalse(state.consents.canGrant)
            state.grant()
            runCurrent()

            assertTrue(source.grantCalls.isEmpty())
        }

    @Test
    fun revokeIsOfferedOnANonActiveProfile() =
        runTest {
            val anonymized = GuestVersion(guest(status = GuestResponse.Status.ANONYMIZED), "\"1\"")
            val source = FakeGuestSource()
            val marketing = consent(anonymized.guest.id)
            source.withConsents(anonymized, marketing)
            val state = profile(source, anonymized)

            assertTrue(state.consents.canRevoke)
            state.revoke(marketing.id.toString(), "EMAIL")
            runCurrent()

            assertEquals(
                listOf(Triple(anonymized.guest.id.toString(), marketing.id.toString(), "EMAIL")),
                source.revokeCalls,
            )
            assertFalse(
                state.consents.items
                    .single()
                    .active,
            )
        }

    @Test
    fun revokeWaitsForTheConfirmationAndTheSource() =
        runTest {
            val source = FakeGuestSource()
            val marketing = consent(active.guest.id)
            source.withConsents(active, marketing)
            val state = profile(source, active)

            state.consents.revoke(marketing.id.toString())
            assertSame(marketing, state.consents.pendingRevoke)
            assertNull(state.consents.revokeWarning)
            state.consents.confirmRevoke()
            runCurrent()
            assertTrue(source.revokeCalls.isEmpty(), "revogou sem a origem")

            state.consents.cancelRevoke()
            assertNull(state.consents.pendingRevoke)
            state.consents.chooseRevokeSource("PHONE")
            state.consents.confirmRevoke()
            runCurrent()

            assertTrue(source.revokeCalls.isEmpty(), "revogou sem confirmação")
        }

    @Test
    fun withoutManageThereAreNoActions() =
        runTest {
            val source = FakeGuestSource()
            val marketing = consent(active.guest.id)
            source.withConsents(active, marketing)
            val state = profile(source, active, permissions = setOf(READ))

            assertFalse(state.consents.canGrant)
            assertFalse(state.consents.canRevoke)
            state.grant()
            state.revoke(marketing.id.toString())
            runCurrent()

            assertTrue(source.grantCalls.isEmpty())
            assertTrue(source.revokeCalls.isEmpty())
        }

    @Test
    fun consentLinesShowWhenAndBySource() =
        runTest {
            val id = active.guest.id
            val source = FakeGuestSource()
            val state = profile(source, active)
            val consents = state.consents

            assertEquals(
                "Marketing: ativo, concedido em 20/11/2026 10:00 (Presencial)",
                consents.line(consent(id)),
            )
            assertEquals(
                "Restrições alimentares: revogado em 21/11/2026 09:00 (Telefone); " +
                    "concedido em 20/11/2026 10:00 (Presencial)",
                consents.line(
                    consent(
                        id,
                        ConsentResponse.Purpose.DIETARY_RESTRICTIONS,
                        active = false,
                        revokedAt = "2026-11-21T12:00:00Z",
                        revokedSource = ConsentResponse.RevokedSource.PHONE,
                    ),
                ),
            )
            assertEquals(
                "Marketing: substituído numa unificação de perfis em 22/11/2026 08:30; " +
                    "concedido em 20/11/2026 10:00 (Presencial)",
                consents.line(consent(id, active = false, supersededAt = "2026-11-22T11:30:00Z")),
            )
        }

    // --- a trava única de escrita ---

    @Test
    fun consentWriteRereadsTheProfileETag() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, active)

            state.grant()
            runCurrent()
            state.startEdit()
            assertNotNull(state.edit).save()
            runCurrent()

            assertEquals(listOf("\"2\""), source.updateCalls.map { it.first.etag })
        }

    @Test
    fun consentWriteIsRefusedWhileEditIsOpen() =
        runTest {
            val source = FakeGuestSource()
            val marketing = consent(active.guest.id)
            source.withConsents(active, marketing)
            val state = profile(source, active)
            state.startEdit()
            assertNotNull(state.edit)

            assertFalse(state.consents.canGrant)
            assertFalse(state.consents.canRevoke)
            assertEquals("Conclua ou cancele a edição dos Dados.", state.consents.manageHint)
            state.grant()
            state.revoke(marketing.id.toString())
            runCurrent()

            assertTrue(source.grantCalls.isEmpty())
            assertTrue(source.revokeCalls.isEmpty())
            assertFalse(state.writeBusy)
        }

    @Test
    fun editIsBlockedWhileAConsentWriteIsInFlight() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, active)
            val gate = CompletableDeferred<Unit>()
            source.consentGate = gate
            state.selectTab(GuestTab.CONSENTS)
            state.grant()
            runCurrent()
            assertTrue(state.consents.busy)
            assertTrue(state.writeBusy)

            state.selectTab(GuestTab.DATA)
            assertFalse(state.canEdit)
            assertEquals(WAIT, state.editHint)
            assertFalse(state.canDismiss, "o perfil fecha com a escrita em voo")
            state.startEdit()
            assertNull(state.edit, "a edição abriu com o consentimento em voo")

            gate.complete(Unit)
            runCurrent()

            assertTrue(state.canEdit)
            assertNull(state.editHint)
            assertTrue(state.canDismiss)
        }

    @Test
    fun editStaysBlockedUntilTheRereadAfterAConsentEnds() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, active)
            val reread = CompletableDeferred<Unit>()
            source.profileGates += reread

            state.grant()
            runCurrent()

            assertEquals(1, source.grantCalls.size)
            assertFalse(state.consents.busy, "o POST terminou")
            assertTrue(state.writeBusy, "a escrita terminou antes da releitura")
            assertFalse(state.canEdit)
            state.startEdit()
            assertNull(state.edit, "a edição abriu antes da releitura")

            reread.complete(Unit)
            runCurrent()

            assertEquals("\"2\"", state.version?.etag)
            assertTrue(state.canEdit)
            state.startEdit()
            assertNotNull(state.edit).save()
            runCurrent()
            assertEquals(listOf("\"2\""), source.updateCalls.map { it.first.etag })
        }

    @Test
    fun failedRereadAfterAConsentReleasesTheLock() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, active)
            val reread = CompletableDeferred<Unit>()
            source.profileGates += reread

            state.grant()
            runCurrent()
            source.profileFailure = ApiError.Network(java.io.IOException("sem rede"))
            reread.complete(Unit)
            runCurrent()

            assertFalse(state.writeBusy)
            assertEquals("\"1\"", state.version?.etag)
            assertTrue(state.canEdit)
        }

    @Test
    fun staleRereadNeverReplacesANewerVersion() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, active)
            val reread = CompletableDeferred<Unit>()
            source.profileGates += reread
            state.grant()
            runCurrent()

            val newer = GuestVersion(active.guest.copy(fullName = "Maria Mais Nova"), "\"9\"")
            state.replaceVersion(newer)
            reread.complete(Unit)
            runCurrent()

            assertSame(newer, state.version, "a releitura antiga trocou a versão mais nova")
            assertFalse(state.writeBusy)
        }

    @Test
    fun reloadAndOpenSurvivorAreBlockedWhileAWriteIsInFlight() =
        runTest {
            val survivor = GuestVersion(guest(fullName = "Sobrevivente"), "\"7\"")
            val merged =
                GuestVersion(guest(status = GuestResponse.Status.MERGED, mergedInto = survivor.guest.id), "\"3\"")
            val source = FakeGuestSource().with(survivor)
            val marketing = consent(merged.guest.id)
            source.withConsents(merged, marketing)
            val state = profile(source, merged)
            val gate = CompletableDeferred<Unit>()
            source.consentGate = gate
            state.revoke(marketing.id.toString())
            runCurrent()
            assertTrue(state.writeBusy)
            val reads = source.profileCalls.size

            state.reload()
            state.openMergedInto()
            runCurrent()

            assertEquals(reads, source.profileCalls.size, "releu com a escrita em voo")
            assertEquals(merged.guest.id.toString(), state.guestId, "abriu o sobrevivente com a escrita em voo")

            gate.complete(Unit)
            runCurrent()
            assertFalse(state.writeBusy)
            assertEquals(merged.guest.id.toString(), source.profileCalls.last(), "releu outro perfil")

            state.openMergedInto()
            runCurrent()
            assertEquals(survivor.guest.id.toString(), state.guestId)
        }

    @Test
    fun aSupersededReloadNeverLeavesLoadingStuck() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, active)
            val late = CompletableDeferred<Unit>()
            source.profileGates += late
            state.reload()
            runCurrent()
            assertTrue(state.loading)

            val newer = GuestVersion(active.guest.copy(fullName = "Maria Nova"), "\"5\"")
            state.replaceVersion(newer)

            assertFalse(state.loading, "o loading ficou preso depois da troca de versão")
            late.complete(Unit)
            runCurrent()

            assertSame(newer, state.version)
            assertFalse(state.loading)
        }

    @Test
    fun documentAndConsentAreNeverInFlightTogether() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, active)
            val documentGate = CompletableDeferred<Unit>()
            source.writeGate = documentGate
            state.documents.draftType = "RG"
            state.documents.draftNumber = "123456789"
            state.documents.add()
            runCurrent()
            assertTrue(state.writeBusy)

            assertFalse(state.consents.canGrant)
            state.grant()
            runCurrent()
            assertTrue(source.grantCalls.isEmpty(), "o consentimento foi com o documento em voo")

            documentGate.complete(Unit)
            runCurrent()
            source.writeGate = null
            val consentGate = CompletableDeferred<Unit>()
            source.consentGate = consentGate
            state.grant()
            runCurrent()
            assertTrue(state.writeBusy)

            state.documents.draftNumber = "987654321"
            state.documents.add()
            runCurrent()
            assertEquals(1, source.addCalls.size, "o documento foi com o consentimento em voo")

            consentGate.complete(Unit)
            runCurrent()
            assertFalse(state.writeBusy)
        }

    @Test
    fun revokingDietaryConsentWarnsAndClearsTheField() =
        runTest {
            val withDiet =
                GuestVersion(guest().copy(dietaryRestrictions = Option.Some("Sem glúten")), "\"1\"")
            val source = FakeGuestSource()
            val dietary = consent(withDiet.guest.id, ConsentResponse.Purpose.DIETARY_RESTRICTIONS)
            source.withConsents(withDiet, dietary)
            val state = profile(source, withDiet)
            assertTrue(state.consents.hasActiveDietaryConsent)

            state.consents.revoke(dietary.id.toString())
            assertEquals("Revogar apaga as restrições alimentares gravadas.", state.consents.revokeWarning)
            state.consents.chooseRevokeSource("IN_PERSON")
            state.consents.confirmRevoke()
            runCurrent()

            assertFalse(state.consents.hasActiveDietaryConsent)
            assertEquals(Option.Some(null), state.version?.guest?.dietaryRestrictions)
            state.startEdit()
            val edit = assertNotNull(state.edit)
            assertTrue(edit.dietaryLocked)
            assertEquals("Exige o consentimento \"Restrições alimentares\" ativo.", edit.dietaryHint)
            assertEquals(
                "",
                edit.form.fields
                    .first { it.name == "dietaryRestrictions" }
                    .text,
            )
            edit.save()
            runCurrent()
            assertNull(
                source.updateCalls
                    .single()
                    .second.dietaryRestrictions,
            )
        }

    @Test
    fun grantChoicesOutsideTheClosedListsAreIgnored() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, active)

            state.consents.grantPurpose = "NEWSLETTER"
            state.consents.grantSource = "FAX"
            assertNull(state.consents.grantPurpose)
            assertNull(state.consents.grantSource)
            state.consents.grant()
            runCurrent()

            assertTrue(source.grantCalls.isEmpty())
            assertEquals("Escolha a finalidade e a origem.", state.consents.error)

            state.consents.grantPurpose = DIETARY
            state.consents.grantSource = "PHONE"
            state.consents.grantPurpose = "NEWSLETTER"
            assertEquals(DIETARY, state.consents.grantPurpose, "um valor fora da lista apagou a escolha")
            state.consents.grantPurpose = null
            assertNull(state.consents.grantPurpose)
        }

    @Test
    fun rereadWithoutTheReservedLockDoesNothing() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, active)
            val calls = source.profileCalls.size

            state.rereadVersion(active.guest.id.toString())
            runCurrent()

            assertFalse(state.writeBusy)
            assertEquals(calls, source.profileCalls.size, "releu sem a trava reservada")
        }

    @Test
    fun consentActionsExplainAnotherProfileWriteButNotTheirOwnReread() =
        runTest {
            val source = FakeGuestSource()
            val sensitiveGate = CompletableDeferred<Unit>()
            source.sensitiveGate = sensitiveGate
            val state = profile(source, active)
            state.selectTab(GuestTab.SENSITIVE)
            runCurrent()
            state.sensitive.chooseRaceColor("WHITE")
            state.sensitive.save()
            runCurrent()
            state.selectTab(GuestTab.CONSENTS)

            assertFalse(state.consents.canGrant)
            assertEquals("Aguarde a outra gravação do perfil terminar.", state.consents.manageHint)
            sensitiveGate.complete(Unit)
            runCurrent()
            assertNull(state.consents.manageHint)

            val reread = CompletableDeferred<Unit>()
            source.profileGates += reread
            state.grant()
            runCurrent()
            assertFalse(state.consents.busy, "o POST terminou")
            assertTrue(state.writeBusy, "a releitura do próprio consentimento terminou cedo")

            assertNull(state.consents.manageHint, "a própria releitura virou \"outra gravação\"")
            reread.complete(Unit)
            runCurrent()
            assertNull(state.consents.manageHint)
        }

    @Test
    fun listLoadingEndsWithoutWaitingForTheHotelZone() =
        runTest {
            val source = FakeGuestSource()
            val zoneGate = CompletableDeferred<Unit>()
            source.zoneGate = zoneGate
            source.withConsents(active, consent(active.guest.id))
            val state = profile(source, active)

            assertEquals(1, state.consents.items.size)
            assertFalse(state.consents.loading, "a lista esperou o fuso do hotel")
            zoneGate.complete(Unit)
            runCurrent()
            assertFalse(state.consents.loading)
        }

    @Test
    fun failedRereadAfterAConsentWarnsInTheNotice() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, active)
            val reread = CompletableDeferred<Unit>()
            source.profileGates += reread

            state.grant()
            runCurrent()
            source.profileFailure = ApiError.Problem(503, "SERVICE_UNAVAILABLE", "down", emptyList())
            reread.complete(Unit)
            runCurrent()

            assertEquals("Não foi possível reler o perfil. Feche e abra de novo antes de editar.", state.notice)
            assertFalse(state.writeBusy)
        }

    @Test
    fun failedRereadNoticeLeavesWhenTheNextWriteChangesTheVersion() =
        runTest {
            val stale = "Não foi possível reler o perfil. Feche e abra de novo antes de editar."
            val down = ApiError.Problem(503, "SERVICE_UNAVAILABLE", "down", emptyList())
            val source = FakeGuestSource()
            val state = profile(source, active)

            fun failReread() {
                val reread = CompletableDeferred<Unit>()
                source.profileGates += reread
                state.grant()
                runCurrent()
                source.profileFailure = down
                reread.complete(Unit)
                runCurrent()
                source.profileFailure = null
                assertEquals(stale, state.notice)
            }

            // Uma escrita sem ETag que relê o perfil com sucesso.
            failReread()
            state.grant(purpose = "DIETARY_RESTRICTIONS")
            runCurrent()
            assertNull(state.notice, "a releitura que deu certo deixou o aviso")

            // Uma escrita que devolve a versão nova.
            failReread()
            state.selectTab(GuestTab.SENSITIVE)
            state.sensitive.chooseRaceColor("WHITE")
            state.sensitive.save()
            runCurrent()
            assertEquals(1, source.sensitiveCalls.size)
            assertNull(state.notice, "a versão nova deixou o aviso")
        }
}
