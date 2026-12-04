package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AssignmentPlan
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.facade.PlanChange
import com.zeny.desktop.core.facade.notAssignableTaskIds
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val TASKS_READ = "housekeeping.tasks.read"
private const val MANAGE = "housekeeping.assignments.manage"
private const val SCHEDULE_READ = "staff.schedule.read"
private const val EMPLOYEES_READ = "staff.employees.read"
private const val CONFIG_READ = "housekeeping.config.read"
private const val REGISTRY_READ = "rooms.registry.read"
private const val STATUS_READ = "rooms.status.read"
private const val TOPIC = "housekeeping"
private const val TASK_EVENT = "housekeeping.task"
private const val PLAN_EVENT = "housekeeping.assignment-plan"
private const val PAGE_LIMIT = 200
private const val NOT_FOUND = 404
private const val PRECONDITION_REQUIRED = 428
private const val NOT_SCHEDULED = "ASSIGNMENT_EMPLOYEE_NOT_SCHEDULED"

/** O que uma leitura do plano da data trouxe; vale inteiro, na geração em que começou. */
private class PlanRead(
    val plan: AssignmentPlan?,
    val listed: List<HousekeepingTask>,
    val carried: Map<String, HousekeepingTask>,
    val gone: Set<String>,
    val housekeepers: List<Housekeeper>?,
)

/**
 * A aba "Plano do dia" da Governança, na data da aba "Tarefas" ([dateOf]): o plano da data com as camareiras da
 * escala, "Sem camareira" e "Fora do plano" ([view]), a sugestão ([suggest]), os ajustes (mover pelo seletor —
 * [startMove] e [moveTo] —, retirar e incluir) e a publicação ([publish]). Só com `housekeeping.assignments.manage`
 * **e** `housekeeping.tasks.read` nas [permissions] ([offered]) ela lê, assina o tópico `housekeeping` e escreve.
 *
 * Cada leitura (o plano, todas as páginas das tarefas da data, por id as do plano que não vieram — as de outra data,
 * "De dd/MM"; o `404` vira "Tarefa indisponível" — e as camareiras da escala) é uma geração, e a resposta de uma
 * geração superada é descartada; [sync] relê quando a data da aba mudou, e nenhuma escrita sai para a data anterior
 * (a virada do dia vista pela aba "Tarefas": relê a data nova e avisa, [notice]). As camareiras exigem
 * `staff.schedule.read` e `staff.employees.read` (a chave do setor); sem elas, [scheduleNotice] e o seletor sem
 * camareiras.
 *
 * Toda escrita leva o `If-Match` da versão lida (a sugestão, só com o plano existente), uma por vez ([writing]); o
 * plano depois dela vem da resposta (a publicação relê as tarefas). O `412`, e o `428` da sugestão que outra sessão
 * precedeu, releem e avisam ([notice]) sem repetir; `ASSIGNMENT_EMPLOYEE_NOT_SCHEDULED` do seletor fica nele
 * ([targetError]); `ASSIGNMENT_TASK_NOT_ASSIGNABLE` com os ids marca as tarefas (sem nenhuma à vista, vai para
 * [notice]); o resto vai para [notice].
 * `housekeeping.assignment-plan`, `housekeeping.task`, o `reset` e o primeiro `ready` releem só com a aba à vista
 * ([setVisible]) e uma vez por rajada (o evento que chega com uma releitura em voo vira uma releitura a mais no fim);
 * a escala da data é guardada e relida só na troca de data e em "Atualizar". Um plano mais velho que
 * o mostrado da mesma data não o substitui. As mutações correm no escopo da UI; [close] cancela tudo.
 */
