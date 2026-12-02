package com.zeny.desktop.app.reception

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.rooms.roomType
import com.zeny.desktop.app.rooms.typeId
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.ReservationCardToken
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.CancellationTermsResponse
import com.zeny.desktop.sdk.model.GuaranteeTermsResponse
import com.zeny.desktop.sdk.model.ReservationDetailResponse
import com.zeny.desktop.sdk.model.ReservationResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private val resA = Uuid.parse("20000000-0000-0000-0000-0000000000a1")
private val resB = Uuid.parse("20000000-0000-0000-0000-0000000000b2")
private val holder = Uuid.parse("30000000-0000-0000-0000-000000000001")
private val plan = Uuid.parse("40000000-0000-0000-0000-000000000001")

private fun detailOf(id: Uuid) =
    ReservationDetailResponse(
        bookingCode = "B-1",
        holderGuestId = holder,
        reservation =
            ReservationResponse(
                additionalPackagesTotal = "0.00",
                adults = 2,
                arrival = "2027-03-13",
                bookingId = Uuid.random(),
                cancellationTerms =
                    CancellationTermsResponse(
                        24,
                        "Flexível",
                        penaltyType = CancellationTermsResponse.PenaltyType.NIGHTS,
                        policyId = Uuid.random(),
                        version = 1,
                    ),
                childAges = emptyList(),
                code = "R-${id.toString().takeLast(2)}",
                createdAt = "2026-11-10T12:00:00Z",
                dayUse = false,
                departure = "2027-03-15",
                folioId = Uuid.random(),
                guaranteeTerms =
                    GuaranteeTermsResponse(name = "Cartão", policyId = Uuid.random(), type = "CARD", version = 1),
                guests = emptyList(),
                id = id,
                nightlyRates = emptyList(),
                penaltiesCharged = "0.00",
                ratePlanCategory = ReservationResponse.RatePlanCategory.NORMAL,
                ratePlanId = plan,
                roomTotal = "500.00",
                roomTypeId = Uuid.parse(typeId(1)),
                segment = "LEISURE",
                status = "CONFIRMED",
                total = "500.00",
                version = 1,
            ),
        restrictionAlerts = emptyList(),
    )

private fun token(
    id: String = "t-1",
    status: String = "ACTIVE",
    holderName: String? = "Titular Demonstracao",
    purgeAfter: String? = null,
) = ReservationCardToken(
    id = id,
    brand = "VISA",
    last4 = "4242",
    expiryMonth = 12,
    expiryYear = 2030,
    status = status,
    holderName = holderName,
    createdAt = "2026-11-01T10:00:00Z",
    endedAt = null,
    purgeAfter = purgeAfter,
)

/** A recepção falsa com a leitura e a remoção de cartões controladas pelo teste. */
private class TokenSource(
    private val base: FakeReceptionSource,
) : ReceptionSource by base {
    val tokens = mutableMapOf<String, MutableList<ReservationCardToken>>()
    var readError: Exception? = null
    val removeOutcomes = ArrayDeque<Throwable?>()
    val removeKeys = mutableListOf<String>()
    var readCalls = 0
    var holdRead = false
    val heldReads = mutableListOf<Pair<String, CompletableDeferred<Unit>>>()

    override suspend fun cardTokens(id: String): List<ReservationCardToken> {
        readCalls++
        val snapshot = tokens[id].orEmpty().toList()
        val error = readError
        if (holdRead) CompletableDeferred<Unit>().also { heldReads += id to it }.await()
        error?.let { throw it }
        return snapshot
    }

    override suspend fun removeCardToken(
        id: String,
        tokenId: String,
        intent: Intent,
    ): ReservationCardToken {
        removeKeys += intent.key
        removeOutcomes.removeFirstOrNull()?.let { throw it }
        val list = tokens.getValue(id)
        val index = list.indexOfFirst { it.id == tokenId }
        val removed = list[index].copy(status = "REMOVED", holderName = null)
        list[index] = removed
        return removed
    }
}

/** A recepção falsa das reservas A e B sem nada de cartão: a porta como era antes da seção (leitura padrão vazia). */
private fun baseSource() =
    FakeReceptionSource().apply {
        businessDay = BusinessDay(BusinessDate.parse("2027-03-13"), ZoneId.of("America/Sao_Paulo"))
        types += roomType(typeId(1), "Standard")
        reservations[resA.toString()] = detailOf(resA)
        reservations[resB.toString()] = detailOf(resB)
        holders[holder.toString()] = HolderSummary("Maria Souza", null)
        ratePlans[plan.toString()] = "Tarifa"
    }

