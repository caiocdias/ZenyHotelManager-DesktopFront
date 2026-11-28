package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.facade.PlanItem
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Ataques do testador de etapa (M6 E09) às abas "Tarefas" e à avulsa: cada mecanismo de descarte isolado (o contador
 * de geração sem o cancelamento, e o cancelamento sem o contador), a escala de data velha e o resultado desconhecido
 * da avulsa além da rede.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HousekeepingEtapaAtaqueTest {
    private val source = FakeHousekeepingTasksSource()
    private val receptionist = setOf(TASKS_READ, TASKS_REQUEST, CONFIG_READ, REGISTRY_READ, STATUS_READ)

    private fun TestScope.tasksState(permissions: Set<String> = GOVERNESS): HousekeepingTasksState =
        HousekeepingTasksState(source, backgroundScope, permissions).also { runCurrent() }

    private fun page(
        vararg tasks: HousekeepingTask,
        next: String? = null,
    ) = Page(tasks.toList(), next)

    /**
     * O "Carregar mais" não é o `listJob`: trocar a data não o cancela. Só o contador de geração impede a página da
     * data velha de entrar na lista da nova.
     */
    @Test
    fun loadMoreOfTheOldDateIsDiscardedAfterTheDateChanges() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A), next = "c2")
            source.pages[day(28) to null] = page(hkTask(TASK_C, date = day(28), status = "PAUSED"))
            val state = tasksState()
            assertTrue(state.hasMore)
            val late = CompletableDeferred<Page<HousekeepingTask>>()
            source.heldPages += late

            state.loadMore()
            runCurrent()
            state.next()
            runCurrent()
            assertEquals(listOf(TASK_C), assertNotNull(state.tasks).map { it.id })

            late.complete(page(hkTask(TASK_B, status = "DONE")))
            runCurrent()

            assertEquals(day(28), state.date)
            assertEquals(listOf(TASK_C), assertNotNull(state.tasks).map { it.id }, "a página de 27/11 entrou em 28/11")
            assertFalse(state.hasMore, "a página velha mexeu no \"Carregar mais\" da data nova")
            assertFalse(state.loading)
        }

    /**
     * Uma recarga superada é cancelada: presa na leitura da escala, ela não segue para ler as tarefas da data velha
     * (só o contador de geração descartaria a resposta, mas a ida à rede aconteceria).
     */
    @Test
    fun supersededReadDoesNotGoOnToTheOldDate() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A))
            val state = tasksState()
            val held = CompletableDeferred<Unit>()
            source.heldSchedules += held

            state.next()
            runCurrent()
            state.next()
            runCurrent()
            held.complete(Unit)
            runCurrent()

            assertEquals(day(29), state.date)
            assertFalse(
                source.listRequests.any { it.first == day(28) },
                "a recarga de 28/11, superada, ainda leu as tarefas: ${source.listRequests.map { it.first.toApi() }}",
            )
        }

    /** A escala de outra data, respondida depois da troca, não dá os nomes da data mostrada. */
    @Test
    fun scheduleNamesOfAnOlderDateArrivingLateAreDiscarded() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A, status = "ASSIGNED", employee = HOUSEKEEPER))
            source.pages[day(28) to null] =
                page(hkTask(TASK_A, date = day(28), status = "ASSIGNED", employee = HOUSEKEEPER))
            source.schedules[day(27)] = listOf(shift(HOUSEKEEPER, BIA))
            source.schedules[day(28)] = listOf(shift(HOUSEKEEPER, "Bia de Amanhã", date = day(28)))
            val state = tasksState()
            assertEquals(listOf(BIA), assertNotNull(state.tasks).map { it.housekeeper })

            val held = CompletableDeferred<Unit>()
            source.heldSchedules += held
            state.next()
            runCurrent()
            state.previous()
            runCurrent()
            held.complete(Unit)
            runCurrent()

            assertEquals(day(27), state.date)
            assertEquals(
                listOf(BIA),
                assertNotNull(state.tasks).map { it.housekeeper },
                "o nome veio da escala de 28/11",
            )
        }

    /**
     * A resposta fora do formato (por exemplo, o `201` sem a versão no `ETag`) não diz que o pedido falhou: a tarefa
     * pode ter sido criada. Como na regra comum de escrita (`classifyWriteFailure`: `IncompatibleResponse` é
     * resultado desconhecido), o formulário mostra o aviso fixo e a lista relê, sem repetir.
     */
    @Test
    fun incompatibleResponseOfTheRequestIsAnUnknownOutcome() =
        runTest {
            var rereads = 0
            val form =
                HousekeepingRequestFormState(source, backgroundScope, receptionist, {}) { rereads++ }
                    .also { runCurrent() }
            source.requestFailure = ApiError.IncompatibleResponse(IllegalStateException("sem ETag"))
            form.open(day(27))
            runCurrent()
            form.chooseType(CHECKOUT_TYPE)
            form.chooseRoom(ROOM_101)
            form.submit()
            runCurrent()

            assertEquals("Não foi possível confirmar o pedido. Atualize a lista antes de pedir de novo.", form.error)
            assertEquals(1, rereads, "a lista não foi relida")
            assertEquals(1, source.requests.size)
        }

    /** O `502`/`504` de um proxy (sem corpo do servidor) também deixa o resultado desconhecido. */
    @Test
    fun gatewayErrorOfTheRequestIsAnUnknownOutcome() =
        runTest {
            var rereads = 0
            val form =
                HousekeepingRequestFormState(source, backgroundScope, receptionist, {}) { rereads++ }
                    .also { runCurrent() }
            source.requestFailure = ApiError.Unexpected(502)
            form.open(day(27))
            runCurrent()
            form.chooseType(CHECKOUT_TYPE)
            form.chooseRoom(ROOM_101)
            form.submit()
            runCurrent()

            assertEquals("Não foi possível confirmar o pedido. Atualize a lista antes de pedir de novo.", form.error)
            assertEquals(1, rereads, "a lista não foi relida")
        }

    /** A recusa definitiva (o `409` de já existe) não relê nem mostra o aviso do resultado desconhecido. */
    @Test
    fun alreadyExistsIsDefinitiveAndDoesNotReread() =
        runTest {
            var rereads = 0
            val form =
                HousekeepingRequestFormState(source, backgroundScope, receptionist, {}) { rereads++ }
                    .also { runCurrent() }
            source.requestFailure = ApiError.Problem(409, "HOUSEKEEPING_TASK_ALREADY_EXISTS", "detalhe", emptyList())
            form.open(day(27))
            runCurrent()
            form.chooseType(CHECKOUT_TYPE)
            form.chooseRoom(ROOM_101)
            form.submit()
            runCurrent()

            assertEquals(0, rereads)
            assertTrue(form.error?.contains("HOUSEKEEPING_TASK_ALREADY_EXISTS") == false, "code cru na tela")
            assertTrue(form.visible, "o formulário fechou na recusa")
        }

    /**
     * Duas sessões no mesmo plano: a primeira ajusta (o ajuste não publica no tópico); a segunda, com a versão velha,
     * retira uma tarefa e recebe o `412`: avisa, relê e mostra o ajuste da primeira, sem repetir a escrita.
     */
    @Test
    fun twoSessionsAdjustingTheSamePlanTheSecondRereadsOn412() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A), hkTask(TASK_B))
            source.schedules[day(27)] = listOf(shift(HOUSEKEEPER, BIA), shift(HOUSEKEEPER_2, CAU))
            source.plans[day(27)] =
                hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1), PlanItem(TASK_B, HOUSEKEEPER, 2)))
            val first = HousekeepingPlanState(source, backgroundScope, PLANNER) { day(27) }.also { runCurrent() }
            val second = HousekeepingPlanState(source, backgroundScope, PLANNER) { day(27) }.also { runCurrent() }

            first.startMove(TASK_B)
            first.moveTo(HOUSEKEEPER_2)
            runCurrent()
            assertEquals(2L, source.plans.getValue(day(27)).version)

            second.remove(TASK_A)
            runCurrent()

            assertEquals(HousekeepingText.STALE_PLAN, second.notice)
            assertEquals(1, source.writes.count { it.startsWith("adjust") && "Remove" in it }, "repetiu a escrita")
            val cau = assertNotNull(second.view).housekeepers.single { it.employeeId == HOUSEKEEPER_2 }
            assertEquals(listOf(TASK_B), cau.tasks.map { it.taskId }, "a segunda sessão não releu o ajuste da primeira")
            assertEquals(2L, source.plans.getValue(day(27)).version, "a escrita velha mudou o plano")
            assertFalse(second.writing)
        }

    /** A sugestão respondida depois da troca de data não entra no plano da data nova, e a escrita sai do voo. */
    @Test
    fun suggestionAnsweredAfterTheDateChangedIsDiscarded() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A))
            source.plans[day(28)] = hkPlan(date = day(28), status = "PUBLISHED", version = 4)
            source.suggestion = hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1)))
            var shown: BusinessDate = day(27)
            val state = HousekeepingPlanState(source, backgroundScope, PLANNER) { shown }.also { runCurrent() }
            val held = CompletableDeferred<Unit>()
            source.heldWrites += held

            state.suggest()
            runCurrent()
            assertTrue(state.writing)
            shown = day(28)
            state.sync()
            runCurrent()
            held.complete(Unit)
            runCurrent()

            val view = assertNotNull(state.view)
            assertEquals(day(28), view.date)
            assertEquals("Publicado", view.status, "a sugestão de 27/11 entrou em 28/11")
            assertTrue(view.housekeepers.isEmpty())
            assertFalse(state.writing, "a escrita ficou presa em voo")
        }
}