@Suppress("TooManyFunctions") // as ações da tela e um passo por regra das leituras e escritas
class HousekeepingPlanState(
    private val source: HousekeepingTasksSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val dateOf: () -> BusinessDate?,
) {
    /** A aba existe: gerencia o plano e lê as tarefas. */
    val offered = MANAGE in permissions && TASKS_READ in permissions
    private val readsSchedule = SCHEDULE_READ in permissions && EMPLOYEES_READ in permissions
    private val readsTypes = CONFIG_READ in permissions
    private val readsAreas = REGISTRY_READ in permissions
    private val readsRooms = STATUS_READ in permissions
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var generation = 0
    private var loadJob: Job? = null
    private var loadedDate: BusinessDate? = null
    private var read: PlanRead? = null
    private var refused: Map<String, String> = emptyMap()
    private var typeNames: Map<String, String>? = null
    private var areaNames: Map<String, String>? = null
    private var roomNumbers: Map<String, String>? = null
    private var closed = false

    /** A aba "Plano do dia" está à vista; fechada, os eventos só marcam o plano como velho ([stale]). */
    private var visible = true
    private var stale = false

    /** Um evento chegou com uma releitura em voo: relê uma vez quando ela acabar. */
    private var pending = false

    /** As camareiras escaladas por data: relidas na troca de data e em "Atualizar", não a cada evento. */
    private var housekeepersByDate: Pair<BusinessDate, List<Housekeeper>?>? = null

    /** O aviso de quem não lê a escala ou a chave do setor; nulo com as duas. */
    val scheduleNotice: String? = HousekeepingText.NO_SCHEDULE.takeIf { !readsSchedule }

    /** O plano da data; nulo até a primeira leitura da data chegar. */
    var view by mutableStateOf<PlanView?>(null)
        private set

    var loading by mutableStateOf(false)
        private set

    /** A falha da leitura, com "Tentar de novo". */
    var error by mutableStateOf<ApiError?>(null)
        private set

    /** A mensagem do plano: o plano relido, a recusa ou a falha da última escrita. */
    var notice by mutableStateOf<String?>(null)
        private set

    var publication by mutableStateOf<PublicationView?>(null)
        private set

    var writing by mutableStateOf(false)
        private set

    /** A tarefa no seletor de camareira; nula com ele fechado. */
    var moving by mutableStateOf<PlanTaskLine?>(null)
        private set

    /** A recusa da camareira, no seletor. */
    var targetError by mutableStateOf<String?>(null)
        private set

    /** As camareiras escaladas que o seletor oferece, na ordem da escala. */
    var targets by mutableStateOf<List<Housekeeper>>(emptyList())
        private set

    init {
        if (offered) {
            ownScope.launch { listen() }
            sync()
        }
    }

    /** Lê o plano da data da aba "Tarefas" se ela mudou desde a última leitura. */
    fun sync() {
        val day = dateOf() ?: return
        if (day != loadedDate) load(day)
    }

    /** "Atualizar": relê a data da aba (com a escala); o plano fica à vista até o novo chegar. */
    fun refresh() {
        housekeepersByDate = null
        dateOf()?.let(::load)
    }

    /**
     * A aba "Plano do dia" à vista ou não. Fechada, os eventos não releem: marcam o plano como velho, e ao voltar à
     * aba há uma releitura só.
     */
    fun setVisible(shown: Boolean) {
        visible = shown
        if (shown && stale) {
            stale = false
            reloadOnEvent()
        }
    }

    /** Refaz o rascunho para todas as escaladas; com o plano existente, com a versão dele. */
    fun suggest() {
        if (view == null) return
        write { day, plan -> source.suggest(day, plan?.version) }
    }

    /** Abre o seletor de camareira para a tarefa [taskId] do plano (a indisponível não se move). */
    fun startMove(taskId: String) {
        if (closed || writing) return
        moving = view?.lines?.firstOrNull { it.taskId == taskId && !it.unavailable } ?: return
        targetError = null
    }

    fun cancelMove() {
        moving = null
        targetError = null
    }

    /** Leva a tarefa do seletor ao fim das tarefas de [employeeId] (nulo: ao fim de "Sem camareira"). */
    fun moveTo(employeeId: String?) {
        val taskId = moving?.taskId ?: return
        change { plan -> PlanChange.Move(taskId, employeeId, endOf(plan, employeeId, taskId)) }
    }

    /** Tira a tarefa [taskId] do plano. */
    fun remove(taskId: String) {
        change { PlanChange.Remove(taskId) }
    }

    /** Põe no plano, ao fim de "Sem camareira", a tarefa [taskId] de "Fora do plano". */
    fun include(taskId: String) {
        change { plan -> PlanChange.Move(taskId, null, endOf(plan, null, taskId)) }
    }

    /** Publica o plano com a versão lida; a publicação aparece em [publication] e as tarefas são relidas. */
    fun publish() {
        val day = loadedDate
        val plan = read?.plan
        if (day == null || plan == null || start() == null) return
        ownScope.launch {
            try {
                val published = source.publish(day, plan.version)
                currentCoroutineContext().ensureActive()
                if (day != loadedDate) return@launch
                publication = publicationViewOf(published, read?.housekeepers)
                applyWritten(plan.copy(status = published.status, version = published.version), null)
                load(day)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (day == loadedDate) refuse(day, e)
            } finally {
                writing = false
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String =
        "HousekeepingPlanState(date=${loadedDate?.toApi()}, view=$view, loading=$loading, writing=$writing, " +
            "error=${error != null}, notice=${notice != null})"

    /**
     * A data da aba "Tarefas" mudou desde a leitura (a virada do dia, por exemplo, antes de a tela trocar o plano): o
     * plano da data nova é lido e avisado, e a escrita não sai.
     */
    private fun dateMoved(): Boolean {
        if (dateOf() == loadedDate) return false
        sync()
        notice = HousekeepingText.STALE_PLAN
        return true
    }

    /** Um ajuste do plano mostrado: só a mudança, com a versão dele. */
    private fun change(changeOf: (AssignmentPlan) -> PlanChange) {
        if (read?.plan == null) return
        write { day, plan -> source.adjust(day, checkNotNull(plan).version, changeOf(plan)) }
    }

    /** A posição ao fim das tarefas de [employeeId] (nulo: de "Sem camareira"), sem contar a própria [taskId]. */
    private fun endOf(
        plan: AssignmentPlan,
        employeeId: String?,
        taskId: String,
    ): Int {
        val others =
            if (employeeId == null) {
                plan.unassigned.count { it != taskId }
            } else {
                plan.items.count { it.employeeId == employeeId && it.taskId != taskId }
            }
        return others + 1
    }

    /**
     * Começa uma escrita: uma por vez, com a aba oferecida e na data da aba "Tarefas" ([dateMoved]); limpa a mensagem
     * e as marcas da anterior.
     */
    private fun start(): Unit? {
        val idle = !closed && offered && !writing
        if (!idle || dateMoved()) return null
        writing = true
        notice = null
        targetError = null
        publication = null
        if (refused.isNotEmpty()) {
            refused = emptyMap()
            show()
        }
        return Unit
    }

    /** A sugestão ou o ajuste: o plano da resposta, com as tarefas de outra data que ele trouxer lidas por id. */
    private fun write(call: suspend (BusinessDate, AssignmentPlan?) -> AssignmentPlan) {
        val day = loadedDate ?: return
        val plan = read?.plan
        start() ?: return
        ownScope.launch {
            try {
                val next = call(day, plan)
                val current = read
                // A escrita valeu: a falha ao ler as tarefas de outra data não a desfaz; a leitura inteira as relê.
                val extra =
                    optional {
                        carriedOf(next, current?.listed.orEmpty(), current?.carried.orEmpty(), current?.gone.orEmpty())
                    }
                currentCoroutineContext().ensureActive()
                if (day != loadedDate) return@launch
                moving = null
                applyWritten(next, extra)
                if (extra == null) load(day)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (day == loadedDate) refuse(day, e)
            } finally {
                writing = false
            }
        }
    }

    /**
     * O plano que uma escrita devolveu, se não for mais velho que o mostrado (uma releitura do tópico pode ter
     * chegado antes), com as tarefas de outra data que ele trouxe ([extra]; nulo: as mesmas).
     */
    private fun applyWritten(
        plan: AssignmentPlan,
        extra: Pair<Map<String, HousekeepingTask>, Set<String>>?,
    ) {
        val current = read ?: return
        if (current.plan != null && plan.version < current.plan.version) return
        val (carried, gone) = extra ?: (current.carried to current.gone)
        read = PlanRead(plan, current.listed, carried, gone, current.housekeepers)
        show()
    }

    /** A recusa de uma escrita: o plano velho relê e avisa; as outras ficam no seletor, na tarefa ou na mensagem. */
    private fun refuse(
        day: BusinessDate,
        e: Exception,
    ) {
        val error = e as? ApiError ?: ApiError.Network(e)
        val ids = notAssignableTaskIds(error)
        when {
            error.isStale() -> {
                notice = HousekeepingText.STALE_PLAN
                moving = null
                load(day)
            }

            moving != null && (error as? ApiError.Problem)?.code == NOT_SCHEDULED -> {
                targetError = error.userMessage
            }

            ids.isNotEmpty() -> {
                refused = ids.associateWith { error.userMessage }
                show()
                // Nenhuma linha à vista com esses ids: a recusa vai à mensagem do plano, para não sumir.
                val shown = view
                val visible = if (shown == null) emptySet() else (shown.lines + shown.outside).map { it.taskId }.toSet()
                if (ids.none { it in visible }) notice = error.userMessage
            }

            else -> {
                notice = error.userMessage
            }
        }
    }

    /** Uma geração nova para [day]; outra data some na hora, a mesma fica à vista até a nova chegar. */
    private fun load(day: BusinessDate) {
        if (closed || !offered) return
        loadJob?.cancel()
        val mine = ++generation
        loading = true
        error = null
        if (day != loadedDate) {
            loadedDate = day
            read = null
            view = null
            moving = null
            refused = emptyMap()
            notice = null
            publication = null
            targets = emptyList()
        }
        loadJob =
            ownScope.launch {
                try {
                    val next = readOf(day)
                    currentCoroutineContext().ensureActive()
                    if (mine != generation) return@launch
                    read = newest(read, next)
                    targets = next.housekeepers.orEmpty()
                    show()
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    if (mine == generation) error = e as? ApiError ?: ApiError.Network(e)
                } finally {
                    if (mine == generation) {
                        loading = false
                        if (pending) {
                            // Dentro do próprio job, que ainda está ativo: relê direto (ou marca, com a aba fechada).
                            pending = false
                            if (visible) dateOf()?.let(::load) else stale = true
                        }
                    }
                }
            }
    }

    /**
     * A releitura pedida por um evento (ou pelo `reset` e o primeiro `ready`): com a aba fechada, só marca o plano
     * como velho; com uma releitura em voo, junta-se a ela (uma releitura a mais no fim, por rajada); senão, relê.
     */
    private fun reloadOnEvent() {
        when {
            !visible -> stale = true
            loadJob?.isActive == true -> pending = true
            else -> dateOf()?.let(::load)
        }
    }

    private suspend fun readOf(day: BusinessDate): PlanRead {
        loadNames()
        val plan = source.plan(day)
        val pager = CursorPager(PAGE_LIMIT) { cursor, limit -> source.tasksOf(day, cursor, limit) }
        val listed = mutableListOf<HousekeepingTask>()
        while (pager.hasMore) listed += pager.next()
        val (carried, gone) = carriedOf(plan, listed, emptyMap(), emptySet())
        val cached = housekeepersByDate?.takeIf { it.first == day }
        val housekeepers =
            if (cached != null) {
                cached.second
            } else {
                (if (readsSchedule) optional { source.scheduledHousekeepers(day) } else null)
                    .also { if (it != null) housekeepersByDate = day to it }
            }
        return PlanRead(plan, listed, carried, gone, housekeepers)
    }

    /**
     * As tarefas do [plan] que não estão em [listed], nem em [known], nem já sumidas ([knownGone]), lidas por id; o
     * `404` vai para as sumidas. Volta as conhecidas mais as lidas, e as sumidas.
     */
    private suspend fun carriedOf(
        plan: AssignmentPlan?,
        listed: List<HousekeepingTask>,
        known: Map<String, HousekeepingTask>,
        knownGone: Set<String>,
    ): Pair<Map<String, HousekeepingTask>, Set<String>> {
        val ids = plan?.let { it.items.map { item -> item.taskId } + it.unassigned }.orEmpty()
        val inList = listed.map { it.id }.toSet()
        val carried = known.toMutableMap()
        val gone = knownGone.toMutableSet()
        for (id in ids.filter { it !in inList && it !in known && it !in knownGone }) {
            try {
                carried[id] = source.task(id)
            } catch (e: ApiError.Problem) {
                if (e.status != NOT_FOUND) throw e
                gone += id
            }
        }
        return carried to gone
    }

    private fun show() {
        val current = read ?: return
        val day = loadedDate ?: return
        val inputs =
            PlanInputs(day, current.plan, current.listed, current.carried, current.gone, current.housekeepers, refused)
        view = planViewOf(inputs, labels)
        moving = moving?.let { open -> view?.lines?.firstOrNull { it.taskId == open.taskId } }
    }

    private val labels =
        object : TaskLabels {
            override fun location(task: HousekeepingTask): String =
                task.roomId?.let { HousekeepingText.room(roomNumbers?.get(it)) }
                    ?: task.areaId?.let { areaNames?.get(it) }
                    ?: HousekeepingText.AREA

            override fun cleaningType(task: HousekeepingTask): String =
                typeNames?.get(task.cleaningTypeId) ?: HousekeepingText.CLEANING_TYPE
        }

    /** Os nomes que as [permissions] deixam ler e que ainda faltam; a falha de um deixa o rótulo genérico. */
    private suspend fun loadNames() {
        if (readsTypes && typeNames == null) {
            typeNames = optional { source.cleaningTypes().associate { it.id to it.name } }
        }
        if (readsAreas && areaNames == null) areaNames = optional { source.areas().associate { it.id to it.name } }
        if (readsRooms && roomNumbers == null) roomNumbers = optional { source.roomNumbers() }
    }

    private suspend fun <T> optional(read: suspend () -> T): T? =
        try {
            read()
        } catch (
            // Sem a leitura, o rótulo genérico (ou o seletor vazio); a próxima recarga tenta de novo.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }

    private suspend fun listen() {
        var readySeen = false
        try {
            source.events(setOf(TOPIC)).collect { event ->
                if (closed) return@collect
                when (event) {
                    RealtimeEvent.Ready -> if (!readySeen) reloadOnEvent()
                    RealtimeEvent.Reset -> reloadOnEvent()
                    is RealtimeEvent.Message -> if (event.topic == TOPIC && event.type in PLAN_TYPES) reloadOnEvent()
                }
                if (event == RealtimeEvent.Ready) readySeen = true
            }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            // O fim da assinatura só tira o acompanhamento ao vivo; a aba segue com "Atualizar".
            currentCoroutineContext().ensureActive()
        }
    }
}

private val PLAN_TYPES = setOf(TASK_EVENT, PLAN_EVENT)

/**
 * A leitura [next] substitui a [current] da mesma data, menos o plano dela quando o mostrado é mais novo (uma escrita
 * que chegou antes da leitura que começou antes dela): fica o mostrado, com as tarefas das duas.
 */
private fun newest(
    current: PlanRead?,
    next: PlanRead,
): PlanRead {
    val shown = current?.plan
    val read = next.plan
    return if (shown == null || (read != null && read.version >= shown.version)) {
        next
    } else {
        PlanRead(shown, next.listed, current.carried + next.carried, current.gone + next.gone, next.housekeepers)
    }
}

/** O `412`, e o `428` com corpo (`Problem`) ou sem (`Unexpected`): a versão lida não serve, relê. */
private fun ApiError.isStale(): Boolean =
    this is ApiError.PreconditionFailed ||
        (this is ApiError.Problem && status == PRECONDITION_REQUIRED) ||
        (this is ApiError.Unexpected && status == PRECONDITION_REQUIRED)
