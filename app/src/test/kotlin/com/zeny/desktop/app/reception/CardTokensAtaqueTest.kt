package com.zeny.desktop.app.reception

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.reservations.confirmDetail
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ReservationCardToken
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.design.feedback.errorMessage
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private val atkA = Uuid.parse("21000000-0000-0000-0000-0000000000a1")
private val atkB = Uuid.parse("21000000-0000-0000-0000-0000000000b2")
private const val SECRET = "tok_SEGREDOdoPSP"

private fun atkToken(
    id: String = "t-1",
    status: String = "ACTIVE",
    holderName: String? = "Titular Demonstracao",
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
    purgeAfter = null,
)

/** Recepção falsa com leitura e remoção de cartões programáveis, inclusive remoção presa até o teste soltar. */
private class AttackSource(
    base: FakeReceptionSource,
) : ReceptionSource by base {
    val tokens = mutableMapOf<String, MutableList<ReservationCardToken>>()
    var readError: Exception? = null
    var holdRead: String? = null
    val heldRead = CompletableDeferred<Unit>()
    val removeOutcomes = ArrayDeque<Throwable?>()
    val removeKeys = mutableListOf<String>()
    var readCalls = 0
    var holdRemove: CompletableDeferred<Unit>? = null

    override suspend fun cardTokens(id: String): List<ReservationCardToken> {
        readCalls++
        val snapshot = tokens[id].orEmpty().toList()
        val error = readError
        if (holdRead == id) heldRead.await()
        error?.let { throw it }
        return snapshot
    }

    override suspend fun removeCardToken(
        id: String,
        tokenId: String,
        intent: Intent,
    ): ReservationCardToken {
        removeKeys += intent.key
        holdRemove?.await()
        removeOutcomes.removeFirstOrNull()?.let { throw it }
        val list = tokens.getValue(id)
        val index = list.indexOfFirst { it.id == tokenId }
        val removed = list[index].copy(status = "REMOVED", holderName = null)
        list[index] = removed
        return removed
    }
}

private fun attackSource(vararg tokens: ReservationCardToken): AttackSource {
    val base = FakeReceptionSource()
    listOf(atkA, atkB).forEach { id ->
        val detail = confirmDetail(id, code = "R-${id.toString().takeLast(2)}", status = "CONFIRMED")
        base.reservations[id.toString()] = detail
        base.holders[detail.holderGuestId.toString()] = HolderSummary("Maria Souza", null)
        base.ratePlans[detail.reservation.ratePlanId.toString()] = "Tarifa"
    }
    return AttackSource(base).also {
        it.tokens[atkA.toString()] = tokens.toMutableList()
        it.tokens[atkB.toString()] = mutableListOf(atkToken("b-token"))
    }
}

private fun atkProblem(
    status: Int,
    code: String? = null,
) = ApiError.Problem(status, code, null, emptyList())

/** Ataques ao estado da seção de cartões: autorização, idempotência da remoção e respostas atrasadas. */
@OptIn(ExperimentalCoroutinesApi::class)
class CardTokensAtaqueStateTest {
    private fun TestScope.opened(source: AttackSource) =
        ReservationDetailState(source, backgroundScope).also {
            it.open(atkA.toString())
            runCurrent()
        }

    private fun ReservationDetailState.ask(): CardTokenRemoval {
        askRemoval(assertNotNull(view).cardTokens.first { it.active })
        return assertNotNull(removal)
    }

    @Test
    fun forbiddenRemovalClosesDialogShowsCatalogTextAndRereads() =
        runTest {
            val source = attackSource(atkToken()).apply { removeOutcomes += atkProblem(403) }
            val state = opened(source)
            val readsBefore = source.readCalls

            state.ask().confirm()
            runCurrent()

            assertNull(state.removal)
            assertEquals(403, (state.cardTokenFailure as ApiError.Problem).status)
            assertTrue(source.readCalls > readsBefore, "a lista é relida depois da recusa definitiva")
            assertEquals(1, source.removeKeys.size, "a recusa definitiva não é repetida sozinha")
        }

    @Test
    fun serverErrorOnRemovalClosesRereadsAndNextIntentUsesAnotherKey() =
        runTest {
            val source = attackSource(atkToken()).apply { removeOutcomes += atkProblem(500) }
            val state = opened(source)
            val readsBefore = source.readCalls

            state.ask().confirm()
            runCurrent()

            assertNull(state.removal)
            assertNotNull(state.cardTokenFailure)
            assertTrue(source.readCalls > readsBefore)
            assertEquals(1, source.removeKeys.size, "o 5xx guardado sob a chave não é repetido com a mesma chave")

            state.ask().confirm()
            runCurrent()
            assertEquals(2, source.removeKeys.size)
            assertNotEquals(source.removeKeys[0], source.removeKeys[1])
            assertNull(state.cardTokenFailure)
            assertEquals("Removido", assertNotNull(state.view).cardTokens.single().statusLabel)
        }

