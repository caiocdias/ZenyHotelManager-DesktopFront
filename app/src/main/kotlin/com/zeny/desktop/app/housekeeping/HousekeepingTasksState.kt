package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.checklists.PhotoPort
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val TASKS_READ = "housekeeping.tasks.read"
private const val CONFIG_READ = "housekeeping.config.read"
private const val REGISTRY_READ = "rooms.registry.read"
private const val STATUS_READ = "rooms.status.read"
private const val SCHEDULE_READ = "staff.schedule.read"
private const val TOPIC = "housekeeping"
private const val TASK_EVENT = "housekeeping.task"
private const val PLAN_EVENT = "housekeeping.assignment-plan"
private const val PAGE_LIMIT = 50
private const val REJECTED = "REJECTED"

/**
 * Uma tarefa na lista, com a [version] conhecida (nula na linha vinda da lista: desconhecida) e os textos da linha:
 * local, situação, tipo de limpeza, camareira, prioridade, créditos e "Chegada prevista" ([arrival], nulo sem ela). O
 * local e a camareira ficam fora do `toString`.
 */
data class TaskLine(
    val id: String,
    val version: Long?,
    val location: String,
    val status: String,
    val cleaningType: String,
    val housekeeper: String,
    val priority: String,
    val credits: String,
    val arrival: String?,
) {
    override fun toString(): String = "TaskLine(id=$id, version=$version, status=$status)"
}

/** A tarefa aberta: o local ([title]), as linhas do detalhe e as observações. Só o id no `toString`. */
data class TaskDetailView(
    val id: String,
    val title: String,
    val lines: List<String>,
    val notes: String?,
) {
    override fun toString(): String = "TaskDetailView(id=$id, lines=${lines.size})"
}

/**
 * A aba "Tarefas" da Governança: as tarefas de uma data na ordem do servidor (sem reordenar; "Carregar mais" pelo
 * cursor), com a tarefa aberta ([open]) no detalhe. Nasce na data operacional ([today]); "Dia anterior" ([previous]),
 * "Próximo dia" ([next]) e o campo ([setDate], dd/mm/aaaa) trocam a data e releem, e a data ilegível fica no campo, sem
 * ir à rede. Cada recarga da lista é uma geração: a resposta de uma geração superada (data antiga, recarga
 * sobreposta) é descartada, e uma leitura por id iniciada antes da geração corrente também.
 *
 * Só com `housekeeping.tasks.read` nas [permissions] ela lê e assina o tópico `housekeeping`:
 * - `housekeeping.task` relê a tarefa por id e a aplica na linha (e no detalhe aberto) se a versão for maior que a
 *   conhecida (a linha da lista tem versão nula: aplica); a tarefa de outra data é ignorada, e a da data fora da lista
 *   entra pela recarga ([refresh]), que preserva a ordem do servidor; a falha da releitura só perde a atualização
 *   ("Atualizar" relê);
 * - a tarefa de data mais nova que a mostrada e que a data operacional avisa a casca ([onNewerBusinessDate]) e relê a
 *   data operacional: sem `endofday.runs.read`, é assim que a virada do dia chega à lista;
 * - `housekeeping.assignment-plan`, o `reset` e o primeiro `ready` recarregam a lista; outro `type` é ignorado.
 *
 * Os nomes vêm com a leitura de cada um, lidos uma vez com sucesso (a falha tenta de novo na próxima recarga): o tipo
 * de limpeza com `housekeeping.config.read` (senão "Tipo de limpeza"), a área com `rooms.registry.read` (senão
 * "Área") e o número da UH com `rooms.status.read` (senão "UH"). A camareira atribuída aparece pelo nome da escala da
 * data (com `staff.schedule.read`, de qualquer setor, relida a cada recarga da lista e descartada com a geração; sem
 * ela, fora da escala ou na falha da leitura, "Camareira"), e a sem camareira, "Sem camareira". Os instantes vão no
 * fuso do hotel (sem ele, "—"). [add] põe na lista, na hora, uma tarefa que a sessão
 * acabou de criar. As mutações correm no escopo da UI; [close] cancela a assinatura e o que voa.
 */
