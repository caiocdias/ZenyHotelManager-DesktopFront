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

private const val ATAQUE_READ = "guests.profiles.read"
private const val ATAQUE_PROFILES_MANAGE = "guests.profiles.manage"
private const val ATAQUE_RESTRICTIONS_MANAGE = "guests.restrictions.manage"
private const val NOT_CONFIRMED = "Não foi possível confirmar a alteração da lista de restrição."

/** O ataque à lista de restrição do perfil: caminhos de falha sob o resumo (ADR 0010), retirada e a trava única. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestRestrictionStateAtaqueTest {
    private val permissions = setOf(ATAQUE_READ, ATAQUE_PROFILES_MANAGE, ATAQUE_RESTRICTIONS_MANAGE)

    private val plain = GuestVersion(guest(), "\"1\"")

    private fun restricted(
        reason: String = "Conduta inadequada",
        etag: String = "\"1\"",
    ): GuestVersion {
        val restriction = GuestRestrictionResponse(reason, Option.Undefined, "2026-11-20T13:00:00Z")
        return GuestVersion(plain.guest.copy(restriction = Option.Some(restriction)), etag)
    }

    private fun TestScope.profile(
        source: GuestSource,
        version: GuestVersion,
    ): GuestProfileState {
        (source as? FakeGuestSource)?.profiles?.set(version.guest.id.toString(), version)
        val id = version.guest.id.toString()
        return GuestProfileState(source, id, permissions, backgroundScope).also { runCurrent() }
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
    fun networkFailureAfterASummaryRereadsAndTheRereadReplacesTheSummaryNotice() =
        runTest {
            val source = FakeGuestSource().apply { restrictAnswersSummary = true }
            val state = profile(source, plain)
            state.restrict("Primeiro")
            runCurrent()
            assertEquals("Hóspede na lista de restrição", state.restriction.notice, "o resumo vale até a releitura")

            source.restrictFailures += ApiError.Network(IOException("caiu"))
            source.profiles[plain.guest.id.toString()] = restricted("Motivo do servidor", "\"7\"")
            state.restrict("Segundo")
            runCurrent()

            assertEquals(NOT_CONFIRMED, state.restriction.error)
            assertFalse(state.writeBusy, "a trava soltou depois da releitura")
            assertEquals("\"7\"", state.version?.etag)
            assertEquals(
                "Hóspede na lista de restrição: Motivo do servidor",
                state.restriction.notice,
                "depois da releitura o aviso volta a vir do perfil, não do resumo velho",
            )
        }

    @Test
    fun conflictAfterASummaryShowsTheCatalogMessageRereadsAndDropsTheSummaryNotice() =
        runTest {
            val source = FakeGuestSource().apply { restrictAnswersSummary = true }
            val state = profile(source, plain)
            state.restrict("Primeiro")
            runCurrent()
            assertNotNull(state.restriction.notice)

            val conflict = ApiError.Problem(409, "GUEST_ALREADY_MERGED", null, emptyList())
            source.restrictFailures += conflict
            source.profiles[plain.guest.id.toString()] =
                GuestVersion(plain.guest.copy(status = GuestResponse.Status.MERGED), "\"9\"")
            state.restrict("Segundo")
            runCurrent()

            assertEquals(conflict.userMessage, state.restriction.error)
            assertEquals("\"9\"", state.version?.etag)
            assertEquals(GuestResponse.Status.MERGED, state.version?.guest?.status)
            assertNull(state.restriction.notice, "o resumo velho não sobrevive à releitura")
            assertTrue(state.restriction.noActions)
            assertFalse(state.writeBusy)
        }

    @Test
    fun forbiddenLiftShowsTheCatalogMessageAndKeepsTheNotice() =
        runTest {
            val source = FakeGuestSource()
            val forbidden = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            source.restrictFailures += forbidden
            val state = profile(source, restricted())

            state.lift()
            runCurrent()

            assertEquals(forbidden.userMessage, state.restriction.error)
            assertEquals("Hóspede na lista de restrição: Conduta inadequada", state.restriction.notice)
            assertNull(state.restriction.liftQuestion)
            assertFalse(state.writeBusy)
            assertFalse(state.restriction.busy)
            assertFalse(state.saved, "a recusa definitiva não mudou o perfil")
            assertEquals("\"1\"", state.version?.etag)
        }

    @Test
    fun networkFailureOnLiftRereadsTheProfileAndShowsTheRealState() =
        runTest {
            val source = FakeGuestSource()
            source.restrictFailures += ApiError.Network(IOException("caiu"))
            val state = profile(source, restricted())
            // O servidor tinha retirado a restrição antes de a rede cair.
            source.profiles[plain.guest.id.toString()] = GuestVersion(plain.guest, "\"2\"")
            val reads = source.profileCalls.size

            state.lift()
            runCurrent()

            assertEquals(NOT_CONFIRMED, state.restriction.error)
            assertEquals(reads + 1, source.profileCalls.size, "uma releitura, sem repetir a escrita")
            assertEquals(1, source.restrictCalls.size, "a escrita não é repetida sozinha")
            assertNull(state.restriction.notice, "o estado real (fora da lista) aparece")
            assertEquals("\"2\"", state.version?.etag)
            assertTrue(state.saved)
            assertFalse(state.writeBusy)
        }

    @Test
    fun localRefusalOnLiftIsDefinitiveAndDoesNotReread() =
        runTest {
            val fake = FakeGuestSource()
            val failing =
                object : GuestSource by fake {
                    override suspend fun liftGuestRestriction(guestId: String): GuestWriteResult =
                        throw LocalValidationException("recusa")
                }
            fake.profiles[plain.guest.id.toString()] = restricted()
            val stateFailing =
                GuestProfileState(failing, plain.guest.id.toString(), permissions, backgroundScope)
                    .also { runCurrent() }
            val reads = fake.profileCalls.size

            stateFailing.lift()
            runCurrent()

            assertEquals("A alteração da lista de restrição não foi enviada.", stateFailing.restriction.error)
            assertEquals(reads, fake.profileCalls.size, "recusa local não relê")
            assertFalse(stateFailing.writeBusy)
            assertNotNull(stateFailing.restriction.notice)
        }

    @Test
    fun closingTheStateWithAWriteInFlightDoesNotCrashAndReleasesTheLock() =
        runTest {
            val source = FakeGuestSource()
            val gate = CompletableDeferred<Unit>()
            source.restrictGate = gate
            val state = profile(source, plain)
            state.restrict("Motivo")
            runCurrent()
            assertTrue(state.writeBusy)

            state.close()
            gate.complete(Unit)
            runCurrent()

            assertEquals(1, source.restrictCalls.size)
            assertFalse(state.writeBusy, "a trava soltou mesmo com o perfil fechado")
            assertFalse(state.restriction.busy)
        }

    @Test
    fun reasonOfExactly500CharactersAfterTrimIsSentEvenWithOuterWhitespace() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, plain)
            val reason = "a".repeat(500)

            state.restrict("  \n$reason \t ")
            runCurrent()

            assertEquals(reason, source.restrictCalls.single().second)
            assertNull(state.restriction.error)
        }

    @Test
    fun confirmingTwiceBeforeTheWriteReturnsSendsOnlyOnce() =
        runTest {
            val source = FakeGuestSource()
            val gate = CompletableDeferred<Unit>()
            source.restrictGate = gate
            val state = profile(source, plain)

            state.restriction.openRestrict()
            state.restriction.reason = "Motivo"
            state.restriction.confirmRestrict()
            state.restriction.confirmRestrict()
            runCurrent()
            gate.complete(Unit)
            runCurrent()

            assertEquals(1, source.restrictCalls.size)
        }

    @Test
    fun liftConfirmationDoesNotSendWhenTheProfileStoppedBeingActive() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, restricted())
            state.restriction.requestLift()
            assertNotNull(state.restriction.liftQuestion)
            source.profiles[plain.guest.id.toString()] =
                GuestVersion(plain.guest.copy(status = GuestResponse.Status.MERGED), "\"4\"")
            state.reload()
            runCurrent()
            assertTrue(state.restriction.noActions)

            state.restriction.confirmLift()
            runCurrent()

            assertTrue(source.restrictCalls.isEmpty(), "perfil mesclado: nada vai ao servidor")
        }

    @Test
    fun liftQuestionClosesWhenTheProfileStopsBeingActive() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, restricted())
            state.restriction.requestLift()
            source.profiles[plain.guest.id.toString()] =
                GuestVersion(plain.guest.copy(status = GuestResponse.Status.MERGED), "\"4\"")
            state.reload()
            runCurrent()

            assertNull(
                state.restriction.liftQuestion,
                "a pergunta de retirar não fica aberta (com um botão morto) num perfil que não tem mais a ação",
            )
        }

    @Test
    fun reasonFormClosesWhenTheProfileStopsBeingActive() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source, plain)
            state.restriction.openRestrict()
            state.restriction.reason = "Texto digitado"
            source.profiles[plain.guest.id.toString()] =
                GuestVersion(plain.guest.copy(status = GuestResponse.Status.MERGED), "\"4\"")
            state.reload()
            runCurrent()

            assertFalse(state.restriction.formOpen, "o campo Motivo não fica aberto num perfil sem a ação")
            assertEquals("", state.restriction.reason, "o motivo digitado não fica na memória")
        }
}
