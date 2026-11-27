package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.LocalValidationException
import com.zeny.desktop.core.facade.LostAndFoundItem
import com.zeny.desktop.core.http.CursorPager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val REPORT = "housekeeping.occurrences.report"
private const val MANAGE = "housekeeping.lostfound.manage"
private const val REGISTRY_READ = "rooms.registry.read"
private const val STATUS_READ = "rooms.status.read"
private const val STORED = "STORED"
private const val PRECONDITION_REQUIRED = 428
private const val PAGE_LIMIT = 50

/** Os códigos `409` que mostram a mensagem do catálogo e relêem o item. */
private val REREAD_CONFLICTS =
    setOf("HOUSEKEEPING_LOST_FOUND_TRANSITION_NOT_ALLOWED", "HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED")

/**
 * A aba "Achados" da Governança (com `housekeeping.occurrences.report` ou `housekeeping.lostfound.manage` nas
 * [permissions]): os itens na ordem do servidor pelo [filter] ("Todos", "Vencidos", "No prazo"; trocar relê),
 * "Carregar mais" pelo cursor e "Atualizar" (o contrato não publica estas ocorrências no tempo real). Cada recarga é
 * uma geração: a resposta de uma superada é descartada. Os textos livres só aparecem no detalhe.
 *
 * [open] mostra o item da lista e o relê por id: a versão do `ETag` liga as [actions] (só com
 * `housekeeping.lostfound.manage` e o item `STORED`); a falha da leitura fica em [detailError], com [retryDetail]. "A
 * quem" só aparece para quem gere. [confirm] manda uma escrita por clique (desligada em voo), com o texto aparado e no
 * limite do contrato (recusado no campo antes da rede), e o `If-Match` da versão da leitura ou da última resposta; o
 * item da resposta substitui a linha. O `412` e o `428` relêem o item e avisam; `…_TRANSITION_NOT_ALLOWED` e
 * `…_NOT_EXPIRED` mostram a mensagem do catálogo e relêem; o resultado desconhecido (rede, resposta ilegível, `5xx`)
 * relê a lista e o item e avisa, sem reenviar; outra recusa mostra a mensagem do catálogo, sem repetir. Toda releitura
 * apaga a versão conhecida antes de pedir a nova (as ações ficam desligadas até ela chegar), e a escrita bem-sucedida
 * supera a releitura em voo.
 *
 * O [register] (só com `housekeeping.occurrences.report`) põe o item criado no topo da lista, se o filtro o aceita; o
 * resultado desconhecido dele fecha o formulário e avisa aqui ([notice]), com a lista relida. Os
 * nomes vêm uma vez com a leitura de cada um (UH com `rooms.status.read`, área com `rooms.registry.read`; sem eles,
 * "UH"/"Área"), e os instantes no fuso do hotel. As mutações correm no escopo da UI; [close] cancela o que voa.
 */
