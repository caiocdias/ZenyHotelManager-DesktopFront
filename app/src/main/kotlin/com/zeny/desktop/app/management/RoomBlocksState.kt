package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.RoomBlockResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val DEFAULT_PAGE_SIZE = 50
private const val STATUS_ACTIVE = "ACTIVE"
private const val STATUS_RELEASED = "RELEASED"

/** O filtro da lista de bloqueios pela situação; [status] `null` traz todos. */
enum class BlockFilter(
    val label: String,
    val status: String?,
) {
    ACTIVE(GroupsText.FILTER_ACTIVE, STATUS_ACTIVE),
    RELEASED(GroupsText.FILTER_RELEASED, STATUS_RELEASED),
    ALL(GroupsText.FILTER_ALL, null),
}

/** Uma linha da lista: [contracted] são as unidades contratadas (soma das noites) e [pickedUp] as já convertidas. */
data class BlockRow(
    val id: String,
    val code: String,
    val name: String,
    val holder: String,
    val cutoff: LocalDate,
    val statusLabel: String,
    val contracted: Int,
    val pickedUp: Int,
)

/** As unidades de um tipo de UH numa noite do bloqueio. */
data class BlockCell(
    val roomTypeName: String,
    val date: LocalDate,
    val contracted: Int,
    val pickedUp: Int,
    val released: Int,
    val remaining: Int,
    val rate: String,
)

/**
 * O detalhe do bloqueio aberto; [canEdit] só com `reservations.blocks.manage` e num bloqueio ativo, [canPickUp] só com
 * `reservations.blocks.pickup` e num bloqueio ativo.
 */
data class BlockDetail(
    val id: String,
    val code: String,
    val name: String,
    val holder: String,
    val cutoff: LocalDate,
    val statusLabel: String,
    val contracted: Int,
    val pickedUp: Int,
    val cells: List<BlockCell>,
    val canEdit: Boolean,
    val canPickUp: Boolean,
)

/**
 * A aba "Bloqueios" da seção "Grupos": a lista por cursor (do mais novo ao mais antigo) com o filtro Ativos, Liberados
 * ou Todos, o detalhe de um bloqueio (a grade por tipo de UH e noite e a conta master) e, com
 * `reservations.blocks.manage`, o formulário de novo bloqueio e de alteração. A situação desconhecida do servidor tem
 * rótulo genérico; o `403` vira aviso. Depois de gravar, a lista e o detalhe são relidos e [onBlocksChanged] avisa
 * quem mostra o inventário. O detalhe lido e o seu `ETag` ficam para a alteração e para o pick-up.
 */
