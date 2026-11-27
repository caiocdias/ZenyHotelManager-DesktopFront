package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.NotNotified
import com.zeny.desktop.core.facade.PlanItem
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val TASK_D = "0190f000-0000-7000-8000-00000000a004"
private const val TASK_E = "0190f000-0000-7000-8000-00000000a005"

/** A Governanta que distribui: lê as tarefas e os nomes, a escala, a chave dos setores e gerencia o plano. */
internal val PLANNER = GOVERNESS + ASSIGNMENTS_MANAGE + EMPLOYEES_READ

/** A aba "Plano do dia": a sugestão, os ajustes, a publicação, as recusas, a escala e o tópico `housekeeping`. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass") // um teste por regra do plano, das escritas e do tópico
class HousekeepingPlanStateTest {
    private val source = FakeHousekeepingTasksSource()
    private var date: BusinessDate? = day(27)

    private fun TestScope.planState(permissions: Set<String> = PLANNER): HousekeepingPlanState =
        HousekeepingPlanState(source, backgroundScope, permissions) { date }.also { runCurrent() }

    private fun HousekeepingPlanState.shown(): PlanView = assertNotNull(view, "o plano não chegou")

    private fun PlanView.names() = housekeepers.map { it.name }

    private fun PlanHousekeeper.ids() = tasks.map { it.taskId }

    private fun tasksOn27(vararg ids: String) {
        source.pages[day(27) to null] = Page(ids.map { hkTask(it) }, null)
    }

    private fun scheduleBiaAndCau() {
        source.schedules[day(27)] = listOf(shift(HOUSEKEEPER, BIA), shift(HOUSEKEEPER_2, CAU))
    }

    @Test
    fun missingPlanOffersSuggest() =
        runTest {
            tasksOn27(TASK_A)
            val state = planState()

            val view = state.shown()
            assertFalse(view.exists)
            assertTrue(view.housekeepers.isEmpty() && view.unassigned.isEmpty() && view.outside.isEmpty())
            assertNull(state.error, "sem plano não é erro")
            assertEquals("Sem plano para esta data.", HousekeepingText.NO_PLAN)
            assertEquals("Sugerir", HousekeepingText.SUGGEST)
            assertEquals(listOf(day(27)), source.planReads)
        }

    @Test
    fun suggestMoveAndPublishAssignTheTasks() =
        runTest {
            tasksOn27(TASK_A, TASK_B, TASK_C)
            scheduleBiaAndCau()
            source.suggestion =
                hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1), PlanItem(TASK_B, HOUSEKEEPER, 2)), listOf(TASK_C))
            val tasks = HousekeepingTasksState(source, backgroundScope, PLANNER).also { runCurrent() }
            source.onPublish = { source.emit(RealtimeEvent.Message(HK_TOPIC, PLAN_EVENT, PLAN_ID, 3)) }
            val state = planState()

            state.suggest()
            runCurrent()
            assertEquals(listOf("suggest 2026-11-27 v=null"), source.writes)
            assertEquals(listOf(BIA, CAU), state.shown().names())
            assertEquals(listOf(TASK_A, TASK_B), state.shown().housekeepers[0].ids())
            assertEquals(listOf(TASK_C), state.shown().unassigned.map { it.taskId })

            state.startMove(TASK_B)
            state.moveTo(HOUSEKEEPER_2)
            runCurrent()
            assertEquals(
                "adjust 2026-11-27 v=1 Move(taskId=$TASK_B, employeeId=$HOUSEKEEPER_2, position=1)",
                source.writes.last(),
            )
            assertNull(state.moving, "o seletor fecha depois do ajuste")
            assertEquals(listOf(TASK_A), state.shown().housekeepers[0].ids())
            assertEquals(listOf(TASK_B), state.shown().housekeepers[1].ids())

            state.publish()
            runCurrent()
            assertEquals("publish 2026-11-27 v=2", source.writes.last())
            assertNotNull(state.publication)
            assertEquals("Publicado", state.shown().status)
            val lines = state.shown().housekeepers.flatMap { it.tasks }
            assertEquals(listOf("Atribuída", "Atribuída"), lines.map { it.status }, "o plano relê as tarefas")
            val list = assertNotNull(tasks.tasks)
            assertEquals(listOf("Atribuída", "Atribuída", "Pendente"), list.map { it.status }, "a lista relida")
            assertEquals(listOf(BIA, CAU, "Sem camareira"), list.map { it.housekeeper })
            val assigned =
                source.pages
                    .getValue(day(27) to null)
                    .items
                    .associateBy { it.id }
            assertEquals(
                HOUSEKEEPER_2 to 1,
                assigned.getValue(TASK_B).let {
                    it.assignedEmployeeId to
                        it.assignmentPosition
                },
            )
        }

    @Test
    fun planShowsHousekeepersInScheduleOrderThenUnassigned() =
        runTest {
            source.pages[day(27) to null] =
                Page(
                    listOf(
                        hkTask(TASK_A),
                        hkTask(TASK_B),
                        hkTask(TASK_C),
                        hkTask(TASK_D),
                        hkTask(TASK_E, status = "DONE"),
                        hkTask(REQUESTED, arrival = true),
                    ),
                    null,
                )
            source.schedules[day(27)] = listOf(shift(HOUSEKEEPER_2, CAU), shift(HOUSEKEEPER, BIA))
            source.plans[day(27)] =
                hkPlan(
                    listOf(
                        PlanItem(TASK_A, HOUSEKEEPER, 2),
                        PlanItem(TASK_C, HOUSEKEEPER_3, 1),
                        PlanItem(TASK_B, HOUSEKEEPER, 1),
                    ),
                    listOf(TASK_D),
                )
            val state = planState()

            val view = state.shown()
            assertTrue(view.exists)
            assertEquals("Rascunho", view.status)
            assertEquals(listOf(CAU, BIA, "Camareira"), view.names())
            assertEquals(listOf(true, true, false), view.housekeepers.map { it.scheduled })
            assertEquals(emptyList(), view.housekeepers[0].ids(), "escalada sem tarefa fica à vista")
            assertEquals(listOf(TASK_B, TASK_A), view.housekeepers[1].ids(), "por posição")
            assertEquals(listOf(TASK_C), view.housekeepers[2].ids())
            assertEquals(listOf(TASK_D), view.unassigned.map { it.taskId })
            assertEquals(listOf(0, 1, 2, 3), view.lines.map { it.index })
            assertEquals(listOf(REQUESTED), view.outside.map { it.taskId }, "só as PENDING da data fora do plano")
            val outside = view.outside.single()
            assertEquals(0, outside.index)
            assertEquals("UH 101", outside.location)
            assertEquals("Pendente", outside.status)
            assertEquals("Limpeza de saída", outside.cleaningType)
            assertEquals("2 créditos", outside.credits)
            assertEquals("Chegada prevista", outside.arrival)
            assertNull(outside.from)
        }

    @Test
    fun housekeepersAreShiftsOfTheHousekeepingSector() =
        runTest {
            tasksOn27(TASK_A)
            source.schedules[day(27)] =
                listOf(
                    shift(HOUSEKEEPER, BIA),
                    shift(HOUSEKEEPER, BIA, ScheduleKind.SWAP),
                    shift(HOUSEKEEPER_2, CAU, ScheduleKind.DAY_OFF),
                    shift(HOUSEKEEPER_3, "Dani Recepção", sector = FRONT_SECTOR),
                    shift(TASK_E, "Edu Troca", ScheduleKind.SWAP),
                    shift(TASK_D, "Fê Férias", ScheduleKind.VACATION),
                    shift(REQUESTED, "Gil Falta", ScheduleKind.ABSENCE),
                )
            source.plans[day(27)] = hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER_2, 1)))
            val state = planState()

            assertEquals(listOf(HOUSEKEEPER, TASK_E), state.targets.map { it.employeeId })
            assertEquals(listOf(BIA, "Edu Troca"), state.targets.map { it.name })
            assertNull(state.scheduleNotice)
            assertEquals(listOf(BIA, "Edu Troca", "Camareira"), state.shown().names(), "a de folga fica fora")

            listOf(PLANNER - SCHEDULE_READ, PLANNER - EMPLOYEES_READ).forEach { permissions ->
                source.housekeepersRequests.clear()
                val blind = planState(permissions)

                assertEquals("Sem acesso à escala da data.", blind.scheduleNotice)
                assertTrue(blind.targets.isEmpty())
                assertTrue(source.housekeepersRequests.isEmpty(), "leu a escala sem a permissão")
                assertEquals(listOf("Camareira"), blind.shown().names())
            }
        }

    @Test
    fun includeAddsAnOutsideTask() =
        runTest {
            tasksOn27(TASK_A, TASK_B, TASK_C)
            scheduleBiaAndCau()
            source.plans[day(27)] = hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1)), listOf(TASK_B))
            val state = planState()
            assertEquals(listOf(TASK_C), state.shown().outside.map { it.taskId })

            state.include(TASK_C)
            runCurrent()

            assertEquals(
                listOf("adjust 2026-11-27 v=1 Move(taskId=$TASK_C, employeeId=null, position=2)"),
                source.writes,
            )
            assertEquals(listOf(TASK_B, TASK_C), state.shown().unassigned.map { it.taskId })
            assertTrue(state.shown().outside.isEmpty())
        }

    @Test
    fun leaveWithoutHousekeeperAndRemoveSendTheirShape() =
        runTest {
            tasksOn27(TASK_A, TASK_B)
            scheduleBiaAndCau()
            source.plans[day(27)] =
                hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1), PlanItem(TASK_B, HOUSEKEEPER, 2)))
            val state = planState()

            state.startMove(TASK_A)
            state.moveTo(null)
            runCurrent()
            state.remove(TASK_B)
            runCurrent()

            assertEquals(
                listOf(
                    "adjust 2026-11-27 v=1 Move(taskId=$TASK_A, employeeId=null, position=1)",
                    "adjust 2026-11-27 v=2 Remove(taskId=$TASK_B)",
                ),
                source.writes,
            )
            assertEquals(emptyList(), state.shown().housekeepers[0].ids())
            assertEquals(listOf(TASK_A), state.shown().unassigned.map { it.taskId })
            assertEquals(listOf(TASK_B), state.shown().outside.map { it.taskId }, "retirada volta a fora do plano")
        }

    @Test
    fun staleVersionPublishRereadsThePlan() =
        runTest {
            tasksOn27(TASK_A)
            scheduleBiaAndCau()
            source.plans[day(27)] = hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1)), version = 1)
            val state = planState()
            // Outra sessão ajustou depois da leitura.
            source.plans[day(27)] = hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER_2, 1)), version = 2)

            state.publish()
            runCurrent()

            assertEquals(listOf("publish 2026-11-27 v=1"), source.writes, "repetiu a publicação")
            assertEquals("O plano mudou desde a última leitura. Confira e tente de novo.", state.notice)
            assertEquals(2, source.planReads.size, "não releu o plano")
            assertEquals(listOf(TASK_A), state.shown().housekeepers[1].ids(), "mostra o plano relido")
            assertNull(state.publication)
            assertEquals(
                "PENDING",
                source.pages
                    .getValue(day(27) to null)
                    .items
                    .single()
                    .status,
                "tarefa mudou",
            )
            assertFalse(state.writing)

            state.publish()
            runCurrent()
            assertEquals("publish 2026-11-27 v=2", source.writes.last(), "a nova tentativa usa a versão relida")
            assertNull(state.notice)
        }

    @Test
    fun suggestRace428RereadsThePlan() =
        runTest {
            tasksOn27(TASK_A)
            scheduleBiaAndCau()
            val state = planState()
            assertFalse(state.shown().exists)
            // Outra sessão criou o plano no meio-tempo: a sugestão sem If-Match recebe 428.
            source.plans[day(27)] = hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1)), version = 1)

            state.suggest()
            runCurrent()

            assertEquals(listOf("suggest 2026-11-27 v=null"), source.writes)
            assertEquals(HousekeepingText.STALE_PLAN, state.notice)
            assertTrue(state.shown().exists, "releu o plano criado")
            assertEquals(listOf(TASK_A), state.shown().housekeepers[0].ids())
        }

    @Test
    fun distributionRefusalsLandOnTheFieldOrTheTask() =
        runTest {
            tasksOn27(TASK_A, TASK_B)
            scheduleBiaAndCau()
            source.plans[day(27)] =
                hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1), PlanItem(TASK_B, HOUSEKEEPER, 2)))
            val state = planState()

            // A camareira saiu da escala: a recusa fica no seletor, aberto.
            source.writeFailure = problem("ASSIGNMENT_EMPLOYEE_NOT_SCHEDULED")
            state.startMove(TASK_A)
            state.moveTo(HOUSEKEEPER_2)
            runCurrent()
            assertEquals("Só recebe tarefa quem está na escala do dia.", state.targetError)
            assertEquals(TASK_A, state.moving?.taskId)
            assertNull(state.notice)
            state.cancelMove()
            assertNull(state.targetError)

            // A tarefa já andou: a publicação marca a tarefa pelos ids de errors[].field.
            source.writeFailure =
                problem(
                    "ASSIGNMENT_TASK_NOT_ASSIGNABLE",
                    listOf(FieldError(TASK_B, "ASSIGNMENT_TASK_NOT_ASSIGNABLE", "já andou")),
                )
            state.publish()
            runCurrent()
            val marked = state.shown().housekeepers[0].tasks
            assertNull(marked[0].refusal)
            assertEquals("Esta tarefa não pode ser atribuída no estado em que está.", marked[1].refusal)
            assertNull(state.notice)

            // Sem ids, e as outras recusas, na mensagem do plano.
            mapOf(
                "ASSIGNMENT_TASK_NOT_ASSIGNABLE" to "Esta tarefa não pode ser atribuída no estado em que está.",
                "ASSIGNMENT_PLAN_DATE_INVALID" to "A data do plano de atribuição está fora do período permitido.",
                "HOUSEKEEPING_DATA_INVALID" to "Os dados da governança estão inválidos. Corrija e tente de novo.",
                "CONCURRENT_UPDATE" to "Outra operação mexeu neste registro ao mesmo tempo. Tente de novo.",
            ).forEach { (code, message) ->
                source.writeFailure = problem(code, status = if (code == "CONCURRENT_UPDATE") 409 else 422)
                val before = source.writes.size
                state.remove(TASK_A)
                runCurrent()
                assertEquals(message, state.notice, code)
                assertEquals(before + 1, source.writes.size, "repetiu $code")
            }
            assertTrue(
                state
                    .shown()
                    .housekeepers[0]
                    .tasks
                    .all { it.refusal == null },
                "a marca ficou da escrita velha",
            )
        }

    @Test
    fun notAssignableWithoutAVisibleTaskGoesToThePlanMessage() =
        runTest {
            tasksOn27(TASK_A)
            scheduleBiaAndCau()
            source.plans[day(27)] = hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1)))
            val state = planState()

            // Os ids de errors[].field não casam com nenhuma linha à vista: a recusa não pode sumir.
            source.writeFailure =
                problem(
                    "ASSIGNMENT_TASK_NOT_ASSIGNABLE",
                    listOf(FieldError(TASK_C, "ASSIGNMENT_TASK_NOT_ASSIGNABLE", "já andou")),
                )
            state.publish()
            runCurrent()

            assertEquals("Esta tarefa não pode ser atribuída no estado em que está.", state.notice)
            assertTrue(
                state
                    .shown()
                    .housekeepers[0]
                    .tasks
                    .all { it.refusal == null },
            )
        }

    @Test
    fun publicationShowsNotNotified() =
        runTest {
            tasksOn27(TASK_A)
            scheduleBiaAndCau()
            source.plans[day(27)] = hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1)))
            source.notified = 2
            source.notNotified =
                listOf(
                    NotNotified(HOUSEKEEPER, "NO_USER"),
                    NotNotified(HOUSEKEEPER_2, "NOT_DELIVERED"),
                    NotNotified(HOUSEKEEPER_3, "BOUNCED"),
                )
            val state = planState()

            state.publish()
            runCurrent()

            val publication = assertNotNull(state.publication)
            assertEquals("2 camareiras avisadas", publication.notified)
            assertEquals(
                listOf("$BIA: Sem usuário no sistema", "$CAU: Aviso não entregue", "Camareira: Outro (BOUNCED)"),
                publication.notNotified,
            )
            assertEquals("1 camareira avisada", HousekeepingText.notified(1))
        }

    @Test
    fun planEventsRereadThePlan() =
        runTest {
            tasksOn27(TASK_A)
            val state = planState()
            assertEquals(listOf(setOf(HK_TOPIC)), source.subscribedTopics)
            assertEquals(1, source.planReads.size)

            source.emit(RealtimeEvent.Ready)
            runCurrent()
            assertEquals(2, source.planReads.size, "o primeiro Ready relê")
            source.emit(RealtimeEvent.Ready)
            runCurrent()
            assertEquals(2, source.planReads.size, "só o primeiro Ready relê")
            source.emit(RealtimeEvent.Reset)
            runCurrent()
            assertEquals(3, source.planReads.size)
            source.emit(RealtimeEvent.Message(HK_TOPIC, PLAN_EVENT, PLAN_ID, 4))
            runCurrent()
            assertEquals(4, source.planReads.size)
            source.emit(taskEvent(TASK_A))
            runCurrent()
            assertEquals(5, source.planReads.size)
            source.emit(RealtimeEvent.Message(HK_TOPIC, "housekeeping.other", TASK_A, 1))
            source.emit(RealtimeEvent.Message("rooms", PLAN_EVENT, PLAN_ID, 1))
            runCurrent()
            assertEquals(5, source.planReads.size, "outro type ou tópico releu")

            state.close()
            runCurrent()
            assertEquals(0, source.activeSubscriptions)
        }

    @Test
    fun writesAreDisabledInFlight() =
        runTest {
            tasksOn27(TASK_A)
            scheduleBiaAndCau()
            source.plans[day(27)] = hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1)))
            val state = planState()
            val held = CompletableDeferred<Unit>()
            source.heldWrites += held

            state.suggest()
            runCurrent()
            assertTrue(state.writing)
            state.suggest()
            state.publish()
            state.remove(TASK_A)
            state.include(TASK_A)
            state.startMove(TASK_A)
            state.moveTo(HOUSEKEEPER_2)
            runCurrent()
            assertEquals(1, source.writes.size, "escreveu com outra escrita em voo")

            held.complete(Unit)
            runCurrent()
            assertFalse(state.writing)
        }

    @Test
    fun unknownPlanStatusShowsOther() =
        runTest {
            tasksOn27(TASK_A)
            source.plans[day(27)] = hkPlan(status = "ARCHIVED")
            val state = planState()

            assertEquals("Outro (ARCHIVED)", state.shown().status)
            assertEquals("Publicado", HousekeepingText.planStatus("PUBLISHED"))
            assertEquals("Rascunho", HousekeepingText.planStatus("DRAFT"))
        }

    @Test
    fun carriedOverTasksAreLabelled() =
        runTest {
            tasksOn27(TASK_A)
            source.byId[TASK_C] = hkTask(TASK_C, date = day(26), version = 3)
            source.plans[day(27)] = hkPlan(unassigned = listOf(TASK_A, TASK_C))
            val state = planState()

            assertEquals(listOf(TASK_C), source.taskRequests, "só a que não veio na lista")
            val (today, carried) = state.shown().unassigned
            assertNull(today.from)
            assertEquals("De 26/11", carried.from)
            assertEquals("UH 101", carried.location)
            assertFalse(carried.unavailable)
        }

    @Test
    fun suggestKeepsItsPlanWhenACarriedTaskFailsToRead() =
        runTest {
            tasksOn27(TASK_A)
            source.suggestion = hkPlan(unassigned = listOf(TASK_A, TASK_C))
            val state = planState()
            source.taskFailure = ApiError.Network(IllegalStateException("rede"))

            state.suggest()
            runCurrent()

            assertNull(state.notice, "a sugestão aceita virou recusa")
            assertEquals(listOf(TASK_A, TASK_C), state.shown().unassigned.map { it.taskId })
            assertNotNull(state.error, "a releitura inteira mostra a falha, com Tentar de novo")
            source.taskFailure = null
            source.byId[TASK_C] = hkTask(TASK_C, date = day(26))
            state.refresh()
            runCurrent()
            assertEquals("De 26/11", state.shown().unassigned[1].from)
        }

    @Test
    fun missingTaskShowsUnavailable() =
        runTest {
            tasksOn27(TASK_A)
            source.taskFailure = problem("HOUSEKEEPING_TASK_NOT_FOUND", status = 404)
            source.plans[day(27)] = hkPlan(unassigned = listOf(TASK_B))
            val state = planState()

            val line = state.shown().unassigned.single()
            assertTrue(line.unavailable)
            assertEquals("Tarefa indisponível", line.location)
            assertNull(line.status)
            assertNull(state.error)

            // Uma falha que não é o 404 vai para a mensagem da aba.
            source.taskFailure = ApiError.Network(IllegalStateException("rede"))
            state.refresh()
            runCurrent()
            assertNotNull(state.error)
        }

    @Test
    fun planFollowsTheDateAndDiscardsTheOld() =
        runTest {
            tasksOn27(TASK_A)
            source.plans[day(28)] = hkPlan(date = day(28))
            val held = CompletableDeferred<com.zeny.desktop.core.facade.AssignmentPlan?>()
            source.heldPlans += held
            val state = planState()
            assertNull(state.view)

            date = day(28)
            state.sync()
            runCurrent()
            assertEquals(day(28), state.shown().date)
            held.complete(hkPlan(status = "PUBLISHED"))
            runCurrent()
            assertEquals(day(28), state.shown().date, "a resposta da data velha sobrescreveu")
            assertEquals("Rascunho", state.shown().status)

            state.sync()
            runCurrent()
            assertEquals(listOf(day(27), day(28)), source.planReads, "a mesma data não relê no sync")
        }

    @Test
    fun withoutBothPermissionsThePlanIsNotOffered() =
        runTest {
            listOf(GOVERNESS, setOf(ASSIGNMENTS_MANAGE)).forEach { permissions ->
                val state = planState(permissions)

                assertFalse(state.offered)
                state.suggest()
                state.publish()
                runCurrent()
            }
            assertTrue(source.planReads.isEmpty())
            assertTrue(source.writes.isEmpty())
            assertEquals(0, source.subscriptions)
        }

    @Test
    fun planToStringHidesNames() =
        runTest {
            tasksOn27(TASK_A)
            scheduleBiaAndCau()
            source.plans[day(27)] = hkPlan(listOf(PlanItem(TASK_A, HOUSEKEEPER, 1)))
            source.notNotified = listOf(NotNotified(HOUSEKEEPER, "NO_USER"))
            val state = planState()
            state.publish()
            runCurrent()

            val texts =
                listOf(
                    state.toString(),
                    state.shown().toString(),
                    state.shown().housekeepers.toString(),
                    state.targets.toString(),
                    assertNotNull(state.publication).toString(),
                )
            texts.forEach { assertFalse(BIA in it || CAU in it || "UH 101" in it, it) }
        }

    private fun problem(
        code: String,
        fieldErrors: List<FieldError> = emptyList(),
        status: Int = 422,
    ) = ApiError.Problem(status, code, "detalhe", fieldErrors)
}
