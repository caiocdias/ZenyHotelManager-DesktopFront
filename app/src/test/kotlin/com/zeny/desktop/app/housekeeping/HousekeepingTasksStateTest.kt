package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CommonArea
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val RUNAWAY_PAGES = 20

/** A aba "Tarefas": a lista da data na ordem do servidor, o detalhe, a troca de data e o tópico `housekeeping`. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass") // um teste por regra da lista, da data, do detalhe e do tópico
class HousekeepingTasksStateTest {
    private val source = FakeHousekeepingTasksSource()

    private fun TestScope.tasksState(permissions: Set<String> = GOVERNESS): HousekeepingTasksState =
        HousekeepingTasksState(source, backgroundScope, permissions).also { runCurrent() }

    private fun HousekeepingTasksState.lines() = assertNotNull(tasks, "a lista não chegou")

    private fun HousekeepingTasksState.statuses() = lines().map { it.status }

    private fun page(
        vararg tasks: HousekeepingTask,
        next: String? = null,
    ) = Page(tasks.toList(), next)

    @Test
    fun startsOnTheBusinessDateInServerOrder() =
        runTest {
            source.pages[day(27) to null] =
                page(
                    hkTask(TASK_C, status = "ASSIGNED", credits = 3, arrival = true, employee = HOUSEKEEPER),
                    hkTask(TASK_A, room = null, area = LOBBY, priority = 5, credits = 1),
                )
            val state = tasksState()

            assertEquals(day(27), state.date)
            assertEquals("27/11/2026", state.dateText)
            assertEquals(listOf<Pair<BusinessDate, String?>>(day(27) to null), source.listRequests)
            assertEquals(listOf(TASK_C, TASK_A), state.lines().map { it.id }, "reordenou a resposta")
            val first = state.lines()[0]
            assertEquals("Atribuída", first.status)
            assertEquals("Limpeza de saída", first.cleaningType)
            assertEquals("UH 101", first.location)
            assertEquals("Camareira", first.housekeeper)
            assertEquals("Prioridade 3", first.priority)
            assertEquals("3 créditos", first.credits)
            assertEquals("Chegada prevista", first.arrival)
            val second = state.lines()[1]
            assertEquals("Pendente", second.status)
            assertEquals("Lobby", second.location)
            assertEquals("Sem camareira", second.housekeeper)
            assertEquals("1 crédito", second.credits)
            assertNull(second.arrival)
            assertFalse(state.loading)
            assertNull(state.error)
            assertFalse(state.empty)
        }

    @Test
    fun unknownStatusShowsOther() =
        runTest {
            source.pages[day(27) to null] =
                page(hkTask(TASK_A, status = "BLOCKED", source = "IMPORTED", refusal = "GUEST_ASLEEP"))
            val state = tasksState()

            assertEquals(listOf("Outro (BLOCKED)"), state.statuses())
            state.open(TASK_A)
            val detail = assertNotNull(state.detail)
            assertTrue("Origem: Outro (IMPORTED)" in detail.lines, detail.lines.toString())
            assertTrue("Recusa: Outro (GUEST_ASLEEP)" in detail.lines, detail.lines.toString())
        }

    @Test
    fun labelsFollowTheContract() {
        val statuses =
            mapOf(
                "PENDING" to "Pendente",
                "ASSIGNED" to "Atribuída",
                "IN_PROGRESS" to "Em andamento",
                "PAUSED" to "Pausada",
                "AWAITING_INSPECTION" to "Aguardando inspeção",
                "REJECTED" to "Reprovada",
                "DONE" to "Concluída",
                "REFUSED" to "Recusada",
                "CANCELLED" to "Cancelada",
            )
        statuses.forEach { (value, label) -> assertEquals(label, HousekeepingText.status(value)) }
        val sources =
            mapOf(
                "CHECKOUT" to "Saída",
                "ROOM_MOVE" to "Troca de UH",
                "STAYOVER" to "Permanência",
                "PRE_ARRIVAL" to "Pré-chegada",
                "SCHEDULED" to "Faxina programada",
                "AD_HOC" to "Avulsa",
            )
        sources.forEach { (value, label) -> assertEquals(label, HousekeepingText.source(value)) }
        assertEquals("Não perturbe", HousekeepingText.refusal("DO_NOT_DISTURB"))
        assertEquals("Recusada pelo hóspede", HousekeepingText.refusal("GUEST_REFUSED"))
        assertEquals("1 crédito", HousekeepingText.credits(1))
        assertEquals("0 créditos", HousekeepingText.credits(0))
        assertEquals("Prioridade 5", HousekeepingText.priority(5))
    }

    @Test
    fun detailShowsTheTaskFields() =
        runTest {
            val started = Instant.parse("2026-11-27T10:00:00Z")
            val finished = Instant.parse("2026-11-27T10:45:00Z")
            source.pages[day(27) to null] =
                page(
                    hkTask(
                        TASK_A,
                        status = "REFUSED",
                        source = "STAYOVER",
                        priority = 4,
                        arrival = true,
                        employee = HOUSEKEEPER,
                        notes = NOTES,
                        refusal = "DO_NOT_DISTURB",
                        startedAt = started,
                        finishedAt = finished,
                    ),
                )
            val state = tasksState()

            assertNull(state.detail)
            state.open(TASK_A)

            val detail = assertNotNull(state.detail)
            assertEquals(TASK_A, state.openId)
            assertEquals("UH 101", detail.title)
            assertEquals(NOTES, detail.notes)
            assertEquals(
                listOf(
                    "Situação: Recusada",
                    "Tipo de limpeza: Limpeza de saída",
                    "Origem: Permanência",
                    "Prioridade 4",
                    "2 créditos",
                    "Chegada prevista",
                    "Camareira",
                    "Recusa: Não perturbe",
                    "Criada em 27/11/2026 06:00",
                    "Iniciada em 27/11/2026 07:00",
                    "Terminada em 27/11/2026 07:45",
                ),
                detail.lines,
            )
            state.lines().forEach { assertFalse(NOTES in it.toString(), "observação fora do detalhe") }

            state.closeDetail()
            assertNull(state.detail)
            assertNull(state.openId)
        }

    @Test
    fun detailOmitsWhatTheTaskLacks() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_B))
            val state = tasksState()

            state.open(TASK_B)
            val other = assertNotNull(state.detail)
            assertNull(other.notes)
            assertEquals(
                listOf(
                    "Situação: Pendente",
                    "Tipo de limpeza: Limpeza de saída",
                    "Origem: Saída",
                    "Prioridade 3",
                    "2 créditos",
                    "Sem camareira",
                    "Criada em 27/11/2026 06:00",
                ),
                other.lines,
            )

            source.zone = null
            val withoutZone = tasksState()
            withoutZone.open(TASK_B)
            assertTrue("Criada em —" in assertNotNull(withoutZone.detail).lines)
        }

    @Test
    fun changingTheDateReloads() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A))
            source.pages[day(28) to null] = page(hkTask(TASK_B, date = day(28), status = "DONE"))
            val state = tasksState()
            state.open(TASK_A)

            state.next()
            runCurrent()
            assertEquals(day(28), state.date)
            assertEquals("28/11/2026", state.dateText)
            assertEquals(listOf("Concluída"), state.statuses())
            assertNull(state.detail, "o detalhe de outra data ficou aberto")

            state.previous()
            runCurrent()
            assertEquals(day(27), state.date)
            assertEquals(listOf(TASK_A), state.lines().map { it.id })

            state.setDate("28/11/2026")
            runCurrent()
            assertEquals(day(28), state.date)

            val before = source.listRequests.size
            state.setDate("31/02/2026")
            runCurrent()
            assertNotNull(state.dateError)
            state.setDate("")
            runCurrent()
            assertEquals("Informe a data.", state.dateError)
            assertEquals(before, source.listRequests.size, "data ilegível foi à rede")

            source.businessDate = day(27)
            state.today()
            runCurrent()
            assertEquals(day(27), state.date)
            assertNull(state.dateError)
            assertEquals(
                listOf(day(27), day(28), day(27), day(28), day(27)),
                source.listRequests.map { it.first },
            )
            assertEquals(2, source.businessDayRequests)
        }

    @Test
    fun staleDateResponsesAreDiscarded() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A))
            val state = tasksState()
            val first = CompletableDeferred<Page<HousekeepingTask>>()
            val second = CompletableDeferred<Page<HousekeepingTask>>()
            source.heldPages += first
            source.heldPages += second

            state.next()
            runCurrent()
            state.next()
            runCurrent()
            assertEquals(day(29), state.date, "o segundo clique partiu da data que ainda carregava")

            second.complete(page(hkTask(TASK_C, date = day(29), status = "PAUSED")))
            runCurrent()
            first.complete(page(hkTask(TASK_B, date = day(28), status = "DONE")))
            runCurrent()

            assertEquals(day(29), state.date)
            assertEquals(listOf(TASK_C), state.lines().map { it.id })
            assertEquals(listOf("Pausada"), state.statuses())
            assertFalse(state.loading)
        }

    @Test
    fun taskEventsFollowVersionAndUnknownIds() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A), hkTask(TASK_B))
            val state = tasksState()
            assertEquals(listOf(setOf(HK_TOPIC)), source.subscribedTopics)
            source.emit(RealtimeEvent.Ready)
            runCurrent()
            assertEquals(2, source.listRequests.size, "o primeiro Ready não recarregou")
            source.emit(RealtimeEvent.Ready)
            runCurrent()
            assertEquals(2, source.listRequests.size, "um Ready seguinte recarregou")

            // A linha da lista tem versão nula (desconhecida): a releitura aplica.
            source.byId[TASK_A] = hkTask(TASK_A, status = "IN_PROGRESS", version = 3)
            source.emit(taskEvent(TASK_A, 3))
            runCurrent()
            assertEquals(listOf(TASK_A), source.taskRequests)
            assertEquals(listOf("Em andamento", "Pendente"), state.statuses())
            assertEquals(3L, state.lines()[0].version)

            // Duas releituras invertidas: a mais velha não sobrescreve a mais nova.
            val older = CompletableDeferred<HousekeepingTask>()
            val newer = CompletableDeferred<HousekeepingTask>()
            source.heldTasks += older
            source.heldTasks += newer
            source.emit(taskEvent(TASK_A, 4))
            source.emit(taskEvent(TASK_A, 5))
            runCurrent()
            newer.complete(hkTask(TASK_A, status = "DONE", version = 5))
            runCurrent()
            older.complete(hkTask(TASK_A, status = "PAUSED", version = 4))
            runCurrent()
            assertEquals(listOf("Concluída", "Pendente"), state.statuses())
            source.byId[TASK_A] = hkTask(TASK_A, status = "PAUSED", version = 5)
            source.emit(taskEvent(TASK_A, 5))
            runCurrent()
            assertEquals(listOf("Concluída", "Pendente"), state.statuses(), "a mesma versão sobrescreveu")

            // Tarefa de outra data: ignorada, sem recarga.
            val reloads = source.listRequests.size
            source.byId[TASK_C] = hkTask(TASK_C, date = day(26), version = 2)
            source.emit(taskEvent(TASK_C))
            runCurrent()
            assertEquals(reloads, source.listRequests.size)
            assertEquals(listOf(TASK_A, TASK_B), state.lines().map { it.id })

            // Tarefa da data fora da lista: entra pela recarga da primeira página, na ordem do servidor.
            source.byId[TASK_C] = hkTask(TASK_C, version = 2)
            source.pages[day(27) to null] = page(hkTask(TASK_C, arrival = true), hkTask(TASK_A), hkTask(TASK_B))
            source.emit(taskEvent(TASK_C))
            runCurrent()
            assertEquals(reloads + 1, source.listRequests.size)
            assertEquals(listOf(TASK_C, TASK_A, TASK_B), state.lines().map { it.id })

            // O plano publicado relê a lista; o reset também; outro tipo e outro tópico não.
            source.emit(RealtimeEvent.Message(HK_TOPIC, PLAN_EVENT, "0190f000-0000-7000-8000-00000000f001", 1))
            runCurrent()
            assertEquals(reloads + 2, source.listRequests.size)
            source.emit(RealtimeEvent.Reset)
            runCurrent()
            assertEquals(reloads + 3, source.listRequests.size)
            val byIdReads = source.taskRequests.size
            source.emit(RealtimeEvent.Message(HK_TOPIC, "housekeeping.damage", TASK_A, 9))
            source.emit(RealtimeEvent.Message("rooms", TASK_EVENT, TASK_A, 9))
            runCurrent()
            assertEquals(reloads + 3, source.listRequests.size)
            assertEquals(byIdReads, source.taskRequests.size)
        }

    @Test
    fun openDetailFollowsTheTaskEvents() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A))
            val state = tasksState()
            state.open(TASK_A)

            source.byId[TASK_A] = hkTask(TASK_A, status = "IN_PROGRESS", version = 2)
            source.emit(taskEvent(TASK_A))
            runCurrent()

            assertEquals("Situação: Em andamento", assertNotNull(state.detail).lines.first())
        }

    @Test
    fun overlappingReloadsKeepTheNewest() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A))
            val state = tasksState()
            val first = CompletableDeferred<Page<HousekeepingTask>>()
            val second = CompletableDeferred<Page<HousekeepingTask>>()
            source.heldPages += first
            source.heldPages += second

            state.refresh()
            runCurrent()
            state.refresh()
            runCurrent()
            second.complete(page(hkTask(TASK_A, status = "DONE")))
            runCurrent()
            first.complete(page(hkTask(TASK_A, status = "PAUSED")))
            runCurrent()
            assertEquals(listOf("Concluída"), state.statuses())
            assertFalse(state.loading)

            // A leitura por id iniciada antes de uma recarga e respondida depois dela é descartada.
            val late = CompletableDeferred<HousekeepingTask>()
            source.heldTasks += late
            source.emit(taskEvent(TASK_A, 9))
            runCurrent()
            source.pages[day(27) to null] = page(hkTask(TASK_A, status = "ASSIGNED"))
            state.refresh()
            runCurrent()
            late.complete(hkTask(TASK_A, status = "IN_PROGRESS", version = 9))
            runCurrent()
            assertEquals(listOf("Atribuída"), state.statuses())
        }

    @Test
    fun addShowsANewTaskAtOnce() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A))
            val state = tasksState()
            val requests = source.listRequests.size

            state.add(hkTask(TASK_B, source = "AD_HOC", version = 1))

            assertEquals(listOf(TASK_B, TASK_A), state.lines().map { it.id })
            assertEquals(1L, state.lines()[0].version)
            assertEquals(requests, source.listRequests.size, "esperou a rede")

            state.add(hkTask(TASK_C, date = day(28), version = 1))
            assertEquals(listOf(TASK_B, TASK_A), state.lines().map { it.id }, "entrou a tarefa de outra data")
            state.add(hkTask(TASK_B, status = "DONE", version = 1))
            assertEquals(listOf("Pendente", "Pendente"), state.statuses(), "repetiu ou sobrescreveu a mesma versão")
            assertEquals(2, state.lines().size)
        }

    @Test
    fun withoutTasksReadNoSubscription() =
        runTest {
            val state = tasksState(setOf(STATUS_READ, CONFIG_READ))
            state.refresh()
            state.next()
            runCurrent()

            assertEquals(0, source.subscriptions)
            assertTrue(source.listRequests.isEmpty())
            assertEquals(0, source.businessDayRequests)
            assertNull(state.tasks)
        }

    @Test
    fun withoutNameReadsTheListUsesGenericLabels() =
        runTest {
            source.pages[day(27) to null] =
                page(hkTask(TASK_A, employee = HOUSEKEEPER), hkTask(TASK_B, room = null, area = LOBBY))
            val state = tasksState(setOf(TASKS_READ))

            assertEquals(0, source.typesRequests)
            assertEquals(0, source.areasRequests)
            assertEquals(0, source.roomsRequests)
            assertEquals(listOf("UH", "Área"), state.lines().map { it.location })
            assertEquals(listOf("Tipo de limpeza", "Tipo de limpeza"), state.lines().map { it.cleaningType })
            assertEquals(listOf("Camareira", "Sem camareira"), state.lines().map { it.housekeeper })

            // Com as leituras, mas falhando ou sem o nome: os mesmos rótulos, e a lista segue.
            source.namesFailure = IOException("fora")
            val failing = tasksState()
            assertEquals(listOf("UH", "Área"), failing.lines().map { it.location })
            assertEquals("Tipo de limpeza", failing.lines()[0].cleaningType)
            source.namesFailure = null
            source.rooms = emptyMap()
            source.areas = emptyList()
            source.cleaningTypes = emptyList()
            val unknown = tasksState()
            assertEquals(listOf("UH", "Área"), unknown.lines().map { it.location })
            assertEquals("Tipo de limpeza", unknown.lines()[0].cleaningType)
        }

    @Test
    fun namesAreReadOnceAndRetriedAfterAFailure() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A))
            source.namesFailure = IOException("fora")
            val state = tasksState()
            assertEquals("UH", state.lines()[0].location)

            source.namesFailure = null
            state.refresh()
            runCurrent()
            assertEquals("UH 101", state.lines()[0].location)
            state.refresh()
            runCurrent()

            assertEquals(2, source.typesRequests)
            assertEquals(2, source.areasRequests)
            assertEquals(2, source.roomsRequests)
        }

    @Test
    fun refreshRereadsAndLoadMoreFollowsTheCursor() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A), next = "c2")
            source.pages[day(27) to "c2"] = page(hkTask(TASK_B, status = "DONE"))
            val state = tasksState()
            assertTrue(state.hasMore)

            state.loadMore()
            runCurrent()
            assertEquals(listOf(TASK_A, TASK_B), state.lines().map { it.id })
            assertFalse(state.hasMore)
            state.loadMore()
            runCurrent()
            assertEquals(listOf<Pair<BusinessDate, String?>>(day(27) to null, day(27) to "c2"), source.listRequests)

            // "Atualizar" relê desde a primeira página, até cobrir as tarefas à vista.
            source.listRequests.clear()
            state.refresh()
            runCurrent()
            assertEquals(listOf<Pair<BusinessDate, String?>>(day(27) to null, day(27) to "c2"), source.listRequests)
            assertEquals(listOf(TASK_A, TASK_B), state.lines().map { it.id })
            assertTrue(source.limits.all { it in 1..200 })
        }

    @Test
    fun autoRefreshKeepsTheLoadedPages() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A), next = "c2")
            source.pages[day(27) to "c2"] = page(hkTask(TASK_B), next = "c3")
            source.pages[day(27) to "c3"] = page(hkTask(TASK_C))
            val state = tasksState()
            state.loadMore()
            runCurrent()
            assertEquals(listOf(TASK_A, TASK_B), state.lines().map { it.id })

            // O plano publicado recarrega sozinho: relê as páginas até cobrir as duas tarefas à vista.
            source.pages[day(27) to "c2"] = page(hkTask(TASK_B, status = "ASSIGNED"), next = "c3")
            source.listRequests.clear()
            source.emit(RealtimeEvent.Message(HK_TOPIC, PLAN_EVENT, PLAN_ID, 1))
            runCurrent()
            assertEquals(listOf<Pair<BusinessDate, String?>>(day(27) to null, day(27) to "c2"), source.listRequests)
            assertEquals(listOf(TASK_A, TASK_B), state.lines().map { it.id }, "voltou à primeira página")
            assertEquals(listOf("Pendente", "Atribuída"), state.statuses())
            assertTrue(state.hasMore)

            // "Carregar mais" segue do cursor relido.
            state.loadMore()
            runCurrent()
            assertEquals(listOf(TASK_A, TASK_B, TASK_C), state.lines().map { it.id })
            assertFalse(state.hasMore)

            // A lista encolheu no servidor: relê até acabar, sem pedir além do último cursor.
            source.pages[day(27) to null] = page(hkTask(TASK_A), next = "c2")
            source.pages[day(27) to "c2"] = page(hkTask(TASK_C))
            source.listRequests.clear()
            source.emit(RealtimeEvent.Reset)
            runCurrent()
            assertEquals(listOf<Pair<BusinessDate, String?>>(day(27) to null, day(27) to "c2"), source.listRequests)
            assertEquals(listOf(TASK_A, TASK_C), state.lines().map { it.id })
            assertFalse(state.hasMore)
        }

    @Test
    fun refreshEndsWhenTheServerAlternatesCursorsWithRepeatedTasks() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A), next = "c2")
            source.pages[day(27) to "c2"] = page(hkTask(TASK_B))
            // Sem limite de páginas, um laço sem fim: depois de algumas voltas a porta falha, e a falha aparece.
            val bounded =
                object : HousekeepingTasksSource by source {
                    override suspend fun tasksOf(
                        date: BusinessDate,
                        cursor: String?,
                        limit: Int,
                    ): Page<HousekeepingTask> {
                        check(source.listRequests.size < RUNAWAY_PAGES) { "laço de páginas sem fim" }
                        return source.tasksOf(date, cursor, limit)
                    }
                }
            val state = HousekeepingTasksState(bounded, backgroundScope, GOVERNESS).also { runCurrent() }
            state.loadMore()
            runCurrent()
            assertEquals(listOf(TASK_A, TASK_B), state.lines().map { it.id })

            // O servidor passa a alternar dois cursores com a mesma tarefa: a releitura nunca cobre as duas à vista.
            source.pages[day(27) to null] = page(hkTask(TASK_A), next = "x")
            source.pages[day(27) to "x"] = page(hkTask(TASK_A), next = "y")
            source.pages[day(27) to "y"] = page(hkTask(TASK_A), next = "x")
            source.listRequests.clear()
            source.emit(RealtimeEvent.Reset)
            runCurrent()

            assertTrue(source.listRequests.size <= 3, "páginas relidas: ${source.listRequests.size}")
            assertFalse(state.loading)
            assertNull(state.error)
            assertEquals(listOf(TASK_A), state.lines().map { it.id })
        }

    @Test
    fun newerTaskDateRereadsTheBusinessDate() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A))
            var shellRereads = 0
            val state =
                HousekeepingTasksState(source, backgroundScope, GOVERNESS, onNewerBusinessDate = { shellRereads++ })
            runCurrent()
            assertEquals(day(27), state.date)
            val dayReads = source.businessDayRequests

            // A virada: o servidor já está no dia 28 e as tarefas do dia novo chegam pelo tópico.
            source.businessDate = day(28)
            source.pages[day(28) to null] = page(hkTask(TASK_B, date = day(28)))
            source.byId[TASK_B] = hkTask(TASK_B, date = day(28), version = 1)
            source.emit(taskEvent(TASK_B, 1))
            runCurrent()
            assertEquals(1, shellRereads, "a casca não releu a data")
            assertEquals(dayReads + 1, source.businessDayRequests)
            assertEquals(day(28), state.date)
            assertEquals("28/11/2026", state.dateText)
            assertEquals(listOf(TASK_B), state.lines().map { it.id })

            // Outra tarefa do dia novo, e uma do dia fechado: nenhuma relê a data de novo.
            source.byId[TASK_C] = hkTask(TASK_C, date = day(28), version = 1)
            source.pages[day(28) to null] = page(hkTask(TASK_B, date = day(28)), hkTask(TASK_C, date = day(28)))
            source.emit(taskEvent(TASK_C, 1))
            source.byId[TASK_A] = hkTask(TASK_A, status = "DONE", version = 2)
            source.emit(taskEvent(TASK_A, 2))
            runCurrent()
            assertEquals(1, shellRereads)
            assertEquals(dayReads + 1, source.businessDayRequests)
            assertEquals(listOf(TASK_B, TASK_C), state.lines().map { it.id })

            // Tarefa marcada para um dia à frente da data operacional: relê uma vez e a lista fica no dia 28.
            source.byId[REQUESTED] = hkTask(REQUESTED, date = day(29), version = 1)
            source.emit(taskEvent(REQUESTED, 1))
            source.emit(taskEvent(REQUESTED, 1))
            runCurrent()
            assertEquals(2, shellRereads)
            assertEquals(dayReads + 2, source.businessDayRequests)
            assertEquals(day(28), state.date)
            assertEquals(listOf(TASK_B, TASK_C), state.lines().map { it.id })

            // A releitura da data que falha deixa a próxima tarefa da mesma data tentar de novo.
            source.businessDayFailure = ApiError.Network(IOException("fora"))
            source.byId[REQUESTED] = hkTask(REQUESTED, date = day(30), version = 2)
            source.emit(taskEvent(REQUESTED, 2))
            runCurrent()
            assertEquals(day(28), state.date)
            assertNull(state.error, "a falha da releitura da data virou erro da lista")
            source.businessDayFailure = null
            source.businessDate = day(30)
            source.pages[day(30) to null] = page(hkTask(REQUESTED, date = day(30)))
            source.emit(taskEvent(REQUESTED, 2))
            runCurrent()
            assertEquals(4, shellRereads)
            assertEquals(day(30), state.date)
            assertEquals(listOf(REQUESTED), state.lines().map { it.id })
        }

    @Test
    fun planOfAClosedDayIsNotPublished() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A))
            source.plans[day(27)] = hkPlan(unassigned = listOf(TASK_A))
            val tasks = HousekeepingTasksState(source, backgroundScope, PLANNER)
            runCurrent()
            val plan = HousekeepingPlanState(source, backgroundScope, PLANNER) { tasks.date }
            runCurrent()
            assertNotNull(plan.view)

            // A virada sem `endofday.runs.read`: só a tarefa do dia novo avisa.
            source.businessDate = day(28)
            source.pages[day(28) to null] = page(hkTask(TASK_B, date = day(28)))
            source.plans[day(28)] = hkPlan(unassigned = listOf(TASK_B), date = day(28))
            source.byId[TASK_B] = hkTask(TASK_B, date = day(28), version = 1)
            source.emit(taskEvent(TASK_B, 1))
            runCurrent()
            assertEquals(day(28), tasks.date)

            // A Governanta publica antes de a tela trocar o plano: o do dia fechado não sai.
            plan.publish()
            runCurrent()
            assertTrue(source.writes.none { it.startsWith("publish 2026-11-27") }, source.writes.toString())
            assertEquals(HousekeepingText.STALE_PLAN, plan.notice)
            assertEquals(day(28), source.planReads.last())

            plan.publish()
            runCurrent()
            assertEquals(listOf("publish 2026-11-28 v=1"), source.writes)
        }

    @Test
    fun errorOffersRetry() =
        runTest {
            source.tasksFailure = ApiError.Network(IOException("fora"))
            val state = tasksState()
            assertNotNull(state.error)
            assertFalse(state.loading)
            assertFalse(state.empty)

            source.tasksFailure = null
            source.pages[day(27) to null] = page(hkTask(TASK_A))
            state.retry()
            runCurrent()
            assertNull(state.error)
            assertEquals(listOf(TASK_A), state.lines().map { it.id })
            assertEquals("Tentar de novo", HousekeepingText.RETRY)
        }

    @Test
    fun failedRefreshKeepsTheListWithoutADeadLoadMore() =
        runTest {
            source.pages[day(27) to null] = page(hkTask(TASK_A), next = "c2")
            val state = tasksState()
            assertTrue(state.hasMore)

            source.tasksFailure = ApiError.Network(IOException("fora"))
            state.refresh()
            runCurrent()

            assertNotNull(state.error)
            assertEquals(listOf(TASK_A), state.lines().map { it.id }, "a lista à vista sumiu")
            assertFalse(state.hasMore, "\"Carregar mais\" ficou sem cursor para seguir")
        }

    @Test
    fun emptyDateShowsTheNotice() =
        runTest {
            val state = tasksState()

            assertTrue(state.empty)
            assertEquals(emptyList(), state.lines())
            assertEquals("Nenhuma tarefa nesta data.", HousekeepingText.EMPTY)
        }

    @Test
    fun toStringHidesNotesAndNames() =
        runTest {
            source.areas = listOf(CommonArea(LOBBY, "Lobby SIGILO", true))
            source.pages[day(27) to null] =
                page(hkTask(TASK_A, notes = NOTES, employee = HOUSEKEEPER), hkTask(TASK_B, room = null, area = LOBBY))
            val state = tasksState()
            state.open(TASK_A)

            listOf(state.toString(), assertNotNull(state.detail).toString(), state.lines().toString()).forEach {
                assertFalse("SIGILO" in it, it)
            }
        }

    @Test
    fun closeCancelsTheSubscription() =
        runTest {
            val state = tasksState()
            assertEquals(1, source.activeSubscriptions)

            state.close()
            runCurrent()
            assertEquals(0, source.activeSubscriptions)
            state.refresh()
            runCurrent()
            assertEquals(1, source.listRequests.size)
        }

    @Test
    fun tasksListShowsHousekeeperNamesFromTheSchedule() =
        runTest {
            source.pages[day(27) to null] =
                page(
                    hkTask(TASK_A, status = "ASSIGNED", employee = HOUSEKEEPER),
                    hkTask(TASK_B, status = "ASSIGNED", employee = HOUSEKEEPER_3),
                    hkTask(TASK_C),
                )
            source.pages[day(28) to null] = page(hkTask(TASK_A, date = day(28), employee = HOUSEKEEPER))
            source.schedules[day(27)] =
                listOf(shift(HOUSEKEEPER, BIA, sector = FRONT_SECTOR), shift(HOUSEKEEPER_2, CAU))
            source.schedules[day(28)] = listOf(shift(HOUSEKEEPER, "Bia de Amanhã", date = day(28)))
            val state = tasksState()

            assertEquals(listOf(BIA, "Camareira", "Sem camareira"), state.lines().map { it.housekeeper })
            state.open(TASK_A)
            assertTrue(BIA in assertNotNull(state.detail).lines, "o detalhe mostra o nome")
            assertEquals(listOf(day(27)), source.namesRequests)

            // Trocar a data relê a escala; a resposta da data velha é descartada.
            val held = CompletableDeferred<Unit>()
            source.heldSchedules += held
            state.next()
            runCurrent()
            state.previous()
            runCurrent()
            state.next()
            runCurrent()
            held.complete(Unit)
            runCurrent()
            assertEquals(day(28), state.date)
            assertEquals(listOf("Bia de Amanhã"), state.lines().map { it.housekeeper })
            assertTrue(state.toString().let { BIA !in it && "Bia de Amanhã" !in it }, state.toString())
            assertTrue(state.lines().toString().let { "Bia" !in it }, state.lines().toString())
        }

    @Test
    fun withoutScheduleReadTheListSaysCamareira() =
        runTest {
            source.pages[day(27) to null] =
                page(hkTask(TASK_A, status = "ASSIGNED", employee = HOUSEKEEPER), hkTask(TASK_B))
            source.schedules[day(27)] = listOf(shift(HOUSEKEEPER, BIA))
            val state = tasksState(GOVERNESS - SCHEDULE_READ)

            assertEquals(listOf("Camareira", "Sem camareira"), state.lines().map { it.housekeeper })
            assertTrue(source.namesRequests.isEmpty(), "leu a escala sem staff.schedule.read")

            // A falha da escala deixa o rótulo genérico, sem erro na aba.
            source.scheduleFailure = ApiError.Network(IllegalStateException("rede"))
            val failing = tasksState()
            assertEquals(listOf("Camareira", "Sem camareira"), failing.lines().map { it.housekeeper })
            assertNull(failing.error)
        }
}