@Suppress("TooManyFunctions") // as ações da tela e um passo por regra das escritas
class LostAndFoundState(
    private val source: OccurrencesSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val manages = MANAGE in permissions
    private val reads = manages || REPORT in permissions
    private val readsRooms = STATUS_READ in permissions
    private val readsAreas = REGISTRY_READ in permissions
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var generation = 0
    private var detailGeneration = 0
    private var listJob: Job? = null
    private var pager: CursorPager<LostAndFoundItem>? = null
    private var shown: List<LostAndFoundItem> = emptyList()
    private var opened by mutableStateOf<LostAndFoundItem?>(null)
    private val labels = LostAndFoundLabels(manages)
    private var zoneRead = false
    private var closed = false

    /** O formulário "Registrar achado"; nulo sem `housekeeping.occurrences.report`. */
    val register: LostAndFoundRegisterForm? =
        if (REPORT in permissions) {
            LostAndFoundRegisterForm(source, ownScope, readsRooms, readsAreas, ::add, ::registerUnconfirmed)
        } else {
            null
        }

    var filter by mutableStateOf(LostAndFoundFilter.ALL)
        private set

    /** Os itens carregados; nula até a primeira página chegar. */
    var items by mutableStateOf<List<LostFoundLine>?>(null)
        private set

    var hasMore by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)
        private set

    var error by mutableStateOf<ApiError?>(null)
        private set

    var openId by mutableStateOf<String?>(null)
        private set

    var detail by mutableStateOf<LostFoundDetailView?>(null)
        private set

    var detailError by mutableStateOf<ApiError?>(null)
        private set

    /** A ação escolhida, com o campo do texto dela ([actionText]). */
    var action by mutableStateOf<LostAndFoundAction?>(null)
        private set

    var actionText by mutableStateOf("")

    var writing by mutableStateOf(false)
        private set

    /** A recusa ou o aviso da última escrita. */
    var notice by mutableStateOf<String?>(null)
        private set

    /** O texto da ação recusado antes da rede. */
    var fieldError by mutableStateOf<String?>(null)
        private set

    /** A leitura chegou sem nenhum item. */
    val empty: Boolean
        get() = items?.isEmpty() == true && !loading && error == null

    /** As ações do item aberto: com a versão lida, `STORED`, para quem gere e fora de voo. */
    val actions: List<LostAndFoundAction>
        get() {
            val item = opened
            val ready = manages && !writing && item?.version != null && item.status == STORED
            return if (ready) LostAndFoundAction.entries.toList() else emptyList()
        }

    /** Os avisos do campo da ação escolhida. */
    val actionWarnings: List<String>
        get() =
            when (action) {
                null -> emptyList()
                LostAndFoundAction.STORAGE -> listOf(OccurrenceText.GUEST_DATA_WARNING)
                LostAndFoundAction.RETURN -> listOf(OccurrenceText.GUEST_DATA_WARNING, OccurrenceText.RETURN_HINT)
                else -> listOf(OccurrenceText.GUEST_DATA_WARNING, OccurrenceText.RECORDED_WARNING)
            }

    val canConfirm: Boolean
        get() = action != null && !writing && opened?.version != null

    init {
        if (reads) read(keep = false)
    }

    fun chooseFilter(next: LostAndFoundFilter) {
        if (closed || !reads || next == filter) return
        filter = next
        read(keep = false)
    }

    /** "Atualizar": relê a primeira página do filtro; a lista fica à vista até a nova chegar. */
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
                val known = shown.map { it.id }.toSet()
                shown = shown + next.filter { it.id !in known }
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

    /** O item que a sessão acabou de registrar entra no topo, se o filtro o aceita e ainda não estiver lá. */
    fun add(item: LostAndFoundItem) {
        val accepted = filter.expired == null || filter.expired == item.expired
        val fresh = shown.none { it.id == item.id }
        if (closed || !accepted || !fresh) return
        shown = listOf(item) + shown
        publish()
    }

    /** Abre o item [itemId] da lista e o relê por id; as ações esperam a versão. */
    fun open(itemId: String) {
        if (closed || writing) return
        val item = shown.firstOrNull { it.id == itemId } ?: return
        openId = itemId
        opened = item.copy(version = null)
        resetAction()
        notice = null
        publish()
        reread(itemId)
    }

    /** "Tentar de novo" da leitura do item aberto. */
    fun retryDetail() {
        if (!closed && !writing) openId?.let(::reread)
    }

    fun closeDetail() {
        if (writing) return
        openId = null
        opened = null
        detail = null
        detailError = null
        notice = null
        resetAction()
    }

    fun startAction(next: LostAndFoundAction) {
        if (closed || next !in actions) return
        action = next
        actionText = ""
        fieldError = null
    }

    fun cancelAction() {
        if (!writing) resetAction()
    }

    /** Uma escrita por clique, com o texto aparado e no limite; o vazio e o longo ficam no campo. */
    fun confirm() {
        val item = opened?.takeIf { !closed && canConfirm }
        val version = item?.version
        val chosen = action
        if (item == null || version == null || chosen == null) return
        val text = actionText.trim()
        fieldError = fieldErrorOf(chosen, text)
        if (fieldError == null) send(chosen, item.id, version, text)
    }

    fun close() {
        closed = true
        register?.close()
        jobs.cancel()
    }

    override fun toString(): String =
        "LostAndFoundState(filter=$filter, items=${items?.size}, loading=$loading, error=${error != null}, " +
            "openId=$openId, action=$action, writing=$writing)"

    private fun send(
        chosen: LostAndFoundAction,
        id: String,
        version: Long,
        text: String,
    ) {
        writing = true
        notice = null
        ownScope.launch {
            try {
                val written =
                    when (chosen) {
                        LostAndFoundAction.STORAGE -> source.changeStoragePlace(id, version, text)
                        LostAndFoundAction.RETURN -> source.returnItem(id, version, text)
                        LostAndFoundAction.DISCARD -> source.discard(id, version, text)
                        LostAndFoundAction.DONATE -> source.donate(id, version, text)
                    }
                currentCoroutineContext().ensureActive()
                resetAction()
                detailGeneration++
                apply(written)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                refused(id, e)
            } finally {
                writing = false
            }
        }
    }

    private fun refused(
        id: String,
        e: Exception,
    ) {
        val api = e as? ApiError
        val code = (api as? ApiError.Problem)?.code
        when {
            e is LocalValidationException -> {
                fieldError = OccurrenceText.INVALID
            }

            api == null || classifyWriteFailure(api) != WriteFailure.DEFINITIVE -> {
                notice = OccurrenceText.UNKNOWN_OUTCOME
                resetAction()
                refresh()
                reread(id)
            }

            api.isStale() -> {
                notice = OccurrenceText.STALE
                resetAction()
                reread(id)
            }

            code in REREAD_CONFLICTS -> {
                notice = api.userMessage
                resetAction()
                reread(id)
            }

            else -> {
                notice = api.userMessage
            }
        }
    }

    /** O resultado desconhecido do registro: o formulário já fechou; a aba avisa e relê a lista. */
    private fun registerUnconfirmed() {
        if (closed) return
        notice = OccurrenceText.UNKNOWN_OUTCOME
        refresh()
    }

    /**
     * Relê o item [id] por id. A versão conhecida sai antes (as ações esperam a nova); a resposta vale se for a
     * releitura mais recente e nenhuma escrita a superou (ou só a linha, se o item não for mais o aberto).
     */
    private fun reread(id: String) {
        val mine = ++detailGeneration
        detailError = null
        opened?.takeIf { it.id == id }?.let { opened = it.copy(version = null) }
        publish()
        ownScope.launch {
            try {
                val item = source.item(id)
                currentCoroutineContext().ensureActive()
                if (mine == detailGeneration) apply(item)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == detailGeneration && openId == id) detailError = apiErrorOf(e)
            }
        }
    }

    /** O item lido ou escrito, com a versão: substitui a linha e, se aberto, o detalhe. */
    private fun apply(item: LostAndFoundItem) {
        if (closed) return
        shown = shown.map { if (it.id == item.id) item else it }
        if (openId == item.id) opened = item
        publish()
    }

    private fun resetAction() {
        action = null
        actionText = ""
        fieldError = null
    }

    /** Uma geração nova: a primeira página do filtro; sem [keep] (outro filtro), a lista some na hora. */
    private fun read(keep: Boolean) {
        if (closed || !reads) return
        listJob?.cancel()
        val mine = ++generation
        val expired = filter.expired
        pager = null
        hasMore = false
        loading = true
        error = null
        if (!keep) {
            shown = emptyList()
            items = null
        }
        listJob =
            ownScope.launch {
                try {
                    loadNames()
                    val next = CursorPager(PAGE_LIMIT) { cursor, limit -> source.items(expired, cursor, limit) }
                    val first = next.next()
                    currentCoroutineContext().ensureActive()
                    if (mine != generation) return@launch
                    pager = next
                    shown = first
                    hasMore = next.hasMore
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

    /** Os nomes e o fuso que ainda faltam; a falha de um deixa o rótulo genérico até a próxima recarga. */
    private suspend fun loadNames() {
        if (!zoneRead) {
            optional { source.businessDay() }?.let {
                labels.zone = it.zone
                zoneRead = true
            }
        }
        if (readsRooms && labels.roomNumbers == null) labels.roomNumbers = optional { source.roomNumbers() }
        if (readsAreas && labels.areaNames == null) {
            labels.areaNames = optional { source.areas().associate { it.id to it.name } }
        }
    }

    private suspend fun <T> optional(read: suspend () -> T): T? =
        try {
            read()
        } catch (
            // Sem o nome (ou o fuso), a linha mostra o rótulo genérico; a próxima recarga tenta de novo.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }

    private fun publish() {
        items = shown.map(labels::lineOf)
        detail = opened?.let(labels::detailOf)
    }
}

/** O `412`, e o `428` com corpo (`Problem`) ou sem (`Unexpected`): a versão lida não serve, relê. */
private fun ApiError.isStale(): Boolean =
    this is ApiError.PreconditionFailed ||
        (this is ApiError.Problem && status == PRECONDITION_REQUIRED) ||
        (this is ApiError.Unexpected && status == PRECONDITION_REQUIRED)

private fun apiErrorOf(e: Exception): ApiError = e as? ApiError ?: ApiError.Network(e)
