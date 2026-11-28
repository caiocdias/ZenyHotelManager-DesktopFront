package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.DamageReport
import com.zeny.desktop.core.facade.LostAndFoundItem
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.TransactionCodeResponse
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
import kotlin.test.assertTrue

private const val STALE = "O registro mudou desde a última leitura. Confira e tente de novo."
private const val UNKNOWN_OUTCOME = "Não foi possível confirmar a ação. Atualize antes de tentar de novo."
private const val ONLY_WAIVE_NOTICE = "Sem reserva vinculada, o dano só pode ser dispensado."
private const val CODE_LINE = "Código de lançamento: DANO — Dano ao patrimônio"

/** Os códigos de lançamento chegam só quando o teste solta o [gate]; o resto é a porta de teste. */
private class LateCodesSource(
    private val inner: FakeOccurrencesSource,
    private val gate: CompletableDeferred<Unit>,
) : OccurrencesSource by inner {
    override suspend fun transactionCodes(): List<TransactionCodeResponse> {
        gate.await()
        return inner.transactionCodes()
    }
}

/**
 * Ataque do testador de etapa (M6 E11) às abas "Achados" e "Danos": as releituras por `409`, o `428` sem corpo, o
 * resultado desconhecido do registro, a cobrança depois de uma recusa definitiva e os códigos que chegam tarde.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OccurrencesEtapaAtaqueTest {
    private val source = FakeOccurrencesSource()

    private fun TestScope.lostAndFound(): LostAndFoundState =
        LostAndFoundState(source, backgroundScope, LF_MANAGER).also { runCurrent() }

    private fun TestScope.openedItem(id: String = ITEM_A): LostAndFoundState =
        lostAndFound().also {
            it.open(id)
            runCurrent()
        }

    private fun listedItems(vararg items: LostAndFoundItem) {
        source.pages[null to null] = Page(items.map { it.copy(version = null) }, null)
        items.forEach { source.byId[it.id] = it.copy(version = it.version ?: 1) }
    }

    private fun listedDamages(vararg damages: DamageReport) {
        source.damagePages[null] = Page(damages.map { it.copy(version = null) }, null)
        damages.forEach { source.damagesById[it.id] = it.copy(version = it.version ?: 1) }
    }

    private fun TestScope.openedDamage(
        id: String = DAMAGE_A,
        from: OccurrencesSource = source,
    ): DamageReportsState =
        DamageReportsState(from, backgroundScope, DM_MANAGER).also {
            runCurrent()
            it.open(id)
            runCurrent()
        }

    private fun reviewed(version: Long = 3) =
        dmReport(status = "REVIEWED", final = money("150.00"), code = DAMAGE_CODE.toString(), version = version)

    // --- Achados -------------------------------------------------------------------------------------------------

    @Test
    fun lostAndFoundTransitionNotAllowedRereadsAndShowsTheNewState() =
        runTest {
            listedItems(lfItem(version = 4))
            val state = openedItem()
            // Outra sessão devolveu o item sem subir a versão que esta sessão conhece (a recusa é a da situação).
            source.byId[ITEM_A] = lfItem(status = "RETURNED", returnedTo = RECEIVER, version = 4)

            state.startAction(LostAndFoundAction.STORAGE)
            state.actionText = LOCKER
            state.confirm()
            runCurrent()

            assertEquals(listOf("storage $ITEM_A v=4"), source.writes, "uma escrita, sem repetir")
            assertEquals("Esta ação não vale para a situação atual do achado.", state.notice)
            assertEquals(listOf(ITEM_A, ITEM_A), source.itemRequests, "não releu o item depois do 409")
            assertEquals("Devolvido", state.items?.single()?.status)
            assertTrue(state.actions.isEmpty(), "o item relido não está mais guardado")
        }

    @Test
    fun lostAndFoundPreconditionRequiredWithoutBodyRereadsAsStale() =
        runTest {
            listedItems(lfItem(version = 2))
            val state = openedItem()
            source.writeFailure = ApiError.Unexpected(428)

            state.startAction(LostAndFoundAction.RETURN)
            state.actionText = RECEIVER
            state.confirm()
            runCurrent()

            assertEquals(1, source.writes.size)
            assertEquals(STALE, state.notice)
            assertEquals(listOf(ITEM_A, ITEM_A), source.itemRequests, "o 428 sem corpo não releu o item")
        }

    @Test
    fun lostAndFoundRegisterUnknownOutcomeRereadsTheList() =
        runTest {
            val state = lostAndFound()
            val reads = source.listRequests.size
            source.registerFailure = ApiError.Network(IOException("caiu depois do POST"))
            val form = assertNotNull(state.register)
            form.open()
            runCurrent()
            form.chooseRoom(ROOM_101)
            form.description = WATCH
            form.submit()
            runCurrent()

            assertEquals(1, source.registers.size)
            assertEquals(UNKNOWN_OUTCOME, form.error)
            assertEquals(reads + 1, source.listRequests.size, "o resultado desconhecido não releu a lista")
        }

    /** Defeito conhecido (fila da rodada de correção): o formulário fica pronto para reenviar o mesmo registro. */
    @Test
    fun lostAndFoundRegisterUnknownOutcomeIsNotReadyToResend() =
        runTest {
            val state = lostAndFound()
            source.registerFailure = ApiError.Network(IOException("caiu depois do POST"))
            val form = assertNotNull(state.register)
            form.open()
            runCurrent()
            form.chooseRoom(ROOM_101)
            form.description = WATCH
            form.submit()
            runCurrent()

            form.submit()
            runCurrent()
            assertEquals(1, source.registers.size, "o segundo clique reenviou o registro de resultado desconhecido")
        }

    /** Defeito conhecido (fila da rodada de correção): depois do `412`, as ações voltam com a versão velha. */
    @Test
    fun lostAndFoundActionsWaitForTheRereadAfterAStaleRefusal() =
        runTest {
            listedItems(lfItem(version = 5))
            val state = openedItem()
            source.byId[ITEM_A] = lfItem(storage = "Outro armário", version = 6)
            val held = CompletableDeferred<Unit>()
            source.heldReads += held

            state.startAction(LostAndFoundAction.STORAGE)
            state.actionText = LOCKER
            state.confirm()
            runCurrent()
            assertEquals(STALE, state.notice)

            assertTrue(state.actions.isEmpty(), "as ações voltaram com a versão 5 antes da releitura")
            state.startAction(LostAndFoundAction.STORAGE)
            state.actionText = LOCKER
            state.confirm()
            runCurrent()
            assertEquals(1, source.writes.size, "mandou outra escrita com a versão velha")
            held.complete(Unit)
            runCurrent()
        }

    // --- Danos ---------------------------------------------------------------------------------------------------

    @Test
    fun damagePreconditionRequiredWithoutBodyRereadsAsStale() =
        runTest {
            listedDamages(reviewed())
            val state = openedDamage()
            source.damageFailure = ApiError.Unexpected(428)

            state.startAction(DamageAction.WAIVE)
            state.waive.reason = WAIVER
            state.confirm()
            runCurrent()

            assertEquals(1, source.damageWrites.size)
            assertEquals(STALE, state.notice)
            assertEquals(listOf(DAMAGE_A, DAMAGE_A), source.damageRequests, "o 428 sem corpo não releu o dano")
        }

    @Test
    fun chargeWithoutReservationRereadsAndOnlyWaives() =
        runTest {
            listedDamages(reviewed())
            val state = openedDamage()
            // Outra sessão retirou o vínculo; esta ainda vê a reserva.
            source.damagesById[DAMAGE_A] = reviewed().copy(reservationId = null)

            state.startAction(DamageAction.CHARGE)
            runCurrent()
            state.charge.chooseFolio(DAMAGE_FOLIO.toString())
            state.confirm()
            runCurrent()

            assertEquals(1, source.damageWrites.size)
            assertEquals(ONLY_WAIVE_NOTICE, state.notice)
            assertEquals(listOf(DAMAGE_A, DAMAGE_A), source.damageRequests, "não releu o dano depois do 409")
            assertEquals(listOf(DamageAction.REVIEW, DamageAction.WAIVE), state.actions, "sem cobrar sem vínculo")
            assertTrue("Sem reserva" in assertNotNull(state.detail).lines)
        }

    @Test
    fun chargeConfirmationShowsTheCodeThatArrivesAfterThePanelOpens() =
        runTest {
            listedDamages(reviewed())
            val gate = CompletableDeferred<Unit>()
            val state = openedDamage(from = LateCodesSource(source, gate))

            state.startAction(DamageAction.CHARGE)
            runCurrent()
            state.charge.chooseFolio(DAMAGE_FOLIO.toString())
            gate.complete(Unit)
            runCurrent()

            assertTrue(CODE_LINE in assertNotNull(state.detail).lines, "o detalhe já mostra o código")
            assertTrue(
                CODE_LINE in state.charge.summary,
                "a confirmação da cobrança não mostra o código: ${state.charge.summary}",
            )
        }

    @Test
    fun definitiveChargeRefusalsShowTheCatalogMessageWithoutCharging() =
        runTest {
            val refusals =
                mapOf(
                    "FOLIO_CLOSED" to "A conta já está fechada.",
                    "ROUTING_TARGET_CLOSED" to "A conta de destino do roteamento está fechada.",
                    "HOUSEKEEPING_DAMAGE_FOLIO_INVALID" to "A conta escolhida está encerrada ou é de outra reserva.",
                )
            refusals.forEach { (code, message) ->
                source.damageWrites.clear()
                listedDamages(reviewed())
                source.damageFailure = ApiError.Problem(422, code, null, emptyList())
                val state = openedDamage()

                state.startAction(DamageAction.CHARGE)
                runCurrent()
                state.charge.chooseFolio(DAMAGE_FOLIO.toString())
                state.confirm()
                runCurrent()

                assertEquals(1, source.damageWrites.size, "$code: mais de uma escrita por clique")
                assertEquals(message, state.notice, code)
                assertFalse(code in state.notice.orEmpty(), "$code: o código cru na tela")
                assertEquals("Revisado", state.items?.single()?.status, "$code: a linha mudou sem a cobrança")
                assertEquals("REVIEWED", source.damagesById.getValue(DAMAGE_A).status)
                assertFalse(state.writing, "$code: ficou em voo")
                state.close()
            }
        }

    @Test
    fun damageTransitionNotAllowedRereadsTheDamage() =
        runTest {
            listedDamages(reviewed())
            val state = openedDamage()
            // Outra sessão já cobrou; a versão conhecida coincide e a recusa é a da situação.
            source.damagesById[DAMAGE_A] =
                reviewed().copy(status = "CHARGED", folioId = DAMAGE_FOLIO.toString(), postingId = POSTING_ID)

            state.startAction(DamageAction.WAIVE)
            state.waive.reason = WAIVER
            state.confirm()
            runCurrent()

            assertEquals(1, source.damageWrites.size)
            assertEquals("Esta ação não é permitida para a situação atual do dano.", state.notice)
            assertEquals("Cobrado", state.items?.single()?.status)
            assertTrue(state.actions.isEmpty(), "um dano cobrado não tem ação")
        }
}
