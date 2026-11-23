package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.GuestDocumentResponse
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
import com.zeny.desktop.sdk.model.DuplicateCandidateResponse.ReasonsItem as Reason

private const val A_READ = "guests.profiles.read"
private const val A_MERGE = "guests.profiles.merge"

/**
 * Ataque ao diálogo "Duplicados": as corridas da comparação e da lista, a troca e as caixas depois do `412`, a
 * confirmação cancelada e as caixas que não são oferecidas.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestDuplicatesStateAtaqueTest {
    private val ana = guest(fullName = "Ana Souza", documents = listOf(GuestDocumentResponse.Type.CPF to "***.4**"))
    private val anaTwin = guest(fullName = "Ana Souza", documents = listOf(GuestDocumentResponse.Type.CPF to "***.4**"))
    private val bruno = guest(fullName = "Bruno Lima")
    private val brunoTwin = guest(fullName = "Bruno A. Lima")

    private fun source(): FakeGuestSource =
        FakeGuestSource().apply {
            candidatePages[null] = Page(listOf(candidate(ana, anaTwin, listOf(Reason.EMAIL))), "c-2")
            candidatePages["c-2"] = Page(listOf(candidate(bruno, brunoTwin)), null)
            val versions = listOf(ana to "\"4\"", anaTwin to "\"7\"", bruno to "\"1\"", brunoTwin to "\"2\"")
            for ((profile, etag) in versions) profiles[profile.id.toString()] = GuestVersion(profile, etag)
        }

    private fun TestScope.state(source: FakeGuestSource) =
        GuestDuplicatesState(source, setOf(A_READ, A_MERGE), backgroundScope).also { runCurrent() }

    private fun TestScope.compared(source: FakeGuestSource): GuestDuplicatesState =
        state(source).also {
            it.compare(it.pairs.first())
            runCurrent()
        }

    private fun TestScope.mergeConfirmed(state: GuestDuplicatesState) {
        state.requestMerge()
        state.confirmMerge()
        runCurrent()
    }

    @Test
    fun identicalNamesAndDocumentsStillGiveDifferentConfirmationsForEachSide() =
        runTest {
            val state = compared(source())

            state.requestMerge()
            val left = assertNotNull(state.confirmation)
            state.cancelMerge()
            state.swapSurvivor()
            state.requestMerge()
            val right = assertNotNull(state.confirmation)

            assertTrue(left != right, "com nome e documento iguais, a confirmação ainda diz qual fica")
            assertTrue(left.startsWith("Fica o perfil de Ana Souza, à esquerda"), left)
            assertTrue(right.startsWith("Fica o perfil de Ana Souza, à direita"), right)
        }

    @Test
    fun preconditionFailedKeepsTheSwappedSurvivorAndTheBoxes() =
        runTest {
            val source = source()
            val state = compared(source)
            state.swapSurvivor()
            state.toggleTake("PHONE")
            state.toggleTake("NOTES")
            source.profiles[anaTwin.id.toString()] = GuestVersion(anaTwin, "\"8\"")
            source.mergeFailures += ApiError.PreconditionFailed(null)

            mergeConfirmed(state)

            val first = source.mergeCalls.single()
            assertEquals(anaTwin.id, first.survivor.guest.id, "o sobrevivente trocado foi o caminho")
            assertEquals("\"7\"", first.survivor.etag)
            assertEquals(ana.id.toString(), first.mergedGuestId)
            val comparison = assertNotNull(state.comparison)
            assertFalse(comparison.survivorIsFirst, "a troca continua depois do 412")
            assertEquals(setOf("PHONE", "NOTES"), state.takeFromMerged, "as caixas continuam depois do 412")

            mergeConfirmed(state)

            val second = source.mergeCalls[1]
            assertEquals(anaTwin.id, second.survivor.guest.id)
            assertEquals("\"8\"", second.survivor.etag, "a nova mesclagem usa o ETag relido")
            assertEquals(setOf("PHONE", "NOTES"), second.takeFromMerged)
        }

    @Test
    fun aFailedProfileReadInCompareShowsTheMessageAndOffersNoMerge() =
        runTest {
            val source = source()
            source.profiles.remove(anaTwin.id.toString())
            val state = compared(source)

            assertNull(state.comparison)
            assertFalse(state.comparing)
            assertFalse(state.canMerge)
            assertEquals(
                ApiError.Problem(404, "GUEST_NOT_FOUND", null, emptyList()).userMessage,
                state.message,
            )
            state.requestMerge()
            state.confirmMerge()
            runCurrent()
            assertTrue(source.mergeCalls.isEmpty())
        }

    @Test
    fun aLateCompareResultNeverReplacesTheLatestPair() =
        runTest {
            val source = source()
            val state = state(source)
            state.loadMore()
            runCurrent()
            val (anaPair, brunoPair) = state.pairs
            val slow = CompletableDeferred<Unit>()
            source.profileGates += slow

            state.compare(anaPair)
            runCurrent()
            state.compare(brunoPair)
            runCurrent()
            slow.complete(Unit)
            runCurrent()

            val comparison = assertNotNull(state.comparison)
            assertEquals(bruno.id, comparison.first.guest.id, "a comparação é a do último par pedido")
            assertEquals(brunoTwin.id, comparison.second.guest.id)
            assertFalse(state.comparing)
        }

    @Test
    fun closingTheComparisonWhileItLoadsDropsTheLateResult() =
        runTest {
            val source = source()
            val state = state(source)
            val slow = CompletableDeferred<Unit>()
            source.profileGates += slow

            state.compare(state.pairs.first())
            runCurrent()
            assertTrue(state.comparing)
            state.closeComparison()
            slow.complete(Unit)
            runCurrent()

            assertNull(state.comparison, "voltou à lista: a leitura atrasada não reabre a comparação")
            assertFalse(state.comparing)
            assertFalse(state.canMerge)
        }

    @Test
    fun aFailedLoadMoreKeepsThePairsAndCanBeRetried() =
        runTest {
            val source = source()
            val state = state(source)
            source.candidatesFailure = ApiError.Network(IOException("caiu"))

            state.loadMore()
            runCurrent()

            assertEquals(listOf("Ana Souza"), state.pairs.map { it.firstName }, "os pares lidos continuam")
            assertNotNull(state.error)
            assertTrue(state.hasMore, "o cursor continua para tentar de novo")

            state.loadMore()
            runCurrent()

            assertEquals(listOf(null, "c-2", "c-2"), source.candidateCalls)
            assertEquals(listOf("Ana Souza", "Bruno Lima"), state.pairs.map { it.firstName })
            assertNull(state.error)
            assertFalse(state.hasMore)
        }

    @Test
    fun aReloadWithLoadMoreInFlightDropsTheStalePage() =
        runTest {
            val source = source()
            val state = state(source)
            val gate = CompletableDeferred<Unit>()
            source.candidatesGate = gate

            state.loadMore()
            runCurrent()
            state.reload()
            runCurrent()
            gate.complete(Unit)
            runCurrent()

            assertEquals(listOf(null, "c-2", null), source.candidateCalls)
            assertEquals(listOf("Ana Souza"), state.pairs.map { it.firstName }, "a página velha não é anexada")
            assertTrue(state.hasMore, "o cursor é o da releitura")
            assertFalse(state.loading)
        }

    @Test
    fun cancelledOrSkippedConfirmationNeverMerges() =
        runTest {
            val source = source()
            val state = compared(source)

            state.confirmMerge()
            runCurrent()
            state.requestMerge()
            state.cancelMerge()
            state.confirmMerge()
            runCurrent()
            state.requestMerge()
            state.closeComparison()
            state.confirmMerge()
            runCurrent()

            assertTrue(source.mergeCalls.isEmpty(), "sem confirmação aberta, nada é mesclado")
            assertNull(state.confirmation)
        }

    @Test
    fun boxesOutsideTheOfferedOnesAreIgnored() =
        runTest {
            val source = source()
            val state = compared(source)

            for (field in listOf("COMPANY", "SENSITIVE_DATA", "DIETARY_RESTRICTIONS", "email", "")) {
                state.toggleTake(field)
            }
            assertEquals(emptySet<String>(), state.takeFromMerged)
            mergeConfirmed(state)

            assertEquals(emptySet<String>(), source.mergeCalls.single().takeFromMerged)
        }

    @Test
    fun boxesChosenBeforeTheSwapDoNotTravelWithTheOtherSurvivor() =
        runTest {
            val source = source()
            val state = compared(source)
            state.toggleTake("EMAIL")
            state.requestMerge()

            state.swapSurvivor()
            assertNull(state.confirmation, "trocar fecha a confirmação antiga")
            mergeConfirmed(state)

            val call = source.mergeCalls.single()
            assertEquals(anaTwin.id, call.survivor.guest.id)
            assertEquals("\"7\"", call.survivor.etag)
            assertEquals(ana.id.toString(), call.mergedGuestId)
            assertEquals(emptySet<String>(), call.takeFromMerged)
        }
}