private fun source(vararg tokens: ReservationCardToken): TokenSource =
    TokenSource(baseSource()).also { it.tokens[resA.toString()] = tokens.toMutableList() }

private fun problem(
    status: Int,
    code: String? = null,
) = ApiError.Problem(status, code, null, emptyList())

@OptIn(ExperimentalCoroutinesApi::class)
class CardTokensStateTest {
    private fun TestScope.opened(source: TokenSource) =
        ReservationDetailState(source, backgroundScope).also {
            it.open(resA.toString())
            runCurrent()
        }

    @Test
    fun linesShowBrandLast4ExpiryStatusAndHolderOnlyWhenActive() =
        runTest {
            val state =
                opened(
                    source(
                        token("a"),
                        token(
                            "r",
                            status = "REMOVED",
                            holderName = "Fulano Vazado",
                            purgeAfter = "2027-06-10T12:00:00Z",
                        ),
                        token("f", status = "FROZEN"),
                    ),
                )
            val lines = assertNotNull(state.view).cardTokens

            assertEquals("•••• 4242", lines[0].masked)
            assertEquals("12/2030", lines[0].expiry)
            assertEquals("Ativo", lines[0].statusLabel)
            assertEquals("Titular Demonstracao", lines[0].holder)
            assertEquals("Removido", lines[1].statusLabel)
            assertNull(lines[1].holder)
            assertEquals("Expurgo em 10/06/2027", lines[1].purge)
            assertEquals("Outro (FROZEN)", lines[2].statusLabel)
            assertNull(state.error)
        }

    @Test
    fun forbiddenReadHidesSectionAndKeepsDetail() =
        runTest {
            val source = source(token()).apply { readError = problem(403) }
            val state = opened(source)

            val view = assertNotNull(state.view)
            assertEquals("Maria Souza", view.holder)
            assertTrue(view.cardTokens.isEmpty())
            assertNull(view.cardTokensError)
        }

    @Test
    fun serverErrorOnReadShowsSectionErrorAndKeepsDetail() =
        runTest {
            val source = source(token()).apply { readError = problem(503) }
            val state = opened(source)

            val view = assertNotNull(state.view)
            assertEquals("Maria Souza", view.holder)
            assertNotNull(view.cardTokensError)
            assertNull(state.error)
        }

    @Test
    fun lateAnswerFromAnotherReservationIsDropped() =
        runTest {
            val source = source(token("a-token")).apply { tokens[resB.toString()] = mutableListOf(token("b-token")) }
            source.holdRead = true
            val state = ReservationDetailState(source, backgroundScope)
            state.open(resA.toString())
            runCurrent()
            state.open(resB.toString())
            runCurrent()
            source.heldReads
                .first { it.first == resB.toString() }
                .second
                .complete(Unit)
            runCurrent()
            source.heldReads
                .first { it.first == resA.toString() }
                .second
                .complete(Unit)
            runCurrent()

            assertEquals(listOf("b-token"), assertNotNull(state.view).cardTokens.map { it.id })
        }

    @Test
    fun removalReloadsListAndLineBecomesRemoved() =
        runTest {
            val source = source(token())
            val state = opened(source)

            state.askRemoval(assertNotNull(state.view).cardTokens.single())
            val removal = assertNotNull(state.removal)
            removal.confirm()
            runCurrent()

            assertNull(state.removal)
            val line = assertNotNull(state.view).cardTokens.single()
            assertEquals("Removido", line.statusLabel)
            assertNull(line.holder)
            assertEquals(1, source.removeKeys.size)
        }

    @Test
    fun cancelledRemovalNeverCallsThePort() =
        runTest {
            val source = source(token())
            val state = opened(source)

            state.askRemoval(assertNotNull(state.view).cardTokens.single())
            state.cancelRemoval()
            runCurrent()

            assertNull(state.removal)
            assertTrue(source.removeKeys.isEmpty())
        }

