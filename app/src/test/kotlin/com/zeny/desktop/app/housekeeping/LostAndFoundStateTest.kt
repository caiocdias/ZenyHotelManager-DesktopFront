package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Page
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

/** A aba "Achados": a lista e o filtro, o detalhe com a versão, o registro e as ações de quem gere, com as recusas. */
@OptIn(ExperimentalCoroutinesApi::class)
class LostAndFoundStateTest {
    private val source = FakeOccurrencesSource()

    private fun TestScope.state(permissions: Set<String> = LF_MANAGER): LostAndFoundState =
        LostAndFoundState(source, backgroundScope, permissions).also { runCurrent() }

    /** O item [id] da lista, aberto e lido por id. */
    private fun TestScope.opened(
        id: String = ITEM_A,
        permissions: Set<String> = LF_MANAGER,
    ): LostAndFoundState =
        state(permissions).also {
            it.open(id)
            runCurrent()
        }

    private fun listed(vararg items: com.zeny.desktop.core.facade.LostAndFoundItem) {
        source.pages[null to null] = Page(items.map { it.copy(version = null) }, null)
        items.forEach { source.byId[it.id] = it.copy(version = it.version ?: 1) }
    }

    @Test
    fun listShowsTheLinesWithoutTheFreeTexts() =
        runTest {
            listed(lfItem(expired = true), lfItem(ITEM_B, room = null, area = LOBBY, status = "RETURNED"))
            val state = state()

            val lines = assertNotNull(state.items)
            assertEquals("UH 101", lines[0].location)
            assertEquals("Guardado", lines[0].status)
            assertEquals("Prazo de guarda vencido", lines[0].expired)
            assertEquals("Achado em 20/11/2026 10:00", lines[0].foundAt)
            assertEquals("Lobby", lines[1].location)
            assertEquals("Devolvido", lines[1].status)
            assertNull(lines[1].expired)
            lines.forEach { assertFalse("SIGILO" in it.toString() + it.location + it.status + it.foundAt) }
            assertEquals(listOf<Pair<Boolean?, String?>>(null to null), source.listRequests)
        }

    @Test
    fun registeredItemShowsStoredInTheList() =
        runTest {
            listed(lfItem(ITEM_A))
            val state = state()
            val form = assertNotNull(state.register)

            form.open()
            runCurrent()
            assertEquals(listOf("UH 101", "UH 205"), form.rooms.map { it.label })
            assertEquals(listOf("Lobby"), form.areas.map { it.label }, "só as ativas")
            assertFalse(form.canSubmit, "sem local")
            form.chooseRoom(ROOM_101)
            form.description = "  $WATCH  "
            form.storagePlace = "   "
            form.submit()
            runCurrent()

            val sent = source.registers.single()
            assertEquals(ROOM_101, sent.roomId)
            assertNull(sent.areaId)
            assertEquals(WATCH, sent.description)
            assertNull(sent.storagePlace, "guarda vazia vai ausente")
            assertFalse(form.visible)
            val lines = assertNotNull(state.items)
            assertEquals(listOf(REGISTERED, ITEM_A), lines.map { it.id }, "o item da resposta entra no topo")
            assertEquals("Guardado", lines[0].status)
            assertEquals(1, source.listRequests.size, "não releu para mostrar")
        }

    @Test
    fun registerRefusesInTheFieldBeforeTheNetwork() =
        runTest {
            val form = assertNotNull(state().register)
            form.open()
            runCurrent()
            form.chooseArea(LOBBY)
            form.description = "   "
            form.submit()
            assertEquals("Informe a descrição do item.", form.error)
            form.description = "x".repeat(501)
            form.submit()
            assertEquals("A descrição passa de 500 caracteres.", form.error)
            form.description = WATCH
            form.storagePlace = "x".repeat(101)
            form.submit()
            assertEquals("O local de guarda passa de 100 caracteres.", form.error)
            runCurrent()
            assertTrue(source.registers.isEmpty())

            form.storagePlace = LOCKER
            source.registerFailure =
                ApiError.Problem(422, "HOUSEKEEPING_OCCURRENCE_UNKNOWN_LOCATION", null, emptyList())
            form.submit()
            runCurrent()
            assertEquals("O local informado para a ocorrência não existe.", form.error)
            assertTrue(form.visible)
        }

