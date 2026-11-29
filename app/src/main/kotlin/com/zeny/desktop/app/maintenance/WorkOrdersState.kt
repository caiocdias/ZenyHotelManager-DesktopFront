package com.zeny.desktop.app.maintenance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.guests.GuestFileTools
import com.zeny.desktop.app.housekeeping.RequestOption
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.WorkOrderFilter
import com.zeny.desktop.core.facade.WorkOrderPriority
import com.zeny.desktop.core.facade.WorkOrderStatus
import com.zeny.desktop.core.facade.WorkOrderVersion
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.sdk.model.WorkOrderResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val READ = "maintenance.workorders.read"
private const val REQUEST = "maintenance.workorders.request"
private const val ROOMS_READ = "rooms.status.read"
private const val AREAS_READ = "rooms.registry.read"
private const val EMPLOYEES_READ = "staff.employees.read"
private const val PAGE_LIMIT = 50

/** Uma ordem da lista, como a tela a mostra. Sem texto livre; o nome do responsável fica fora do `toString`. */
data class WorkOrderLine(
    val id: String,
    val number: String,
    val status: String,
    val statusLabel: String,
    val categoryLabel: String,
    val priorityLabel: String,
    val originLabel: String,
    val location: String,
    val assignee: String,
) {
    override fun toString(): String = "WorkOrderLine(id=$id, number=$number, status=$status)"
}

/**
 * A lista da área "Manutenção" (com `maintenance.workorders.read`): as ordens na ordem do servidor, os filtros por
 * situação, UH, área, prioridade e responsável (cada troca refaz a leitura), "Carregar mais" pelo cursor e "Atualizar".
 * Cada leitura é uma geração: a resposta de uma superada é descartada. As leituras de apoio (UHs, áreas, colaboradores
 * e o fuso do hotel) correm à parte, cada uma com a sua permissão; sem a permissão, ou com `403`, o filtro some e o
 * rótulo vira "—", e o resto da área funciona. [form] (a abertura) existe com `maintenance.workorders.request`;
 * [detail] é a ordem aberta. As mutações correm no escopo da UI; [close] cancela o que voa.
 */
