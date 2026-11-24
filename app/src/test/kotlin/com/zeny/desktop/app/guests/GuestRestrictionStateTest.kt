package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.GuestWriteResult
import com.zeny.desktop.core.facade.LocalValidationException
import com.zeny.desktop.sdk.model.GuestResponse
import com.zeny.desktop.sdk.model.GuestRestrictionResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val PROFILES_MANAGE = "guests.profiles.manage"
private const val RESTRICTIONS_MANAGE = "guests.restrictions.manage"
private const val LIFT_QUESTION = "Retirar o hóspede da lista de restrição?"

/** A lista de restrição do perfil: o aviso, as três ações, o resumo do ADR 0010 e a trava única de escrita. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestRestrictionStateTest {
    private val permissions = setOf(READ, PROFILES_MANAGE, RESTRICTIONS_MANAGE)

    private fun restricted(
        reason: String = "Conduta inadequada",
        since: String = "2026-11-20T13:00:00Z",
    ): GuestVersion {
        val restriction = GuestRestrictionResponse(reason, Option.Undefined, since)
        return GuestVersion(guest().copy(restriction = Option.Some(restriction)), "\"1\"")
    }

    private val plain = GuestVersion(guest(), "\"1\"")

    private fun TestScope.profile(
        source: FakeGuestSource,
        version: GuestVersion,
        perms: Set<String> = permissions,
    ): GuestProfileState {
        source.profiles[version.guest.id.toString()] = version
        return GuestProfileState(source, version.guest.id.toString(), perms, backgroundScope).also { runCurrent() }
    }

    private fun GuestProfileState.restrict(reason: String) {
        restriction.openRestrict()
        restriction.reason = reason
        restriction.confirmRestrict()
    }

    private fun GuestProfileState.lift() {
        restriction.requestLift()
        restriction.confirmLift()
    }

    private val GuestRestrictionState.noActions: Boolean get() = !showRestrict && !showChange && !showLift

    @Test
    fun restrictedProfileShowsTheNoticeWithReasonAndSince() =
        runTest {
            val state = profile(FakeGuestSource(), restricted())

            assertEquals("Hóspede na lista de restrição: Conduta inadequada", state.restriction.notice)
            assertEquals("Desde 20/11/2026 10:00", state.restriction.since)
        }

    @Test
    fun withoutRestrictionThereIsNoNotice() =
        runTest {
            val state = profile(FakeGuestSource(), plain)

            assertNull(state.restriction.notice)
            assertNull(state.restriction.since)
        }

    @Test
    fun sinceIsHiddenWhenTheHotelZoneIsUnknownButTheNoticeStays() =
        runTest {
            val source = FakeGuestSource().apply { zone = null }
            val state = profile(source, restricted())

            assertEquals("Hóspede na lista de restrição: Conduta inadequada", state.restriction.notice)
            assertNull(state.restriction.since)
        }

    @Test
    fun actionsOnlyWithManagePermissionOnAnActiveProfile() =
        runTest {
            val free = profile(FakeGuestSource(), plain)
            assertTrue(free.restriction.showRestrict)
            assertFalse(free.restriction.showChange || free.restriction.showLift)

            val inList = profile(FakeGuestSource(), restricted())
            assertTrue(inList.restriction.showChange && inList.restriction.showLift)
            assertFalse(inList.restriction.showRestrict)

            val without = profile(FakeGuestSource(), restricted(), setOf(READ, PROFILES_MANAGE))
            assertTrue(without.restriction.noActions)
            assertNotNull(without.restriction.notice)

            for (status in listOf(GuestResponse.Status.MERGED, GuestResponse.Status.ANONYMIZED)) {
                val version = restricted().let { it.copy(guest = it.guest.copy(status = status)) }
                val state = profile(FakeGuestSource(), version)
                assertTrue(state.restriction.noActions, "ações no perfil $status")
                assertNotNull(state.restriction.notice, "o aviso continua no perfil $status")
            }
        }

    @Test
    fun restrictSendsTheTrimmedReasonAndReplacesTheVersion() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, plain)

            state.restrict("  Quebrou o quarto  ")
            runCurrent()

            assertEquals(plain.guest.id.toString() to "Quebrou o quarto", source.restrictCalls.single())
            assertEquals("\"2\"", state.version?.etag)
            assertEquals("Hóspede na lista de restrição: Quebrou o quarto", state.restriction.notice)
            assertFalse(state.writeBusy)
            assertFalse(state.restriction.formOpen)
            assertNull(state.restriction.error)
            assertTrue(state.saved, "a busca de quem abriu o perfil ficou velha")

            // O ETag novo vale para a edição seguinte.
            state.startEdit()
            assertNotNull(state.edit)
            state.edit?.save()
            runCurrent()
            val (sent, _) = source.updateCalls.single()
            assertEquals("\"2\"", sent.etag)
        }

    @Test
    fun changeReasonStartsEmptyAndSendsTheNewReason() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, restricted())

            state.restriction.openRestrict()
            assertEquals("", state.restriction.reason)
            state.restriction.reason = "Novo motivo"
            state.restriction.confirmRestrict()
            runCurrent()

            assertEquals("Novo motivo", source.restrictCalls.single().second)
            assertEquals("Hóspede na lista de restrição: Novo motivo", state.restriction.notice)
        }

    @Test
    fun liftAsksForConfirmationAndClearsTheNotice() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, restricted())

            state.restriction.requestLift()
            assertEquals(LIFT_QUESTION, state.restriction.liftQuestion)
            assertTrue(source.restrictCalls.isEmpty())
            state.restriction.cancelLift()
            assertNull(state.restriction.liftQuestion)

            state.lift()
            runCurrent()

            assertNull(source.restrictCalls.single().second)
            assertNull(state.restriction.notice)
            assertNull(state.restriction.liftQuestion)
            assertEquals("\"2\"", state.version?.etag)
        }

    @Test
    fun blankOrTooLongReasonIsRefusedWithoutCallingTheSource() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, plain)

            state.restrict("   ")
            assertEquals("Informe o motivo.", state.restriction.error)
            state.restriction.reason = "a".repeat(501)
            state.restriction.confirmRestrict()
            assertEquals("O motivo tem no máximo 500 caracteres.", state.restriction.error)
            runCurrent()

            assertTrue(source.restrictCalls.isEmpty())
            assertFalse(state.writeBusy)
            state.restriction.reason = "a".repeat(500)
            state.restriction.confirmRestrict()
            runCurrent()
            assertEquals(1, source.restrictCalls.size)
        }

    @Test
    fun summaryResultConcludesWithoutProfileFields() =
        runTest {
            val source = FakeGuestSource().apply { restrictAnswersSummary = true }
            val state = profile(source, plain)
            val before = state.version?.guest
            val reads = source.profileCalls.size

            state.restrict("Motivo sigiloso")
            runCurrent()

            assertEquals("Hóspede na lista de restrição", state.restriction.notice)
            assertNull(state.restriction.since)
            assertEquals("\"2\"", state.version?.etag)
            assertEquals(before, state.version?.guest, "nenhum campo do perfil antigo foi reescrito")
            assertEquals(reads, source.profileCalls.size, "o resumo não relê o perfil")
            assertFalse(state.writeBusy)
            assertNull(state.restriction.error)

            state.lift()
            runCurrent()

            assertNull(state.restriction.notice)
            assertEquals("\"3\"", state.version?.etag)
            assertEquals(reads, source.profileCalls.size)
        }

    @Test
    fun aRereadReplacesTheSummaryNotice() =
        runTest {
            val source = FakeGuestSource().apply { restrictAnswersSummary = true }
            val state = profile(source, plain)
            state.restrict("Motivo")
            runCurrent()

            state.reload()
            runCurrent()

            assertEquals("Hóspede na lista de restrição: Motivo", state.restriction.notice)
        }

    @Test
    fun restrictionWriteIsRefusedWhileEditIsOpen() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, plain)
            state.startEdit()
            assertNotNull(state.edit)

            state.restrict("Motivo")
            runCurrent()

            assertTrue(source.restrictCalls.isEmpty())
            assertEquals(GuestText.FINISH_EDIT_FIRST, state.restriction.error)
            assertFalse(state.writeBusy)
        }

    @Test
    fun editIsBlockedWhileARestrictionWriteIsInFlight() =
        runTest {
            val source = FakeGuestSource()
            val gate = CompletableDeferred<Unit>()
            source.restrictGate = gate
            val state = profile(source, plain)

            state.restrict("Motivo")
            runCurrent()

            assertTrue(state.writeBusy)
            assertTrue(state.restriction.busy)
            assertFalse(state.canEdit)
            state.startEdit()
            assertNull(state.edit)
            state.restrict("Outro")
            state.lift()
            runCurrent()
            assertEquals(1, source.restrictCalls.size, "uma escrita por vez")

            gate.complete(Unit)
            runCurrent()

            assertTrue(state.canEdit)
            assertFalse(state.restriction.busy)
        }

    @Test
    fun profileDoesNotDismissWhileARestrictionWriteIsInFlight() =
        runTest {
            val source = FakeGuestSource()
            val gate = CompletableDeferred<Unit>()
            source.restrictGate = gate
            val state = profile(source, plain)

            state.restrict("Motivo")
            runCurrent()
            assertFalse(state.canDismiss)
            val reads = source.profileCalls.size
            state.reload()
            runCurrent()
            assertEquals(reads, source.profileCalls.size, "o perfil não relê com a escrita em voo")

            gate.complete(Unit)
            runCurrent()
            assertTrue(state.canDismiss)
        }

    @Test
    fun forbiddenShowsTheCatalogMessage() =
        runTest {
            val source = FakeGuestSource()
            val forbidden = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            source.restrictFailures += forbidden
            val state = profile(source, plain)

            state.restrict("Motivo")
            runCurrent()

            assertEquals(forbidden.userMessage, state.restriction.error)
            assertNull(state.restriction.notice)
            assertFalse(state.writeBusy)
            assertTrue(state.restriction.formOpen, "o motivo digitado fica para tentar de novo")
            assertFalse(state.saved)
        }

    @Test
    fun conflictOnMergedProfileShowsTheCatalogMessageAndRereads() =
        runTest {
            val source = FakeGuestSource()
            val conflict = ApiError.Problem(409, "GUEST_ALREADY_MERGED", null, emptyList())
            source.restrictFailures += conflict
            val state = profile(source, plain)
            val id = plain.guest.id.toString()
            source.profiles[id] = GuestVersion(plain.guest.copy(status = GuestResponse.Status.MERGED), "\"5\"")

            state.restrict("Motivo")
            runCurrent()

            assertEquals(conflict.userMessage, state.restriction.error)
            assertEquals(GuestResponse.Status.MERGED, state.version?.guest?.status)
            assertEquals("\"5\"", state.version?.etag)
            assertTrue(state.restriction.noActions)
            assertFalse(state.writeBusy)
        }

    @Test
    fun unknownResultRereadsTheProfile() =
        runTest {
            val source = FakeGuestSource()
            source.restrictFailures += ApiError.Network(IOException("caiu"))
            val state = profile(source, plain)
            val id = plain.guest.id.toString()
            source.profiles[id] = GuestVersion(restricted().guest.copy(id = plain.guest.id), "\"2\"")
            val reread = CompletableDeferred<Unit>()
            source.profileGates += reread

            state.restrict("Motivo")
            runCurrent()

            assertEquals("Não foi possível confirmar a alteração da lista de restrição.", state.restriction.error)
            assertTrue(state.writeBusy, "a trava só solta com a releitura")
            reread.complete(Unit)
            runCurrent()

            assertFalse(state.writeBusy)
            assertEquals("\"2\"", state.version?.etag)
            assertNotNull(state.restriction.notice)
            assertTrue(state.saved)
        }

    @Test
    fun toStringDoesNotShowTheReason() =
        runTest {
            val state = profile(FakeGuestSource(), restricted("Segredo do motivo"))
            state.restriction.openRestrict()
            state.restriction.reason = "Digitado"

            assertFalse("Segredo" in state.restriction.toString())
            assertFalse("Digitado" in state.restriction.toString())
        }

    private fun TestScope.profileWithFailingRestrict(
        failure: IllegalArgumentException,
    ): Pair<FakeGuestSource, GuestProfileState> {
        val fake = FakeGuestSource()
        val id = plain.guest.id.toString()
        fake.profiles[id] = plain
        val failing =
            object : GuestSource by fake {
                override suspend fun restrictGuest(
                    guestId: String,
                    reason: String,
                ): GuestWriteResult = throw failure
            }
        return fake to GuestProfileState(failing, id, permissions, backgroundScope).also { runCurrent() }
    }

    @Test
    fun localRefusalOfThePortIsDefinitiveAndKeepsTheFormOpen() =
        runTest {
            val (fake, state) = profileWithFailingRestrict(LocalValidationException("recusa"))
            val reads = fake.profileCalls.size

            state.restrict("Motivo")
            runCurrent()

            assertEquals("A alteração da lista de restrição não foi enviada.", state.restriction.error)
            assertTrue(state.restriction.formOpen)
            assertFalse(state.writeBusy)
            assertEquals(reads, fake.profileCalls.size, "recusa local não relê")
        }

    @Test
    fun otherIllegalArgumentIsNotTreatedAsLocalRefusal() =
        runTest {
            val (fake, state) = profileWithFailingRestrict(IllegalArgumentException("outro argumento"))
            val reads = fake.profileCalls.size

            state.restrict("Motivo")
            runCurrent()

            assertEquals("Não foi possível confirmar a alteração da lista de restrição.", state.restriction.error)
            assertEquals(reads + 1, fake.profileCalls.size, "o caminho genérico relê o perfil")
            assertFalse(state.writeBusy)
        }
}