@Suppress("TooManyFunctions", "LongParameterList") // as ações da tela, as releituras e as portas das ações
class HousekeepingTasksState(
    private val source: HousekeepingTasksSource,
    scope: CoroutineScope,
    private val permissions: Set<String>,
    private val onNewerBusinessDate: () -> Unit = {},
    private val executionSource: HousekeepingExecutionSource? = null,
    private val photos: PhotoPort? = null,
    private val openInspections: OpenInspections = OpenInspections(),
) {
    private val reads = TASKS_READ in permissions
    private val readsTypes = CONFIG_READ in permissions
    private val readsAreas = REGISTRY_READ in permissions
    private val readsRooms = STATUS_READ in permissions
    private val readsSchedule = SCHEDULE_READ in permissions
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var generation = 0
    private var listJob: Job? = null
    private var pager: CursorPager<HousekeepingTask>? = null
    private var shown: List<HousekeepingTask> = emptyList()
    private var typeNames: Map<String, String>? = null
    private var areaNames: Map<String, String>? = null
    private var roomNumbers: Map<String, String>? = null
    private var housekeeperNames: Map<String, String> = emptyMap()
    private var zone: ZoneId? = null
    private var closed = false

    /** A data operacional lida por último (por [today] ou pela tarefa de data mais nova). */
    private var operatingDate: BusinessDate? = null

    /** A data de tarefa mais nova que já levou a reler a data operacional: outra tarefa dela não relê de novo. */
    private var probedDate: BusinessDate? = null
    private var followJob: Job? = null

    /** A data mostrada; nula até a data operacional chegar. */
    var date by mutableStateOf<BusinessDate?>(null)
        private set

    /** O campo "Data" como a operadora o vê (dd/mm/aaaa). */
    var dateText by mutableStateOf("")
        private set

    var dateError by mutableStateOf<String?>(null)
        private set

    /** As tarefas carregadas; nula até a primeira página da data chegar. */
    var tasks by mutableStateOf<List<TaskLine>?>(null)
        private set

    var hasMore by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)
        private set

    var error by mutableStateOf<ApiError?>(null)
        private set

    var openId by mutableStateOf<String?>(null)
        private set

    var detail by mutableStateOf<TaskDetailView?>(null)
        private set

    /** As ações da tarefa aberta; nulas até a leitura por id chegar (ou sem a porta da execução). */
    var execution by mutableStateOf<HousekeepingExecutionState?>(null)
        private set

    /** A leitura por id da tarefa aberta falhou: o aviso e "Tentar de novo" ([retryOpen]); as ações ficam fora. */
    var detailError by mutableStateOf<String?>(null)
        private set

    private var openJob: Job? = null

    /** Um evento pediu recarga com outra em voo: recarrega uma vez quando ela acabar. */
    private var pendingReload = false

    /** A leitura da data chegou sem nenhuma tarefa. */
    val empty: Boolean
        get() = tasks?.isEmpty() == true && !loading && error == null

    init {
        if (reads) {
            ownScope.launch { listen() }
            today()
        }
    }

    fun previous() {
        date?.let { show(BusinessDate(it.value.minusDays(1))) }
    }

    fun next() {
        date?.let { show(BusinessDate(it.value.plusDays(1))) }
    }

    /** Volta à data operacional, relida do servidor. */
    fun today() {
        closeDetail()
        read(null, keep = false)
    }

    /** O texto do campo; a data válida relê, a ilegível ou em branco fica no campo, sem ir à rede. */
    fun setDate(text: String) {
        if (closed || !reads) return
        dateText = text
        when (val parsed = DateInput.parse(text)) {
            InputResult.Empty -> dateError = HousekeepingText.NEEDS_DATE
            is InputResult.Invalid -> dateError = parsed.message
            is InputResult.Valid -> show(parsed.value)
        }
    }

    /**
     * Abre a tarefa [taskId] da lista no detalhe. Com a porta da execução, relê a tarefa por id (a versão e as
     * observações) e só então liga as ações; a leitura de um detalhe já fechado ou trocado é descartada.
     */
    fun open(taskId: String) {
        if (closed) return
        val task = shown.firstOrNull { it.id == taskId } ?: return
        closeDetail()
        openId = taskId
        detail = detailOf(task)
        readOpen(taskId)
    }

    /** "Tentar de novo" da leitura por id do detalhe. */
    fun retryOpen() {
        val open = openId ?: return
        if (execution == null) readOpen(open)
    }

    fun closeDetail() {
        openJob?.cancel()
        execution?.close()
        execution = null
        detailError = null
        openId = null
        detail = null
    }

    /**
     * A tarefa escrita pelas ações (ou relida por elas) substitui a linha e o detalhe só com versão maior ou igual à
     * conhecida (a linha sem versão aceita), mantendo as observações e os itens reprovados da última leitura quando
     * a escrita não os traz; a versão dela fica conhecida, e o evento da própria ação, com a mesma versão, não relê.
     */
    fun applyWritten(task: HousekeepingTask) {
        val index = shown.indexOfFirst { it.id == task.id }
        val known = shown.getOrNull(index)
        if (closed || known == null || !isSameOrNewer(task, known)) return
        val merged = mergedOf(task, known)
        shown = shown.toMutableList().also { it[index] = merged }
        publish()
        if (merged.id == openId) execution?.update(merged)
    }

    /** A próxima página da data; uma por vez. */
    fun loadMore() {
        val current = pager ?: return
        if (closed || loading || !current.hasMore) return
        val mine = generation
        loading = true
        ownScope.launch {
            try {
                val items = current.next()
                currentCoroutineContext().ensureActive()
                if (mine != generation) return@launch
                val known = shown.map { it.id }.toSet()
                shown = shown + items.filter { it.id !in known }
                hasMore = current.hasMore
                publish()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) error = apiErrorOf(e)
            } finally {
                if (mine == generation) loading = false
            }
        }
    }

    /**
     * "Atualizar": relê a data mostrada (sem ela, a data operacional) desde a primeira página, até cobrir as tarefas à
     * vista; a lista fica à vista até a nova chegar.
     */
    fun refresh() {
        val shownDate = date
        if (shownDate == null) today() else read(shownDate, keep = true)
    }

    /** "Tentar de novo": como [refresh]. */
    fun retry() = refresh()

    /** A tarefa que a sessão acabou de criar entra no topo da lista, se for da data mostrada e ainda não estiver lá. */
    fun add(task: HousekeepingTask) {
        if (closed || !reads || task.date != date) return
        val index = shown.indexOfFirst { it.id == task.id }
        shown =
            when {
                index < 0 -> listOf(task) + shown
                isNewer(task, shown[index]) -> shown.toMutableList().also { it[index] = task }
                else -> return
            }
        publish()
    }

    fun close() {
        closed = true
        execution?.close()
        jobs.cancel()
    }

    override fun toString(): String =
        "HousekeepingTasksState(date=${date?.toApi()}, tasks=${tasks?.size}, loading=$loading, " +
            "error=${error != null}, openId=$openId)"

    /** A data muda na hora: um segundo "Próximo dia" parte da data do primeiro, e não da que ainda carrega. */
    private fun show(target: BusinessDate) {
        if (closed || !reads) return
        mark(target)
        closeDetail()
        read(target, keep = false)
    }

    private fun mark(day: BusinessDate) {
        date = day
        dateText = DateInput.format(day)
        dateError = null
    }

    /**
     * Uma geração nova: lê a primeira página de [target] (nula: a data operacional). Com [keep], a lista à vista fica
     * até a nova chegar, e as páginas são relidas até cobrir as tarefas que estavam à vista (ou até acabarem); sem ele
     * (outra data), a lista some na hora.
     */
    private fun read(
        target: BusinessDate?,
        keep: Boolean,
    ) {
        if (closed || !reads) return
        listJob?.cancel()
        val mine = ++generation
        val wanted = if (keep) shown.size else 0
        pager = null
        hasMore = false
        loading = true
        error = null
        if (!keep) {
            shown = emptyList()
            tasks = null
        }
        listJob =
            ownScope.launch {
                try {
                    val day = target ?: businessDate(mine)
                    loadNames()
                    val names = if (readsSchedule) optional { source.scheduledNames(day) } else null
                    val next = CursorPager(PAGE_LIMIT) { cursor, limit -> source.tasksOf(day, cursor, limit) }
                    var items = next.next()
                    // Limite de páginas: um servidor que alterna cursores com tarefas repetidas não prende o laço.
                    var pages = 1
                    while (next.hasMore && items.size < wanted && pages < rereadPages(wanted)) {
                        val known = items.map { it.id }.toSet()
                        items = items + next.next().filter { it.id !in known }
                        pages++
                    }
                    currentCoroutineContext().ensureActive()
                    if (mine != generation) return@launch
                    housekeeperNames = names.orEmpty()
                    pager = next
                    shown = withKnownVersions(items)
                    hasMore = next.hasMore
                    publish()
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    if (mine == generation) error = apiErrorOf(e)
                } finally {
                    finish(mine)
                }
            }
    }

    /** O fim da geração [mine]: tira o "carregando" e faz a recarga que um evento pediu durante ela. */
    private fun finish(mine: Int) {
        if (mine != generation) return
        loading = false
        if (pendingReload) {
            pendingReload = false
            refresh()
        }
    }

    /**
     * A recarga pedida por um evento (`housekeeping.assignment-plan`, `reset`, o primeiro `ready`, a tarefa da data
     * fora da lista): com uma recarga em voo, uma só a mais quando ela acabar, sem recomeçar a cada evento.
     */
    private fun reloadOnEvent() {
        if (listJob?.isActive == true) pendingReload = true else refresh()
    }

    /**
     * As linhas relidas (sem versão) ficam com a versão e as observações conhecidas da mesma tarefa: a recarga não
     * desfaz a versão que uma ação ou uma leitura por id guardou (uma versão velha só leva a um `412`, que relê).
     */
    private fun withKnownVersions(items: List<HousekeepingTask>): List<HousekeepingTask> {
        val known = shown.filter { it.version != null }.associateBy { it.id }
        return items.map { item ->
            val previous = known[item.id]
            if (item.version == null && previous != null) item.copy(version = previous.version) else item
        }
    }

    /** As páginas que a releitura lê, no máximo, para cobrir [wanted] tarefas: as que cabem nelas e mais uma. */
    private fun rereadPages(wanted: Int): Int = (wanted + PAGE_LIMIT - 1) / PAGE_LIMIT + 1

    /** A data operacional (e o fuso do hotel), marcada no campo se a geração [mine] ainda for a corrente. */
    private suspend fun businessDate(mine: Int): BusinessDate {
        val day = source.businessDay()
        currentCoroutineContext().ensureActive()
        day.zone?.let { zone = it }
        if (mine == generation) {
            operatingDate = day.date
            mark(day.date)
        }
        return day.date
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
            // Sem o nome, a linha mostra o rótulo genérico; a próxima recarga tenta de novo.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }

    private suspend fun listen() {
        var readySeen = false
        try {
            source.events(setOf(TOPIC)).collect { event ->
                val firstReady = event == RealtimeEvent.Ready && !readySeen
                if (event == RealtimeEvent.Ready) readySeen = true
                onEvent(event, firstReady)
            }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            // O fim da assinatura só tira o acompanhamento ao vivo; a aba segue com "Atualizar".
            currentCoroutineContext().ensureActive()
        }
    }

    private fun onEvent(
        event: RealtimeEvent,
        firstReady: Boolean,
    ) {
        if (closed) return
        when (event) {
            RealtimeEvent.Ready -> if (firstReady) reloadOnEvent()
            RealtimeEvent.Reset -> reloadOnEvent()
            is RealtimeEvent.Message -> if (event.topic == TOPIC) onMessage(event)
        }
    }

    private fun onMessage(event: RealtimeEvent.Message) {
        when (event.type) {
            TASK_EVENT -> reread(event.id)
            PLAN_EVENT -> reloadOnEvent()
        }
    }

    /** Relê a tarefa [taskId]; a resposta vale só na geração em que a leitura começou e na data mostrada. */
    private fun reread(taskId: String) {
        val day = date ?: return
        val mine = generation
        ownScope.launch {
            val task =
                try {
                    source.task(taskId)
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    return@launch
                }
            if (closed) return@launch
            if (task.date.value > day.value) followNewerDate(task.date)
            if (mine != generation || task.date != day) return@launch
            val index = shown.indexOfFirst { it.id == task.id }
            when {
                index < 0 -> {
                    reloadOnEvent()
                }

                isNewer(task, shown[index]) -> {
                    shown = shown.toMutableList().also { it[index] = task }
                    publish()
                    if (task.id == openId) execution?.update(task)
                }
            }
        }
    }

    /** A leitura por id do detalhe [taskId]: aplica a tarefa e cria o estado das ações com ela. */
    private fun readOpen(taskId: String) {
        val port = executionSource ?: return
        detailError = null
        openJob?.cancel()
        openJob =
            ownScope.launch {
                val read =
                    try {
                        source.task(taskId)
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Exception,
                    ) {
                        currentCoroutineContext().ensureActive()
                        if (openId ==
                            taskId
                        ) {
                            detailError = "${HousekeepingText.TASK_READ_FAILED} ${apiErrorOf(e).userMessage}"
                        }
                        return@launch
                    }
                if (closed || openId != taskId) return@launch
                applyWritten(read)
                val current = shown.firstOrNull { it.id == taskId }?.takeIf { it.version != null } ?: read
                execution =
                    HousekeepingExecutionState(
                        port,
                        ownScope,
                        permissions,
                        current,
                        photos,
                        openInspections,
                        ::applyWritten,
                    )
            }
    }

    /**
     * A tarefa de [taskDate], mais nova que a mostrada e que a data operacional: a virada pode ter passado sem aviso
     * (quem não tem `endofday.runs.read` não assina o fechamento). Avisa a casca ([onNewerBusinessDate]) e relê a data
     * operacional; se ela avançou e a lista mostrava a anterior, a lista passa à nova. Uma vez por data de tarefa (a
     * leitura que falha deixa a próxima tentar); a resposta que não passa da data operacional conhecida não muda nada.
     */
    private fun followNewerDate(taskDate: BusinessDate) {
        val known = listOfNotNull(date, operatingDate, probedDate).maxOfOrNull { it.value }
        if (known != null && taskDate.value <= known) return
        probedDate = taskDate
        onNewerBusinessDate()
        followJob?.cancel()
        followJob =
            ownScope.launch {
                val day = optional { source.businessDay() }
                currentCoroutineContext().ensureActive()
                if (closed) return@launch
                // Sem a leitura, a próxima tarefa dessa data tenta de novo.
                if (day == null) probedDate = null
                val current = operatingDate
                if (day == null || (current != null && day.date.value <= current.value)) return@launch
                day.zone?.let { zone = it }
                val following = date == current
                operatingDate = day.date
                if (following) show(day.date)
            }
    }

    private fun publish() {
        tasks = shown.map(::lineOf)
        val open = openId ?: return
        shown.firstOrNull { it.id == open }?.let { detail = detailOf(it) }
    }

    private fun lineOf(task: HousekeepingTask) =
        TaskLine(
            id = task.id,
            version = task.version,
            location = locationOf(task),
            status = HousekeepingText.status(task.status),
            cleaningType = typeOf(task),
            housekeeper = housekeeperOf(task),
            priority = HousekeepingText.priority(task.priority),
            credits = HousekeepingText.credits(task.credits),
            arrival = HousekeepingText.ARRIVAL.takeIf { task.arrivalExpected },
        )

    private fun detailOf(task: HousekeepingTask): TaskDetailView {
        val lines =
            listOfNotNull(
                "Situação: ${HousekeepingText.status(task.status)}",
                "${HousekeepingText.CLEANING_TYPE}: ${typeOf(task)}",
                "Origem: ${HousekeepingText.source(task.source)}",
                HousekeepingText.priority(task.priority),
                HousekeepingText.credits(task.credits),
                HousekeepingText.ARRIVAL.takeIf { task.arrivalExpected },
                housekeeperOf(task),
                task.refusalReason?.let { "Recusa: ${HousekeepingText.refusal(it)}" },
                "Criada em ${HousekeepingText.instant(task.createdAt, zone)}",
                task.startedAt?.let { "Iniciada em ${HousekeepingText.instant(it, zone)}" },
                task.finishedAt?.let { "Terminada em ${HousekeepingText.instant(it, zone)}" },
                task.rejectedItems
                    .takeIf { task.status == REJECTED && it.isNotEmpty() }
                    ?.let { rejectedItemsText(it.size) },
            )
        return TaskDetailView(task.id, locationOf(task), lines, task.notes)
    }

    private fun locationOf(task: HousekeepingTask): String =
        task.roomId?.let { HousekeepingText.room(roomNumbers?.get(it)) }
            ?: task.areaId?.let { areaNames?.get(it) }
            ?: HousekeepingText.AREA

    private fun typeOf(task: HousekeepingTask): String =
        typeNames?.get(task.cleaningTypeId) ?: HousekeepingText.CLEANING_TYPE

    private fun housekeeperOf(task: HousekeepingTask): String =
        task.assignedEmployeeId?.let { housekeeperNames[it] ?: HousekeepingText.HOUSEKEEPER }
            ?: HousekeepingText.NO_HOUSEKEEPER
}