    @Test
    fun discardBeforeExpiryShowsTheRefusal() =
        runTest {
            listed(lfItem(expired = false, version = 3))
            val state = opened()
            val before = source.byId.getValue(ITEM_A)

            state.startAction(LostAndFoundAction.DISCARD)
            state.actionText = DISPOSAL
            state.confirm()
            runCurrent()

            assertEquals(listOf("discard $ITEM_A v=3"), source.writes)
            assertEquals("O prazo de guarda deste achado ainda não terminou.", state.notice)
            assertEquals(2, source.itemRequests.size, "não releu o item")
            assertEquals(before, source.byId.getValue(ITEM_A), "o servidor mudou o item")
            assertEquals("Guardado", state.items?.single()?.status)
            assertNull(state.action)
        }

    @Test
    fun returnRecordsToWhomForManagersOnly() =
        runTest {
            listed(lfItem(version = 2))
            val manager = opened()

            assertTrue(LostAndFoundAction.RETURN in manager.actions)
            manager.startAction(LostAndFoundAction.RETURN)
            manager.actionText = "  $RECEIVER "
            manager.confirm()
            runCurrent()

            assertEquals(listOf("return $ITEM_A v=2"), source.writes)
            assertEquals(RECEIVER, source.byId.getValue(ITEM_A).returnedTo, "a quem vai aparado")
            assertEquals("Devolvido", manager.items?.single()?.status, "a resposta substitui a linha")
            val detail = assertNotNull(manager.detail)
            assertTrue("Devolvido a: $RECEIVER" in detail.lines, detail.lines.toString())
            assertTrue(manager.actions.isEmpty(), "fora de STORED, nenhuma ação")

            // Quem só registra não vê o "a quem", mesmo que ele viesse na resposta.
            source.pages[null to null] = Page(listOf(source.byId.getValue(ITEM_A).copy(version = null)), null)
            val reporter = opened(permissions = LF_REPORTER)
            val seen = assertNotNull(reporter.detail)
            assertFalse(seen.lines.any { RECEIVER in it }, seen.lines.toString())
        }

    @Test
    fun reporterSeesNoManagementOrReturnedTo() =
        runTest {
            listed(lfItem(expired = true, version = 4))
            val reporter = opened(permissions = LF_REPORTER)

            assertTrue(reporter.actions.isEmpty())
            reporter.startAction(LostAndFoundAction.DISCARD)
            reporter.actionText = DISPOSAL
            reporter.confirm()
            runCurrent()
            assertNull(reporter.action)
            assertTrue(source.writes.isEmpty())
            assertNotNull(reporter.register, "registra")
            assertNotNull(reporter.detail).let { assertEquals(WATCH, it.description) }

            // Só gerir, sem registrar: as ações, sem o registro.
            val managerOnly = opened(permissions = setOf(LOSTFOUND_MANAGE, STATUS_READ))
            assertNull(managerOnly.register)
            assertEquals(LostAndFoundAction.entries.toList(), managerOnly.actions)
        }

    @Test
    fun staleVersionRereadsTheItem() =
        runTest {
            listed(lfItem(version = 5))
            val state = opened()
            // Outra sessão devolveu o item depois da leitura por id.
            source.byId[ITEM_A] = lfItem(status = "RETURNED", returnedTo = RECEIVER, version = 6)

            state.startAction(LostAndFoundAction.STORAGE)
            state.actionText = LOCKER
            state.confirm()
            runCurrent()

            assertEquals(listOf("storage $ITEM_A v=5"), source.writes, "uma escrita, sem repetir")
            assertEquals("O registro mudou desde a última leitura. Confira e tente de novo.", state.notice)
            assertEquals(listOf(ITEM_A, ITEM_A), source.itemRequests, "não releu o item")
            assertEquals("Devolvido", state.items?.single()?.status)
            assertTrue(state.actions.isEmpty())

            // O 428 também relê.
            listed(lfItem(ITEM_B, version = 1))
            val other = opened(ITEM_B)
            source.writeFailure = ApiError.Problem(428, "PRECONDITION_REQUIRED", null, emptyList())
            other.startAction(LostAndFoundAction.RETURN)
            other.actionText = RECEIVER
            other.confirm()
            runCurrent()
            assertEquals("O registro mudou desde a última leitura. Confira e tente de novo.", other.notice)
            assertEquals(2, source.itemRequests.count { it == ITEM_B })
        }

    @Test
    fun actionsWaitForTheVersionAndTheReadFailureRetries() =
        runTest {
            listed(lfItem(version = 2))
            val held = CompletableDeferred<Unit>()
            source.heldReads += held
            val state = state()

            state.open(ITEM_A)
            runCurrent()
            assertNotNull(state.detail, "o detalhe abre com a linha da lista")
            assertTrue(state.actions.isEmpty(), "sem a versão, nenhuma ação")
            held.complete(Unit)
            runCurrent()
            assertEquals(LostAndFoundAction.entries.toList(), state.actions)

            source.itemFailure = ApiError.Network(IOException("fora"))
            state.open(ITEM_A)
            runCurrent()
            assertNotNull(state.detailError)
            assertTrue(state.actions.isEmpty())
            source.itemFailure = null
            state.retryDetail()
            runCurrent()
            assertNull(state.detailError)
            assertEquals(LostAndFoundAction.entries.toList(), state.actions)
        }

