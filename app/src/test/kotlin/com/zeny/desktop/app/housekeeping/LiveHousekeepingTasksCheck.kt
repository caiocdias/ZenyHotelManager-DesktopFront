package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.AssignmentPlan
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.RoomStatusResponse.Occupancy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.TimeSource

private const val LOAD_TIMEOUT_MILLIS = 30_000L
private const val CHANGE_TIMEOUT_MILLIS = 10_000L
private const val LIMIT_MILLIS = 2_000L
private const val POLL_MILLIS = 25L
private const val LIVE_PAGE = 200
private const val MANAGE = "housekeeping.assignments.manage"
private const val REQUEST = "housekeeping.tasks.request"
private const val ASSIGNED_LABEL = "Atribuída"

/**
 * A porta real das tarefas, anotando quando o tópico ficou pronto ([ready]) e quantas vezes o plano foi lido
 * ([planReads]); com [live] falso, sem tempo real (o estado guarda a versão que leu, para o `412`).
 */
private class WatchedSource(
    private val real: HousekeepingTasksSource,
    private val live: Boolean = true,
) : HousekeepingTasksSource by real {
    @Volatile
    var ready = false
    val planReads = AtomicInteger()

    override suspend fun plan(date: BusinessDate): AssignmentPlan? =
        real.plan(date).also { planReads.incrementAndGet() }

    override fun events(topics: Set<String>): Flow<RealtimeEvent> =
        if (live) real.events(topics).onEach { if (it == RealtimeEvent.Ready) ready = true } else emptyFlow()
}

/** Uma sessão real: a conexão, o core por baixo e as permissões efetivas; nada no `toString` além do papel. */
private class Session(
    val role: String,
    val core: ZenyCore,
    val connection: CoreConnection,
    val permissions: Set<String>,
) {
    val source: HousekeepingTasksSource get() = connection.housekeepingTasksSource()

    override fun toString() = "Session($role)"
}

/**
 * Verificação ao vivo das tarefas de governança e do plano do dia (M6 E09), com sessões reais sobre o
 * `CoreConnection` e os estados reais numa thread só, como na UI:
 *
 * 1. a Governanta (`ZENY_LIVE_HOUSEKEEPER_*`) vê as tarefas da data operacional na ordem do servidor, iguais às que a
 *    fachada lê da API (critério 1);
 * 2. a Recepcionista (`ZENY_LIVE_RECEPTIONIST_*`, se definida, ou `ZENY_LIVE_VIEWER_*`, a `recepcao` do seed) pede uma
 *    avulsa numa UH vaga sem tarefa do tipo na data (um `409 HOUSEKEEPING_TASK_ALREADY_EXISTS` passa à próxima UH): ela
 *    aparece na lista dela na hora e na da Governanta ao "Atualizar" (critério 2);
 * 3. a Governanta sugere, move uma tarefa da data para outra camareira escalada e publica: as tarefas do plano ficam
 *    `ASSIGNED` com a camareira e a posição (lidas por id na API), e a lista da outra sessão — o Gerente
 *    (`ZENY_LIVE_MANAGER_*`), se definido, ou a Recepcionista — mostra a tarefa movida atribuída em até 2 s, sem
 *    recarregar (critérios 2 e 3);
 * 4. um segundo estado do plano, sem tempo real e com a versão de antes da publicação, publica: o `412` mostra o aviso
 *    e relê o plano, e a versão no servidor não muda (critério 3);
 * 5. a Recepcionista não tem a aba "Plano do dia" (critério 4).
 *
 * Deixa o ambiente com o plano publicado e a avulsa criada (o servidor não apaga avulsa). Pulada sem o opt-in
 * `ZENY_LIVE_HOUSEKEEPING=1` (checado antes de ler qualquer credencial); com ele, a falta de credencial, de tarefa,
 * de duas camareiras escaladas ou da leitura dos tipos de limpeza da Recepcionista **falha** com "rode o seed".
 * Credenciais só do ambiente, nunca impressas; na saída, só datas, contagens e tempos. Comando, só num subshell:
 * `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_HOUSEKEEPING=1 ./gradlew :app:test --tests '*LiveHousekeepingTasksCheck'
 * --rerun)`
 */
class LiveHousekeepingTasksCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(
            System.getenv("ZENY_LIVE_HOUSEKEEPING") == "1",
            "sem ZENY_LIVE_HOUSEKEEPING=1: verificação real pulada",
        )
    }

    @Test
    fun governessSeesTheBusinessDayTasksInServerOrder() =
        withSession("a Governanta", "ZENY_LIVE_HOUSEKEEPER") { governess ->
            withUi { ui, scope ->
                val state = runBlocking(ui) { HousekeepingTasksState(governess.source, scope, governess.permissions) }
                try {
                    val shown = loadAll(ui, state)
                    val today = runBlocking(ui) { state.date } ?: fail("a data operacional não chegou")
                    assertEquals(
                        runBlocking {
                            governess.core.hotel
                                .businessDay()
                                .date
                        },
                        today,
                        "fora da data operacional",
                    )
                    val api = allTasks(governess, today)
                    if (api.isEmpty()) fail("nenhuma tarefa em ${today.toApi()}: rode o seed")
                    assertEquals(api.map { it.id }, shown.map { it.id }, "a lista difere da ordem do servidor")
                    // A situação de cada linha é o rótulo do contrato, ou "Outro (VALOR)" para a desconhecida.
                    assertEquals(api.map { HousekeepingText.status(it.status) }, shown.map { it.status })
                    println(
                        "LiveHousekeepingTasksCheck: ${today.toApi()} com ${shown.size} tarefas na ordem do servidor",
                    )
                } finally {
                    runBlocking(ui) { state.close() }
                }
            }
        }

    @Test
    fun receptionistAdHocShowsAtOnceAndOnTheGovernessRefresh() =
        withDesk { desk ->
            withSession("a Governanta", "ZENY_LIVE_HOUSEKEEPER") { governess ->
                assertTrue(REQUEST in desk.permissions, "a Recepcionista sem housekeeping.tasks.request")
                if (CONFIG_READ !in desk.permissions) {
                    fail("a Recepcionista sem housekeeping.config.read (perfil de demo do PF-07): rode o seed")
                }
                withUi { ui, scope ->
                    val list = runBlocking(ui) { HousekeepingTasksState(desk.source, scope, desk.permissions) }
                    val created = mutableListOf<HousekeepingTask>()
                    val form =
                        runBlocking(ui) {
                            HousekeepingRequestFormState(desk.source, scope, desk.permissions, {
                                created += it
                                list.add(it)
                            }, list::refresh)
                        }
                    val other =
                        runBlocking(ui) { HousekeepingTasksState(governess.source, scope, governess.permissions) }
                    try {
                        val before = loadAll(ui, list)
                        val today = runBlocking(ui) { list.date } ?: fail("a data operacional não chegou")
                        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { form.offeredOn(today) }
                        val task = requestOnAVacantRoom(ui, desk, form, today, created)
                        val mine = runBlocking(ui) { assertNotNull(list.tasks) }
                        assertTrue(
                            mine.any { it.id == task.id },
                            "a avulsa não apareceu na hora na lista da Recepcionista",
                        )
                        assertTrue(before.none { it.id == task.id })

                        loadAll(ui, other)
                        runBlocking(ui) { other.refresh() }
                        val theirs = loadAll(ui, other)
                        assertTrue(theirs.any { it.id == task.id }, "a avulsa não apareceu na Governanta ao atualizar")
                        println("LiveHousekeepingTasksCheck: avulsa ${task.id} em ${today.toApi()}, nas duas listas")
                    } finally {
                        runBlocking(ui) {
                            form.close()
                            list.close()
                            other.close()
                        }
                    }
                }
            }
        }

    @Test
    @Suppress("LongMethod") // um roteiro só: sugerir, mover, publicar, ver na outra sessão e o 412 da versão velha
    fun suggestMovePublishAssignsTheTasksAndTheOtherSessionSeesItAndAStaleVersionGets412() =
        withSession("a Governanta", "ZENY_LIVE_HOUSEKEEPER") { governess ->
            withOtherSession { watcher ->
                assertTrue(MANAGE in governess.permissions, "a Governanta sem housekeeping.assignments.manage")
                assertTrue(SCHEDULE_READ in governess.permissions && EMPLOYEES_READ in governess.permissions)
                val today =
                    runBlocking {
                        governess.core.hotel
                            .businessDay()
                            .date
                    }
                withUi { ui, scope ->
                    val watched = WatchedSource(watcher.source)
                    val otherList = runBlocking(ui) { HousekeepingTasksState(watched, scope, watcher.permissions) }
                    val plan =
                        runBlocking(
                            ui,
                        ) { HousekeepingPlanState(governess.source, scope, governess.permissions) { today } }
                    val stale = WatchedSource(governess.source, live = false)
                    var stalePlan: HousekeepingPlanState? = null
                    try {
                        loadAll(ui, otherList)
                        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { watched.ready }
                        awaitPlan(ui, plan)
                        if (runBlocking(ui) { plan.targets.size } < 2) {
                            fail("menos de duas camareiras escaladas em ${today.toApi()}: rode o seed")
                        }

                        // 3. sugerir, mover para a outra camareira e publicar.
                        runBlocking(ui) { plan.suggest() }
                        awaitWrite(ui, plan)
                        val suggested = runBlocking(ui) { assertNotNull(plan.view) }
                        assertTrue(suggested.exists, "a sugestão não criou o plano")
                        val (line, target) = runBlocking(ui) { pickMove(plan) }
                        runBlocking(ui) {
                            plan.startMove(line.taskId)
                            plan.moveTo(target)
                        }
                        awaitWrite(ui, plan)
                        val moved = runBlocking(ui) { assertNotNull(plan.view) }
                        val home = moved.housekeepers.single { it.employeeId == target }
                        assertTrue(
                            home.tasks.any { it.taskId == line.taskId },
                            "a tarefa não foi para a outra camareira",
                        )

                        stalePlan =
                            runBlocking(ui) { HousekeepingPlanState(stale, scope, governess.permissions) { today } }
                        awaitPlan(ui, stalePlan)
                        val before =
                            runBlocking { governess.core.housekeepingPlan.plan(today) } ?: fail("o plano sumiu")

                        runBlocking(ui) { plan.publish() }
                        val published = TimeSource.Monotonic.markNow()
                        awaitWrite(ui, plan)
                        assertNotNull(runBlocking(ui) { plan.publication }, "a publicação não apareceu")
                        assertNull(runBlocking(ui) { plan.notice }, "a publicação foi recusada")
                        awaitOn(ui, CHANGE_TIMEOUT_MILLIS) {
                            otherList.tasks?.firstOrNull { it.id == line.taskId }?.let {
                                it.status == ASSIGNED_LABEL && it.housekeeper != HousekeepingText.NO_HOUSEKEEPER
                            } == true
                        }
                        val elapsed = published.elapsedNow().inWholeMilliseconds
                        println(
                            "LiveHousekeepingTasksCheck: a lista de ${watcher.role} mostrou " +
                                "a atribuição em $elapsed ms",
                        )
                        assertTrue(
                            elapsed <= LIMIT_MILLIS,
                            "a outra sessão levou $elapsed ms (limite $LIMIT_MILLIS ms)",
                        )

                        val after = runBlocking { governess.core.housekeepingPlan.plan(today) } ?: fail("o plano sumiu")
                        assertEquals("PUBLISHED", after.status)
                        assertTrue(after.version > before.version)
                        after.items.forEach { item ->
                            val task = runBlocking { governess.core.housekeeping.task(item.taskId) }
                            assertEquals("ASSIGNED", task.status, "tarefa do plano fora de ASSIGNED")
                            assertEquals(item.employeeId, task.assignedEmployeeId, "a camareira não foi gravada")
                            assertEquals(item.position, task.assignmentPosition, "a posição não foi gravada")
                        }

                        // 4. a versão de antes da publicação: 412, aviso e releitura; o servidor não muda.
                        val reads = stale.planReads.get()
                        runBlocking(ui) { stalePlan.publish() }
                        awaitWrite(ui, stalePlan)
                        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !stalePlan.loading && stale.planReads.get() > reads }
                        assertEquals(HousekeepingText.STALE_PLAN, runBlocking(ui) { stalePlan.notice })
                        assertEquals("Publicado", runBlocking(ui) { stalePlan.view?.status }, "o plano não foi relido")
                        val untouched = runBlocking { governess.core.housekeepingPlan.plan(today) }
                        assertEquals(after.version, untouched?.version, "a publicação velha mudou o plano")
                        println(
                            "LiveHousekeepingTasksCheck: ${today.toApi()} publicado com ${after.items.size} itens " +
                                "(versão ${after.version}); a versão ${before.version} recebeu 412",
                        )
                    } finally {
                        runBlocking(ui) {
                            otherList.close()
                            plan.close()
                            stalePlan?.close()
                        }
                    }
                }
            }
        }

    @Test
    fun receptionistHasNoPlanTab() =
        withDesk { desk ->
            assertFalse(MANAGE in desk.permissions, "a Recepcionista com housekeeping.assignments.manage")
            withUi { ui, scope ->
                val plan = runBlocking(ui) { HousekeepingPlanState(desk.source, scope, desk.permissions) { null } }
                try {
                    assertFalse(runBlocking(ui) { plan.offered }, "a Recepcionista tem a aba \"Plano do dia\"")
                } finally {
                    runBlocking(ui) { plan.close() }
                }
            }
        }

    /** Uma linha da data (sem "De dd/MM") e uma camareira escalada que não é a dela. */
    private fun pickMove(plan: HousekeepingPlanState): Pair<PlanTaskLine, String> {
        val view = assertNotNull(plan.view)
        val owner = view.housekeepers.flatMap { h -> h.tasks.map { it.taskId to h.employeeId } }.toMap()
        val line =
            view.lines.firstOrNull { !it.unavailable && it.from == null }
                ?: fail("o plano de ${view.date.toApi()} sem tarefa da data: rode o seed")
        val target =
            plan.targets.firstOrNull { it.employeeId != owner[line.taskId] }
                ?: fail("sem outra camareira escalada")
        return line to target.employeeId
    }

    /**
     * Pede a avulsa na primeira UH ativa e vaga sem tarefa do primeiro tipo na data; o `409` de já existir passa à
     * próxima. Devolve a criada.
     */
    private fun requestOnAVacantRoom(
        ui: CoroutineDispatcher,
        desk: Session,
        form: HousekeepingRequestFormState,
        today: BusinessDate,
        created: MutableList<HousekeepingTask>,
    ): HousekeepingTask {
        val statuses = runBlocking { desk.core.rooms.statuses() }
        val vacant = statuses.filter { it.active && it.occupancy == Occupancy.VACANT }.map { it.roomId.toString() }
        runBlocking(ui) { form.open(today) }
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !form.loading }
        val type = runBlocking(ui) { form.types.firstOrNull() } ?: fail("nenhum tipo de limpeza ativo: rode o seed")
        val taken =
            allTasks(desk, today).filter { it.cleaningTypeId == type.id }.mapNotNull { it.roomId }.toSet()
        val rooms = runBlocking(ui) { form.rooms.map { it.id } }.filter { it in vacant && it !in taken }
        if (rooms.isEmpty()) {
            fail(
                "nenhuma UH vaga sem avulsa do tipo em ${today.toApi()}: recrie o ambiente e rode o seed",
            )
        }
        for (room in rooms) {
            runBlocking(ui) {
                if (!form.visible) form.open(today)
                form.chooseType(type.id)
                form.chooseRoom(room)
                form.submit()
            }
            awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !form.sending && !form.loading }
            created.lastOrNull()?.let { return it }
            val error = runBlocking(ui) { form.error }
            // O 409 de já existir (outra execução pediu nesta UH): a próxima UH.
            if (error == null || error == HousekeepingText.UNKNOWN_OUTCOME) fail("a avulsa não confirmou: $error")
        }
        fail("todas as UHs vagas recusaram a avulsa em ${today.toApi()}: recrie o ambiente e rode o seed")
    }

    private fun allTasks(
        session: Session,
        date: BusinessDate,
    ): List<HousekeepingTask> =
        runBlocking {
            val all = mutableListOf<HousekeepingTask>()
            var cursor: String? = null
            do {
                val page = session.core.housekeeping.tasksOf(date, cursor, LIVE_PAGE)
                all += page.items
                cursor = page.nextCursor
            } while (cursor != null)
            all
        }

    /** Espera a primeira leitura e carrega todas as páginas; sem erro. */
    private fun loadAll(
        ui: CoroutineDispatcher,
        state: HousekeepingTasksState,
    ): List<TaskLine> {
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { state.tasks != null && !state.loading }
        while (runBlocking(ui) { state.hasMore }) {
            runBlocking(ui) { state.loadMore() }
            awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !state.loading }
        }
        assertNull(runBlocking(ui) { state.error }, "a leitura da lista falhou")
        return runBlocking(ui) { assertNotNull(state.tasks) }
    }

    private fun awaitPlan(
        ui: CoroutineDispatcher,
        plan: HousekeepingPlanState,
    ) {
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { plan.view != null && !plan.loading }
        assertNull(runBlocking(ui) { plan.error }, "a leitura do plano falhou")
    }

    private fun awaitWrite(
        ui: CoroutineDispatcher,
        plan: HousekeepingPlanState,
    ) {
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !plan.writing && !plan.loading }
        val notice = runBlocking(ui) { plan.notice }
        if (notice != null && notice != HousekeepingText.STALE_PLAN) fail("a escrita do plano foi recusada: $notice")
    }

    /** O Gerente (`ZENY_LIVE_MANAGER_*`), se definido; senão a Recepcionista, em outra sessão. */
    private fun withOtherSession(block: (Session) -> Unit) =
        if (System.getenv("ZENY_LIVE_MANAGER_LOGIN").isNullOrEmpty()) {
            withDesk(block)
        } else {
            withSession("o Gerente", "ZENY_LIVE_MANAGER", block = block)
        }

    /** A Recepcionista: `ZENY_LIVE_RECEPTIONIST_*`, se definido, ou `ZENY_LIVE_VIEWER_*`. */
    private fun withDesk(block: (Session) -> Unit) {
        val prefix =
            if (System
                    .getenv(
                        "ZENY_LIVE_RECEPTIONIST_LOGIN",
                    ).isNullOrEmpty()
            ) {
                "ZENY_LIVE_VIEWER"
            } else {
                "ZENY_LIVE_RECEPTIONIST"
            }
        val passwords =
            listOf(
                "${prefix}_NEW_PASSWORD",
                "${prefix}_PASSWORD",
            ).mapNotNull { System.getenv(it)?.takeIf(String::isNotEmpty) }
        if (passwords.isEmpty()) fail("defina ${prefix}_PASSWORD para a verificação real")
        withSession("a Recepcionista", prefix, passwords, block)
    }

    /** Entra pelo `CoreConnection` real com as credenciais do [prefix]; a sessão tem de seguir ativa no fim. */
    private fun withSession(
        role: String,
        prefix: String,
        passwords: List<String>? = null,
        block: (Session) -> Unit,
    ) {
        val login = env("${prefix}_LOGIN")
        var session: Session? = null
        for (password in passwords ?: listOf(env("${prefix}_PASSWORD"))) {
            val core = ZenyCore(url, MemorySettings())
            val candidate = CoreConnection(core)
            if (runCatching { runBlocking { candidate.login(login, password) } }.isSuccess &&
                candidate.state.value is SessionState.Active
            ) {
                session = Session(role, core, candidate, runBlocking { candidate.me() }.permissions)
                break
            }
            candidate.close()
        }
        val active = session ?: fail("o login de $role ($prefix) foi recusado")
        try {
            block(active)
            assertIs<SessionState.Active>(active.connection.state.value, "a sessão de $role caiu")
        } finally {
            runCatching { runBlocking { active.connection.logout() } }
            active.connection.close()
        }
    }

    private fun withUi(block: (CoroutineDispatcher, CoroutineScope) -> Unit) =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
            val scope = CoroutineScope(SupervisorJob() + ui)
            try {
                block(ui, scope)
            } finally {
                scope.cancel()
            }
        }

    private fun awaitOn(
        ui: CoroutineDispatcher,
        timeoutMillis: Long,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(timeoutMillis) { while (!withContext(ui) { condition() }) delay(POLL_MILLIS) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