/** A leitura [read] substitui a [known]: a conhecida não tem versão, ou a lida tem uma maior. */
private fun isNewer(
    read: HousekeepingTask,
    known: HousekeepingTask,
): Boolean {
    val knownVersion = known.version
    val readVersion = read.version
    return knownVersion == null || (readVersion != null && readVersion > knownVersion)
}

/** "1 item reprovado" ou "N itens reprovados" (sem as chaves). */
private fun rejectedItemsText(count: Int): String = if (count == 1) "1 item reprovado" else "$count itens reprovados"

/** A escrita [written] vale sobre a [known]: a conhecida não tem versão, ou a escrita tem uma maior ou igual. */
private fun isSameOrNewer(
    written: HousekeepingTask,
    known: HousekeepingTask,
): Boolean {
    val knownVersion = known.version
    val version = written.version
    return knownVersion == null || (version != null && version >= knownVersion)
}

/** A escrita [written] com as observações e os itens reprovados da [known], quando ela não os traz. */
private fun mergedOf(
    written: HousekeepingTask,
    known: HousekeepingTask,
): HousekeepingTask =
    written.copy(
        notes = written.notes ?: known.notes,
        rejectedItems = written.rejectedItems.ifEmpty { known.rejectedItems },
    )

private fun apiErrorOf(e: Exception): ApiError = e as? ApiError ?: ApiError.Network(e)