    @Test
    fun discardAndDonateWarnTheTextIsRecorded() =
        runTest {
            listed(lfItem(expired = true, version = 1))
            val state = opened()
            val guest = "Não escreva dado do hóspede (nome, documento, contato)."
            val recorded = "O texto fica gravado no registro."

            state.startAction(LostAndFoundAction.DISCARD)
            assertEquals(listOf(guest, recorded), state.actionWarnings)
            state.startAction(LostAndFoundAction.DONATE)
            assertEquals(listOf(guest, recorded), state.actionWarnings)
            state.startAction(LostAndFoundAction.RETURN)
            assertEquals(listOf(guest, "Registre só o nome de quem recebeu o item."), state.actionWarnings)
            state.startAction(LostAndFoundAction.STORAGE)
            assertEquals(listOf(guest), state.actionWarnings)

            state.startAction(LostAndFoundAction.DONATE)
            state.actionText = "  "
            state.confirm()
            assertEquals("Informe o motivo.", state.fieldError)
            state.actionText = "x".repeat(501)
            state.confirm()
            assertEquals("O motivo passa de 500 caracteres.", state.fieldError)
            runCurrent()
            assertTrue(source.writes.isEmpty())
            state.actionText = " $DISPOSAL "
            state.confirm()
            runCurrent()
            assertEquals(listOf("donate $ITEM_A v=1"), source.writes)
            assertEquals(DISPOSAL, source.byId.getValue(ITEM_A).disposalReason)
            assertEquals("Doado", state.items?.single()?.status)
            assertTrue("Motivo: $DISPOSAL" in assertNotNull(state.detail).lines)
        }

    @Test
    fun expiredFilterReloads() =
        runTest {
            source.pages[null to null] = Page(listOf(lfItem(ITEM_A), lfItem(ITEM_B, expired = true)), null)
            source.pages[true to null] = Page(listOf(lfItem(ITEM_B, expired = true)), "c2")
            source.pages[true to "c2"] = Page(listOf(lfItem(ITEM_A, expired = true)), null)
            source.pages[false to null] = Page(listOf(lfItem(ITEM_A)), null)
            val state = state()

            assertEquals(listOf("Todos", "Vencidos", "No prazo"), LostAndFoundFilter.entries.map { it.label })
            state.chooseFilter(LostAndFoundFilter.EXPIRED)
            runCurrent()
            assertEquals(listOf(ITEM_B), state.items?.map { it.id })
            assertTrue(state.hasMore)
            state.loadMore()
            runCurrent()
            assertEquals(listOf(ITEM_B, ITEM_A), state.items?.map { it.id })
            assertFalse(state.hasMore)
            state.chooseFilter(LostAndFoundFilter.IN_TIME)
            runCurrent()
            assertEquals(listOf(ITEM_A), state.items?.map { it.id })
            state.refresh()
            runCurrent()
            assertEquals(
                listOf<Pair<Boolean?, String?>>(null to null, true to null, true to "c2", false to null, false to null),
                source.listRequests,
            )

            // O registro novo (no prazo) não entra na lista dos vencidos.
            state.chooseFilter(LostAndFoundFilter.EXPIRED)
            runCurrent()
            state.add(lfItem(REGISTERED, version = 1))
            assertEquals(listOf(ITEM_B), state.items?.map { it.id })
        }

    @Test
    fun unknownStatusShowsOther() =
        runTest {
            listed(lfItem(status = "LOST", source = "KIOSK", version = 1))
            val state = opened()

            assertEquals("Outro (LOST)", state.items?.single()?.status)
            val detail = assertNotNull(state.detail)
            assertTrue("Situação: Outro (LOST)" in detail.lines, detail.lines.toString())
            assertTrue("Origem: Outro (KIOSK)" in detail.lines, detail.lines.toString())
            assertTrue(state.actions.isEmpty(), "situação desconhecida, nenhuma ação")
            assertEquals("Registro manual", OccurrenceText.source("MANUAL"))
            assertEquals("App móvel", OccurrenceText.source("OFFLINE"))
            assertEquals("Checklist", OccurrenceText.source("CHECKLIST"))
            assertEquals("Descartado", OccurrenceText.lostFoundStatus("DISCARDED"))
        }