    @Test
    fun proxyGatewayErrorKeepsDialogAndRetriesWithSameKey() =
        runTest {
            val source = attackSource(atkToken()).apply { removeOutcomes += ApiError.Unexpected(502) }
            val state = opened(source)
            val removal = state.ask()

            removal.confirm()
            runCurrent()
            assertNotNull(removal.error)
            assertTrue(state.removal === removal, "resultado desconhecido mantém o diálogo")

            removal.confirm()
            runCurrent()
            assertEquals(2, source.removeKeys.size)
            assertEquals(source.removeKeys[0], source.removeKeys[1])
            assertNull(state.removal)
        }

    @Test
    fun keyInUseKeepsDialogAndRetriesWithSameKey() =
        runTest {
            val source = attackSource(atkToken()).apply { removeOutcomes += atkProblem(409, "IDEMPOTENCY_KEY_IN_USE") }
            val state = opened(source)
            val removal = state.ask()

            removal.confirm()
            runCurrent()
            assertNotNull(removal.error)

            removal.confirm()
            runCurrent()
            assertEquals(source.removeKeys[0], source.removeKeys[1])
        }

    @Test
    fun doubleConfirmWhileBusySendsASingleRequest() =
        runTest {
            val source = attackSource(atkToken()).apply { holdRemove = CompletableDeferred() }
            val state = opened(source)
            val removal = state.ask()

            removal.confirm()
            runCurrent()
            removal.confirm()
            runCurrent()
            assertTrue(removal.busy)
            assertEquals(1, source.removeKeys.size)

            assertNotNull(source.holdRemove).complete(Unit)
            runCurrent()
            assertEquals(1, source.removeKeys.size)
            assertNull(state.removal)
        }

    @Test
    fun secondAskWhileARemovalIsOpenKeepsTheFirst() =
        runTest {
            val state = opened(attackSource(atkToken("x"), atkToken("y")))
            val first = state.ask()

            state.askRemoval(assertNotNull(state.view).cardTokens.last())

            assertTrue(state.removal === first)
        }

    @Test
    fun removalSettlingAfterAnotherReservationOpensDoesNotTouchIt() =
        runTest {
            val source =
                attackSource(atkToken()).apply {
                    holdRemove = CompletableDeferred()
                    removeOutcomes += atkProblem(409, "CARD_TOKEN_NOT_ACTIVE")
                }
            val state = opened(source)
            state.ask().confirm()
            runCurrent()

            state.open(atkB.toString())
            runCurrent()
            assertNotNull(source.holdRemove).complete(Unit)
            runCurrent()

            assertEquals(atkB.toString(), state.openId)
            assertNull(state.removal)
            assertNull(state.cardTokenFailure, "a recusa da reserva anterior não aparece na nova")
            val line = assertNotNull(state.view).cardTokens.single()
            assertEquals("b-token", line.id)
            assertEquals("Ativo", line.statusLabel)
        }

    @Test
    fun lateRereadOfTheRemovedReservationDoesNotOverwriteTheNewOne() =
        runTest {
            val source = attackSource(atkToken())
            val state = opened(source)
            source.holdRead = atkA.toString()

            state.ask().confirm()
            runCurrent()
            state.open(atkB.toString())
            runCurrent()
            source.heldRead.complete(Unit)
            runCurrent()

            assertEquals(listOf("b-token"), assertNotNull(state.view).cardTokens.map { it.id })
        }

    @Test
    fun networkFailureTextNeverCarriesTheOriginalMessage() =
        runTest {
            val leak = RuntimeException("$SECRET Titular Demonstracao")
            val source = attackSource(atkToken()).apply { removeOutcomes += ApiError.Network(leak) }
            val state = opened(source)
            val removal = state.ask()

            removal.confirm()
            runCurrent()

            val text = errorMessage(assertNotNull(removal.error)) + removal.error.toString() + removal.token.toString()
            assertFalse(SECRET in text, text)
            assertFalse("Titular Demonstracao" in text, text)
        }

    @Test
    fun unknownStatusWithHolderLosesTheHolderInTheApp() =
        runTest {
            val state = opened(attackSource(atkToken("f", status = "FROZEN", holderName = "Fulano Congelado")))
            val line = assertNotNull(state.view).cardTokens.single()

            assertEquals("Outro (FROZEN)", line.statusLabel)
            assertNull(line.holder)
            assertFalse(line.active)
            state.askRemoval(line)
            assertNull(state.removal, "situação desconhecida não é removível")
        }
}