@Suppress("TooManyFunctions") // uma ação por controle da lista
class WorkOrdersState(
    private val source: MaintenanceSource,
    scope: CoroutineScope,
    private val permissions: Set<String>,
    private val authors: AuthorNames,
    private val files: GuestFileTools? = null,
    private val approve: ApproveWorkOrder,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var generation = 0
    private var listJob: Job? = null
    private var pager: CursorPager<WorkOrderResponse>? = null
    private var shown by mutableStateOf<List<WorkOrderResponse>?>(null)
    private var closed = false

    val labels = WorkOrderLabels()

    /** A abertura de uma OS; nula sem `maintenance.workorders.request`. */
    val form: WorkOrderOpenFormState? =
        if (REQUEST in permissions) {
            WorkOrderOpenFormState(source, ownScope, permissions, labels, ::add, ::refresh)
        } else {
            null
        }

    var statusFilter by mutableStateOf<WorkOrderStatus?>(null)
        private set
    var roomFilter by mutableStateOf<String?>(null)
        private set
    var areaFilter by mutableStateOf<String?>(null)
        private set
    var priorityFilter by mutableStateOf<WorkOrderPriority?>(null)
        private set
    var assigneeFilter by mutableStateOf<String?>(null)
        private set

    var hasMore by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<ApiError?>(null)
        private set

    /** A ordem aberta, com o detalhe; nula sem nenhuma aberta. */
    var detail by mutableStateOf<WorkOrderDetailState?>(null)
        private set

    /** As ordens carregadas; nula até a primeira página chegar. */
    val items: List<WorkOrderLine>?
        get() = shown?.map(::lineOf)

    val empty: Boolean
        get() = shown?.isEmpty() == true && !loading && error == null

    val roomOptions: List<RequestOption> get() = labels.roomOptions
    val areaOptions: List<RequestOption> get() = labels.areaOptions
    val employeeOptions: List<RequestOption> get() = labels.employeeOptions

    init {
        loadSupport()
        read(keep = false)
    }

    fun setStatus(value: WorkOrderStatus?) {
        statusFilter = value
        read(keep = false)
    }

    /** A UH do filtro; a área escolhida sai. */
    fun setRoom(id: String?) {
        roomFilter = id
        if (id != null) areaFilter = null
        read(keep = false)
    }

    /** A área do filtro; a UH escolhida sai. */
    fun setArea(id: String?) {
        areaFilter = id
        if (id != null) roomFilter = null
        read(keep = false)
    }

    fun setPriority(value: WorkOrderPriority?) {
        priorityFilter = value
        read(keep = false)
    }

    fun setAssignee(id: String?) {
        assigneeFilter = id
        read(keep = false)
    }

    /** "Atualizar": relê a primeira página; a lista fica à vista até a nova chegar. */
    fun refresh() = read(keep = true)

    fun retry() = refresh()

    /** A próxima página; uma por vez. */
    fun loadMore() {
        val current = pager ?: return
        if (closed || loading || !current.hasMore) return
        val mine = generation
        loading = true
        ownScope.launch {
            try {
                val next = current.next()
                currentCoroutineContext().ensureActive()
                if (mine != generation) return@launch
                val known = shown.orEmpty().map { it.id }.toSet()
                shown = shown.orEmpty() + next.filter { it.id !in known }
                hasMore = current.hasMore
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) error = e as? ApiError ?: ApiError.Network(e)
            } finally {
                if (mine == generation) loading = false
            }
        }
    }

    /** A ordem que a sessão acabou de abrir entra no topo, se ainda não estiver lá. */
    fun add(version: WorkOrderVersion) {
        val order = version.order
        if (closed || shown?.any { it.id == order.id } == true) return
        shown = listOf(order) + shown.orEmpty()
    }

    /** Abre a ordem [id] da lista e a lê por id. */
    fun open(id: String) {
        if (closed) return
        detail?.close()
        detail = WorkOrderDetailState(source, ownScope, permissions, id, labels, authors, approve, files, ::replace)
    }

    fun closeDetail() {
        detail?.close()
        detail = null
    }

    fun close() {
        closed = true
        form?.close()
        detail?.close()
        jobs.cancel()
    }

    override fun toString(): String = "WorkOrdersState(items=${shown?.size}, loading=$loading, error=${error != null})"

    private fun replace(version: WorkOrderVersion) {
        shown = shown?.map { if (it.id == version.order.id) version.order else it }
    }

    private fun lineOf(order: WorkOrderResponse) =
        WorkOrderLine(
            id = order.id.toString(),
            number = order.number,
            status = order.status,
            statusLabel = MaintenanceText.status(order.status),
            categoryLabel = MaintenanceText.category(order.category),
            priorityLabel = MaintenanceText.priority(order.priority),
            originLabel = MaintenanceText.origin(order.origin),
            location = labels.location(order),
            assignee = labels.assignee(order),
        )

    private fun filter() = WorkOrderFilter(statusFilter, roomFilter, areaFilter, priorityFilter, assigneeFilter)

    /** Uma geração nova: a primeira página; sem [keep], a lista some na hora. */
    private fun read(keep: Boolean) {
        if (closed || READ !in permissions) return
        listJob?.cancel()
        val mine = ++generation
        val current = filter()
        pager = null
        hasMore = false
        loading = true
        error = null
        if (!keep) shown = null
        listJob =
            ownScope.launch {
                try {
                    val next = CursorPager(PAGE_LIMIT) { cursor, limit -> source.page(current, cursor, limit) }
                    val first = next.next()
                    currentCoroutineContext().ensureActive()
                    if (mine != generation) return@launch
                    pager = next
                    shown = first
                    hasMore = next.hasMore
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    if (mine == generation) error = e as? ApiError ?: ApiError.Network(e)
                } finally {
                    if (mine == generation) loading = false
                }
            }
    }

    /** Cada leitura de apoio pela sua permissão e sozinha: a falha de uma deixa só o rótulo "—". */
    private fun loadSupport() {
        ownScope.launch { optional { source.businessDay() }?.let { labels.zone = it.zone } }
        if (ROOMS_READ in permissions) ownScope.launch { labels.roomNumbers = optional { source.roomNumbers() } }
        if (AREAS_READ in permissions) ownScope.launch { labels.areas = optional { source.areas() } }
        if (EMPLOYEES_READ in permissions) ownScope.launch { labels.employees = optional { source.employees() } }
    }

    private suspend fun <T> optional(read: suspend () -> T): T? =
        try {
            read()
        } catch (
            // Sem o nome (ou o fuso), a tela mostra o rótulo genérico e esconde o filtro.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }
}