    @Test
    fun unknownOutcomeRereadsWithoutResending() =
        runTest {
            listed(lfItem(version = 2))
            val state = opened()
            val reads = source.listRequests.size
            source.writeFailure = ApiError.Network(IOException("caiu depois do POST"))

            state.startAction(LostAndFoundAction.RETURN)
            state.actionText = RECEIVER
            state.confirm()
            runCurrent()

            assertEquals(1, source.writes.size, "reenviou")
            assertEquals("Não foi possível confirmar a ação. Atualize antes de tentar de novo.", state.notice)
            assertEquals(reads + 1, source.listRequests.size, "não releu a lista")
            assertEquals(2, source.itemRequests.size, "não releu o item")

            // O 5xx também; o CONCURRENT_UPDATE mostra a mensagem, sem repetir.
            source.writeFailure = ApiError.Problem(503, "SERVICE_UNAVAILABLE", null, emptyList())
            state.startAction(LostAndFoundAction.RETURN)
            state.actionText = RECEIVER
            state.confirm()
            runCurrent()
            assertEquals("Não foi possível confirmar a ação. Atualize antes de tentar de novo.", state.notice)
            source.writeFailure = ApiError.Problem(409, "CONCURRENT_UPDATE", null, emptyList())
            state.startAction(LostAndFoundAction.RETURN)
            state.actionText = RECEIVER
            state.confirm()
            runCurrent()
            assertEquals("Outra operação mexeu neste registro ao mesmo tempo. Tente de novo.", state.notice)
            assertEquals(3, source.writes.size)

            // O registro também: relê a lista e não reenvia.
            source.registerFailure = ApiError.Network(IOException("fora"))
            val form = assertNotNull(state.register)
            form.open()
            runCurrent()
            form.chooseRoom(ROOM_101)
            form.description = WATCH
            form.submit()
            runCurrent()
            assertEquals(1, source.registers.size)
            assertEquals("Não foi possível confirmar a ação. Atualize antes de tentar de novo.", form.error)
            assertFalse(form.visible, "o formulário fecha: nada pronto para reenviar")
            assertEquals("Não foi possível confirmar a ação. Atualize antes de tentar de novo.", state.notice)
            assertEquals(reads + 3, source.listRequests.size, "o registro de resultado desconhecido não releu a lista")
            form.submit()
            runCurrent()
            assertEquals(1, source.registers.size, "reenviou o registro")
        }

    @Test
    fun writesAreDisabledInFlight() =
        runTest {
            listed(lfItem(version = 2))
            val state = opened()
            val held = CompletableDeferred<Unit>()
            source.heldWrites += held

            state.startAction(LostAndFoundAction.STORAGE)
            state.actionText = LOCKER
            assertTrue(state.canConfirm)
            state.confirm()
            state.confirm()
            runCurrent()
            assertTrue(state.writing)
            assertFalse(state.canConfirm)
            assertTrue(state.actions.isEmpty(), "ações desligadas em voo")
            state.startAction(LostAndFoundAction.RETURN)
            assertEquals(LostAndFoundAction.STORAGE, state.action)
            held.complete(Unit)
            runCurrent()
            assertEquals(listOf("storage $ITEM_A v=2"), source.writes, "uma escrita por clique")
            assertFalse(state.writing)
            assertTrue("Local de guarda: $LOCKER" in assertNotNull(state.detail).lines)

            // A próxima ação usa a versão da resposta.
            state.startAction(LostAndFoundAction.RETURN)
            state.actionText = RECEIVER
            state.confirm()
            runCurrent()
            assertEquals("return $ITEM_A v=3", source.writes.last())

            // O registro em voo também.
            val form = assertNotNull(state.register)
            form.open()
            runCurrent()
            form.chooseArea(LOBBY)
            form.description = WATCH
            val heldRegister = CompletableDeferred<Unit>()
            source.heldWrites += heldRegister
            form.submit()
            form.submit()
            runCurrent()
            assertTrue(form.sending)
            assertFalse(form.canSubmit)
            heldRegister.complete(Unit)
            runCurrent()
            assertEquals(1, source.registers.size)
        }

    @Test
    fun toStringHidesTheTexts() =
        runTest {
            listed(lfItem(returnedTo = RECEIVER, reason = DISPOSAL, version = 1))
            val state = opened()
            state.startAction(LostAndFoundAction.RETURN)
            state.actionText = RECEIVER
            val form = assertNotNull(state.register)
            form.open()
            runCurrent()
            form.description = WATCH
            form.storagePlace = LOCKER

            val texts = listOf(state.toString(), form.toString(), state.detail.toString(), state.items.toString())
            texts.forEach { assertFalse("SIGILO" in it, it) }
        }
}