/** Ataques à tela: leitura com erro, 403 e titular fora do ativo. */
@OptIn(ExperimentalTestApi::class)
class CardTokensAtaqueScreenTest {
    private fun ComposeUiTest.panel(
        source: ReceptionSource,
        manage: Boolean = true,
    ) {
        setContent {
            val scope = rememberCoroutineScope()
            val detail = remember { ReservationDetailState(source, scope).also { it.open(atkA.toString()) } }
            ZenyTheme { ReservationDetailPanel(detail, canManageCards = manage) }
        }
        waitForIdle()
    }

    @Test
    fun serverErrorOnReadShowsCatalogTextAndRetryRereadsTheList() =
        runComposeUiTest {
            val source = attackSource(atkToken()).apply { readError = atkProblem(503) }
            panel(source)

            onNodeWithTag("reservation-detail").assertExists()
            onNodeWithTag("card-tokens").assertExists()
            onNodeWithText(errorMessage(atkProblem(503))).assertExists()
            onNodeWithText("VISA •••• 4242 · 12/2030 · Ativo").assertDoesNotExist()
            assertEquals(1, onAllNodesWithText("Tentar de novo").fetchSemanticsNodes().size)

            source.readError = null
            onNodeWithText("Tentar de novo").performClick()
            waitForIdle()

            onNodeWithText("VISA •••• 4242 · 12/2030 · Ativo").assertExists()
            onNodeWithText(errorMessage(atkProblem(503))).assertDoesNotExist()
            onNodeWithText("Tentar de novo").assertDoesNotExist()
        }

    @Test
    fun forbiddenReadRendersTheSameTreeAsNoTokens() =
        runComposeUiTest {
            val empty = attackSource()
            val forbidden = attackSource(atkToken()).apply { readError = atkProblem(403) }
            var which by mutableStateOf<ReceptionSource>(empty)
            setContent {
                val scope = rememberCoroutineScope()
                val current = which
                val detail =
                    remember(current) { ReservationDetailState(current, scope).also { it.open(atkA.toString()) } }
                ZenyTheme { ReservationDetailPanel(detail, canManageCards = true) }
            }
            waitForIdle()
            val tree = onAllNodes(isRoot()).printToString(Int.MAX_VALUE)
            which = forbidden
            waitForIdle()
            val forbiddenTree = onAllNodes(isRoot()).printToString(Int.MAX_VALUE)

            assertTrue("Maria Souza" in tree, tree)
            assertEquals(tree.withoutIds(), forbiddenTree.withoutIds())
        }

    @Test
    fun removedAndUnknownTokensNeverShowTheHolder() =
        runComposeUiTest {
            panel(
                attackSource(
                    atkToken("r", status = "REMOVED", holderName = "Fulano Removido"),
                    atkToken("p", status = "PURGED", holderName = "Fulano Expurgado"),
                    atkToken("f", status = "FROZEN", holderName = "Fulano Congelado"),
                ),
            )

            onNodeWithText("VISA •••• 4242 · 12/2030 · Removido").assertExists()
            onNodeWithText("VISA •••• 4242 · 12/2030 · Expurgado").assertExists()
            onNodeWithText("VISA •••• 4242 · 12/2030 · Outro (FROZEN)").assertExists()
            val tree = onAllNodes(isRoot()).printToString(Int.MAX_VALUE)
            assertTrue("Expurgado" in tree, "controle: o dump tem o texto da seção")
            assertFalse("Fulano" in tree, tree)
            assertFalse("Remover" in tree, "nenhum botão de remover fora do ativo")
        }

    @Test
    fun networkErrorInTheDialogOffersRetryWithTheSameKeyAndKeepsTheDialog() =
        runComposeUiTest {
            val source =
                attackSource(atkToken()).apply { removeOutcomes += ApiError.Network(RuntimeException(SECRET)) }
            panel(source)

            onNodeWithTag("card-token-remove-t-1").performClick()
            waitForIdle()
            onNodeWithTag("card-token-confirm").performClick()
            waitForIdle()

            onNodeWithTag("card-token-dialog").assertExists()
            onNodeWithTag("card-token-dialog-error").assertExists()
            onNodeWithText("Tentar de novo").assertExists()
            val dialogTree = onAllNodes(isRoot()).printToString(Int.MAX_VALUE)
            assertTrue("Remover o cartão" in dialogTree, "controle: o dump inclui o diálogo")
            assertFalse(SECRET in dialogTree, dialogTree)

            onNodeWithText("Tentar de novo").performClick()
            waitForIdle()

            assertEquals(2, source.removeKeys.size)
            assertEquals(source.removeKeys[0], source.removeKeys[1])
            onNodeWithTag("card-token-dialog").assertDoesNotExist()
            onNodeWithText("VISA •••• 4242 · 12/2030 · Removido").assertExists()
        }
}

/** O dump da árvore traz ids internos de nó, que mudam entre composições: compara só o conteúdo. */
private fun String.withoutIds(): String = replace(Regex("#\\d+"), "#")