    @Test
    fun onlyActiveTokensCanBeAskedToRemove() =
        runTest {
            val state = opened(source(token(status = "REMOVED")))

            state.askRemoval(assertNotNull(state.view).cardTokens.single())

            assertNull(state.removal)
        }

    @Test
    fun networkErrorKeepsDialogAndRetriesWithSameKey() =
        runTest {
            val source =
                source(token(), token("t-2")).apply { removeOutcomes += ApiError.Network(RuntimeException("x")) }
            val state = opened(source)
            state.askRemoval(assertNotNull(state.view).cardTokens.first { it.id == "t-1" })
            val removal = assertNotNull(state.removal)

            removal.confirm()
            runCurrent()
            assertNotNull(removal.error)
            assertNotNull(state.removal)

            removal.confirm()
            runCurrent()
            assertNull(state.removal)
            assertEquals(2, source.removeKeys.size)
            assertEquals(source.removeKeys[0], source.removeKeys[1])

            // Depois do 200, a próxima intenção, no mesmo estado, usa outra chave.
            state.askRemoval(assertNotNull(state.view).cardTokens.first { it.id == "t-2" })
            assertNotNull(state.removal).confirm()
            runCurrent()
            assertEquals(3, source.removeKeys.size)
            assertNotEquals(source.removeKeys[1], source.removeKeys[2])
            assertEquals(listOf("Removido", "Removido"), assertNotNull(state.view).cardTokens.map { it.statusLabel })
        }

    @Test
    fun cancelAfterUnknownOutcomeReloadsTheList() =
        runTest {
            val source = source(token()).apply { removeOutcomes += ApiError.Network(RuntimeException("x")) }
            val state = opened(source)
            state.askRemoval(assertNotNull(state.view).cardTokens.single())
            assertNotNull(state.removal).confirm()
            runCurrent()
            val reads = source.readCalls

            state.cancelRemoval()
            runCurrent()

            assertNull(state.removal)
            assertEquals(reads + 1, source.readCalls)
        }

    @Test
    fun cancelWithoutErrorDoesNotReload() =
        runTest {
            val source = source(token())
            val state = opened(source)
            state.askRemoval(assertNotNull(state.view).cardTokens.single())
            val reads = source.readCalls

            state.cancelRemoval()
            runCurrent()

            assertEquals(reads, source.readCalls)
            assertTrue(source.removeKeys.isEmpty())
        }

    @Test
    fun conflictShowsCatalogTextReloadsAndNextRemovalUsesNewKey() =
        runTest {
            val source = source(token(), token("t-2"))
            source.removeOutcomes += problem(409, "CARD_TOKEN_NOT_ACTIVE")
            val state = opened(source)
            source.tokens.getValue(resA.toString())[0] = token(status = "REMOVED", holderName = null)
            state.askRemoval(assertNotNull(state.view).cardTokens.first { it.id == "t-1" })

            assertNotNull(state.removal).confirm()
            runCurrent()

            assertNull(state.removal)
            assertEquals("CARD_TOKEN_NOT_ACTIVE", (state.cardTokenFailure as ApiError.Problem).code)
            assertEquals("Removido", assertNotNull(state.view).cardTokens.first { it.id == "t-1" }.statusLabel)

            // A recusa definitiva encerra a intenção: a próxima remoção, no mesmo estado, usa outra chave.
            state.askRemoval(assertNotNull(state.view).cardTokens.first { it.id == "t-2" })
            assertNotNull(state.removal).confirm()
            runCurrent()
            assertEquals(2, source.removeKeys.size)
            assertNotEquals(source.removeKeys[0], source.removeKeys[1])
            assertNull(state.cardTokenFailure)
            assertEquals("Removido", assertNotNull(state.view).cardTokens.first { it.id == "t-2" }.statusLabel)
        }

    @Test
    fun viewToStringHidesHolder() =
        runTest {
            val state = opened(source(token()))
            val view = assertNotNull(state.view)

            assertFalse("Titular Demonstracao" in view.toString() + view.cardTokens.toString())
        }
}

@OptIn(ExperimentalTestApi::class)
class CardTokensScreenTest {
    private fun ComposeUiTest.panel(
        source: ReceptionSource,
        manage: Boolean,
    ) {
        setContent {
            val scope = rememberCoroutineScope()
            val detail = remember { ReservationDetailState(source, scope).also { it.open(resA.toString()) } }
            ZenyTheme { ReservationDetailPanel(detail, canManageCards = manage) }
        }
        waitForIdle()
    }