@Suppress("TooManyFunctions") // lista, detalhe e formulário da mesma aba
class RoomBlocksState(
    private val source: GroupsSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val pageSize: Int = DEFAULT_PAGE_SIZE,
    initialFilter: BlockFilter = BlockFilter.ACTIVE,
    private val onBlocksChanged: () -> Unit = {},
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false
    private var listId = 0
    private var detailId = 0
    private var nextCursor: String? = null
    private var roomTypes: List<RoomTypeResponse> = emptyList()
    private var typesUnreadable = false
    private var listFailed = false
    private var opened: RegistryVersion<RoomBlockResponse>? = null
    private val canPickUpPermission: Boolean = RESERVATIONS_BLOCKS_PICKUP in permissions

    /** Tem `reservations.blocks.manage`; sem ela, a aba só consulta. */
    val canManage: Boolean = RESERVATIONS_BLOCKS_MANAGE in permissions

    var filter by mutableStateOf(initialFilter)
        private set
    var rows by mutableStateOf<List<BlockRow>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var detail by mutableStateOf<BlockDetail?>(null)
        private set
    var detailLoading by mutableStateOf(false)
        private set
    var form by mutableStateOf<RoomBlockFormState?>(null)
        private set

    /** O pick-up ou a rooming list aberto sobre o detalhe. */
    var pickUp by mutableStateOf<BlockPickUpState?>(null)
        private set

    init {
        ownScope.launch {
            ensureRoomTypes()
            loadFirstPage()
        }
    }

    fun chooseFilter(next: BlockFilter) {
        if (next == filter) return
        filter = next
        refresh()
    }

    /** Relê a lista da primeira página; a leitura mais recente vale. */
    fun refresh() {
        if (closed) return
        ownScope.launch { loadFirstPage() }
    }

    fun loadMore() {
        val cursor = nextCursor ?: return
        if (closed || loading) return
        ownScope.launch { loadPage(cursor, replace = false) }
    }

    /** Abre o detalhe do bloqueio [id]; a leitura mais recente vale. */
    fun openDetail(id: String) {
        if (closed) return
        val mine = ++detailId
        detailLoading = true
        ownScope.launch {
            try {
                val read = source.block(id)
                currentCoroutineContext().ensureActive()
                val typesRead = ensureRoomTypes()
                currentCoroutineContext().ensureActive()
                if (mine == detailId) {
                    show(read)
                    if (!typesRead) notice = GroupsText.ROOM_TYPES_UNREADABLE
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == detailId) notice = e.asApiError().userMessage
            } finally {
                if (mine == detailId) detailLoading = false
            }
        }
    }

    /** Relê o detalhe aberto (depois de converter unidades, por exemplo). */
    fun reloadDetail() {
        opened
            ?.value
            ?.id
            ?.toString()
            ?.let(::openDetail)
    }

    fun closeDetail() {
        detailId++
        detail = null
        opened = null
        form?.close()
        form = null
        closePickUp()
    }

    /** Abre o formulário de novo bloqueio, só com `reservations.blocks.manage`. */
    fun startCreate() {
        if (!canManage || closed) return
        openForm(null)
    }

    /** Abre o formulário de alteração do bloqueio aberto, só com `reservations.blocks.manage` e se ele está ativo. */
    fun startEdit() {
        val current = opened
        if (closed || current == null || detail?.canEdit != true) return
        openForm(current)
    }

    /** Abre o pick-up de uma reserva, só com `reservations.blocks.pickup` e num bloqueio ativo. */
    fun startPickUp() = openPickUp(isList = false)

    /** Abre a rooming list, só com `reservations.blocks.pickup` e num bloqueio ativo. */
    fun startRoomingList() = openPickUp(isList = true)

    fun closePickUp() {
        pickUp?.close()
        pickUp = null
    }

    fun closeForm() {
        form?.close()
        form = null
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "RoomBlocksState(filter=$filter, rows=${rows.size})"

    private fun openPickUp(isList: Boolean) {
        val current = opened?.value
        if (closed || current == null || detail?.canPickUp != true) return
        if (roomTypes.isNotEmpty()) {
            showPickUp(current, isList)
            return
        }
        ownScope.launch {
            if (ensureRoomTypes()) {
                currentCoroutineContext().ensureActive()
                showPickUp(current, isList)
            } else {
                notice = GroupsText.ROOM_TYPES_UNREADABLE
            }
        }
    }

    /** Lê os tipos de UH ativos quando ainda não há (a leitura falhou antes); `false` se continua falhando. */
    private suspend fun ensureRoomTypes(): Boolean {
        if (roomTypes.isNotEmpty()) return true
        return try {
            roomTypes = source.roomTypes()
            typesUnreadable = false
            true
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            typesUnreadable = true
            e.asApiError()
            false
        }
    }

    private fun showPickUp(
        current: RoomBlockResponse,
        isList: Boolean,
    ) {
        val nights =
            current.allocations
                .groupBy({ it.roomTypeId.toString() }, { LocalDate.parse(it.date) })
                .mapValues { it.value.toSet() }
        closePickUp()
        pickUp =
            BlockPickUpState(
                source,
                ownScope,
                current.id.toString(),
                roomTypes.filter { it.id.toString() in nights },
                nights,
                holderRequired = (current.holderCompanyId as? Option.Some)?.value != null,
                isList = isList,
                onPickedUp = {
                    reloadDetail()
                    refresh()
                    onBlocksChanged()
                },
            )
    }

    private fun openForm(editing: RegistryVersion<RoomBlockResponse>?) {
        ownScope.launch {
            try {
                // Alterar não exige ler os planos; criar exige (`rates.plans.read`).
                val plans =
                    if (editing ==
                        null
                    ) {
                        source.ratePlans().filter { it.active }
                    } else {
                        readOr(emptyList()) { source.ratePlans() }
                    }
                val operational = source.operationalDate()
                ensureRoomTypes()
                currentCoroutineContext().ensureActive()
                form?.close()
                form = RoomBlockFormState(source, ownScope, plans, roomTypes, operational, editing, ::saved)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                notice = e.asApiError().userMessage
            }
        }
    }

    /** O bloqueio foi gravado: fecha o formulário, relê a lista e o detalhe e avisa quem mostra o inventário. */
    private fun saved(block: RoomBlockResponse) {
        closeForm()
        notice = null
        refresh()
        if (opened != null) openDetail(block.id.toString())
        onBlocksChanged()
    }

    private suspend fun loadFirstPage() {
        listId++
        loadPage(null, replace = true)
    }

    private suspend fun loadPage(
        cursor: String?,
        replace: Boolean,
    ) {
        val mine = listId
        loading = true
        if (listFailed) notice = null
        listFailed = false
        try {
            val page = source.blocks(filter.status, cursor, pageSize)
            currentCoroutineContext().ensureActive()
            if (mine != listId) return
            rows = if (replace) page.items.map(::rowOf) else rows + page.items.map(::rowOf)
            nextCursor = page.nextCursor
            hasMore = page.nextCursor != null
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            if (mine == listId) {
                notice = e.asApiError().userMessage
                listFailed = true
                if (replace) rows = emptyList()
                hasMore = false
            }
        } finally {
            if (mine == listId) loading = false
        }
    }

    private fun show(read: RegistryVersion<RoomBlockResponse>) {
        opened = read
        val block = read.value
        val order = roomTypes.map { it.id.toString() }
        val cells =
            block.allocations
                .sortedWith(compareBy({ order.indexOf(it.roomTypeId.toString()) }, { it.date }))
                .map {
                    BlockCell(
                        roomTypes
                            .firstOrNull { type ->
                                type.id == it.roomTypeId
                            }?.name
                            ?: if (typesUnreadable) GroupsText.ROOM_TYPE_NOT_LOADED else GroupsText.ROOM_TYPE_UNKNOWN,
                        LocalDate.parse(it.date),
                        it.quantity,
                        it.pickedUp,
                        it.released,
                        it.remaining,
                        moneyText(it.rate),
                    )
                }
        val row = rowOf(block)
        detail =
            BlockDetail(
                row.id,
                row.code,
                row.name,
                row.holder,
                row.cutoff,
                row.statusLabel,
                row.contracted,
                row.pickedUp,
                cells,
                canEdit = canManage && block.status == STATUS_ACTIVE,
                canPickUp = canPickUpPermission && block.status == STATUS_ACTIVE,
            )
    }

    private fun rowOf(block: RoomBlockResponse) =
        BlockRow(
            block.id.toString(),
            block.code,
            block.name,
            holderOf(block),
            LocalDate.parse(block.cutoffDate),
            statusLabelOf(block.status),
            block.allocations.sumOf { it.quantity },
            block.allocations.sumOf { it.pickedUp },
        )

    private fun holderOf(block: RoomBlockResponse): String =
        when {
            (block.holderCompanyId as? Option.Some)?.value != null -> GroupsText.HOLDER_COMPANY
            (block.holderGuestId as? Option.Some)?.value != null -> GroupsText.HOLDER_GUEST
            else -> GroupsText.HOLDER_NONE
        }

    private fun statusLabelOf(status: String): String =
        when (status) {
            STATUS_ACTIVE -> GroupsText.STATUS_ACTIVE
            STATUS_RELEASED -> GroupsText.STATUS_RELEASED
            else -> GroupsText.STATUS_OTHER
        }
}