    @Test
    fun sectionListsCardWithoutTokenAndWithRemoveForManagers() =
        runComposeUiTest {
            panel(source(token(), token("r", status = "FROZEN")), manage = true)

            onNodeWithText("Garantia com cartão").assertExists()
            onNodeWithText("VISA •••• 4242 · 12/2030 · Ativo").assertExists()
            onNodeWithText("Titular Demonstracao").assertExists()
            onNodeWithText("VISA •••• 4242 · 12/2030 · Outro (FROZEN)").assertExists()
            onNodeWithTag("card-token-remove-t-1").assertExists()
            onNodeWithTag("card-token-remove-r").assertDoesNotExist()
        }

    @Test
    fun noRemoveButtonWithoutManage() =
        runComposeUiTest {
            panel(source(token()), manage = false)

            onNodeWithText("Garantia com cartão").assertExists()
            onNodeWithTag("card-token-remove-t-1").assertDoesNotExist()
        }

    @Test
    fun emptyListHidesSection() {
        // "Antes": a porta sem a leitura de cartões (o padrão da interface), como o detalhe era antes da seção.
        val before = tree(baseSource())
        var after = ""
        runComposeUiTest {
            panel(source(), manage = true)

            onNodeWithTag("reservation-detail").assertExists()
            onNodeWithText("Garantia com cartão").assertDoesNotExist()
            onNodeWithTag("card-tokens").assertDoesNotExist()
            after = onAllNodes(isRoot()).printToString(Int.MAX_VALUE)
        }

        assertTrue("Maria Souza" in before, "controle: o dump tem o detalhe")
        assertEquals(before.withoutNodeIds(), after.withoutNodeIds())
    }

    private fun tree(source: ReceptionSource): String {
        var dump = ""
        runComposeUiTest {
            panel(source, manage = true)
            dump = onAllNodes(isRoot()).printToString(Int.MAX_VALUE)
        }
        return dump
    }

    @Test
    fun cancelDoesNotCallAndConfirmRemovesAndHidesHolder() =
        runComposeUiTest {
            val source = source(token())
            panel(source, manage = true)

            onNodeWithTag("card-token-remove-t-1").performClick()
            waitForIdle()
            onNodeWithText(
                "Remover o cartão •••• 4242 desta reserva? O token é apagado na hora e não pode ser recuperado.",
            ).assertExists()
            onNodeWithTag("card-token-cancel").performClick()
            waitForIdle()
            assertTrue(source.removeKeys.isEmpty())
            onNodeWithTag("card-token-dialog").assertDoesNotExist()

            onNodeWithTag("card-token-remove-t-1").performClick()
            waitForIdle()
            onNodeWithTag("card-token-confirm").performClick()
            waitForIdle()

            assertEquals(1, source.removeKeys.size)
            onNodeWithText("VISA •••• 4242 · 12/2030 · Removido").assertExists()
            onNodeWithText("Titular Demonstracao").assertDoesNotExist()
            onNodeWithTag("card-token-remove-t-1").assertDoesNotExist()
        }

    @Test
    fun readErrorShowsRetryInTheSection() =
        runComposeUiTest {
            val source = source(token()).apply { readError = problem(503) }
            panel(source, manage = true)

            onNodeWithText("Garantia com cartão").assertExists()
            onNodeWithText(problem(503).userMessage).assertExists()
            onNodeWithText("VISA •••• 4242 · 12/2030 · Ativo").assertDoesNotExist()
            val readsBefore = source.readCalls
            source.readError = null
            onNodeWithText("Tentar de novo").performClick()
            waitForIdle()

            assertTrue(source.readCalls > readsBefore, "\"Tentar de novo\" relê a lista")
            onNodeWithTag("card-tokens").assertExists()
            onNodeWithText("VISA •••• 4242 · 12/2030 · Ativo").assertExists()
            onNodeWithText(problem(503).userMessage).assertDoesNotExist()
            onNodeWithText("Tentar de novo").assertDoesNotExist()
        }
}

/** O dump da árvore traz ids internos de nó, que mudam entre composições: compara só o conteúdo. */
private fun String.withoutNodeIds(): String = replace(Regex("#\\d+"), "#")
