package com.zeny.desktop.app.notifications

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AppNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val NOTIFICATIONS_TOPIC = "notifications"

enum class NotificationFilter { ALL, UNREAD }

/** Uma linha do painel, com o rótulo do tipo e a hora prontos. Título e corpo nunca vão ao `toString` (LGPD). */
data class NotificationRow(
    val notification: AppNotification,
    val typeLabel: String,
    val time: String,
) {
    val id: String get() = notification.id
    val title: String get() = notification.title
    val body: String get() = notification.body
    val unread: Boolean get() = notification.readAt == null

    override fun toString(): String = "NotificationRow(id=$id, typeLabel=$typeLabel, unread=$unread)"
}

/**
 * O sino e o painel de notificações da sessão. Assina o tópico `notifications` e relê o contador do servidor (nunca
 * calculado aqui) a cada `ready`, `reset` e mensagem, depois de "marcar como lida"/"marcar todas" e no [retry], com
 * no máximo uma leitura em voo e uma pendente; a leitura que falha mantém o último valor. O painel aberto lê a
 * primeira página do filtro e a relê a cada mensagem (também uma em voo e uma pendente). O rótulo do tipo vem da
 * `description` das preferências, lidas uma vez por sessão na primeira abertura (tipo fora delas, ou leitura que
 * falha: "Aviso"); a hora, no fuso do hotel (sem fuso, "—").
 *
 * Como o `RoomMapState`: as mutações correm no [scope] da UI (uma thread só), sem trava. Uma sessão nova nasce com
 * estado novo; quem cria chama [close], que cancela a assinatura e as leituras em voo.
 */
@Suppress("TooManyFunctions") // as ações do painel e um passo por regra do protocolo do stream
class NotificationsState(
    private val source: NotificationsSource,
    scope: CoroutineScope,
) {
    /** O contador do servidor; `null` antes da primeira leitura. */
    var count by mutableStateOf<Int?>(null)
        private set
    val badge: String? get() = NotificationText.badge(count)

    var panelOpen by mutableStateOf(false)
        private set
    var filter by mutableStateOf(NotificationFilter.ALL)
        private set
    var rows by mutableStateOf<List<NotificationRow>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(false)
        private set
    var error by mutableStateOf<ApiError?>(null)
        private set

    /** O aviso de uma leitura que não se confirmou ("Não foi possível confirmar a leitura.") ou recusada. */
    var message by mutableStateOf<String?>(null)
        private set
    var detail by mutableStateOf<NotificationRow?>(null)
        private set

    /** "Marcar todas" em voo: não manda de novo. */
    var busy by mutableStateOf(false)
        private set

    /** As que estão sendo marcadas como lidas agora. */
    var reading by mutableStateOf<Set<String>>(emptySet())
        private set

    /** A assinatura acabou: o sino fica com o último valor até o [retry]. */
    var disconnected by mutableStateOf(false)
        private set

    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val stateScope = CoroutineScope(scope.coroutineContext + jobs)

    private var items = emptyList<AppNotification>()
    private var cursor: String? = null
    private var labels: Map<String, String>? = null
    private var zone: ZoneId? = null
    private var zoneRead = false

    private var subscription: Job? = null
    private var countJob: Job? = null
    private var countPending = false
    private var listJob: Job? = null
    private var listPending = false
    private var moreJob: Job? = null
    private var closed = false

    init {
        subscribe()
    }

    /** Abre o painel, relê o contador e lê a primeira página do filtro (com as preferências e o fuso, se faltarem). */
    fun openPanel() {
        if (closed) return
        panelOpen = true
        message = null
        requestCount()
        restartList()
    }

    fun closePanel() {
        panelOpen = false
        detail = null
        message = null
        listJob?.cancel()
        moreJob?.cancel()
        listPending = false
    }

    /** Outro filtro: as linhas do anterior somem na hora e a primeira página do novo é lida. */
    fun selectFilter(value: NotificationFilter) {
        if (closed || value == filter) return
        filter = value
        items = emptyList()
        cursor = null
        publish()
        restartList()
    }

    fun loadMore() {
        val next = cursor
        val inFlight = listJob?.isActive == true || moreJob?.isActive == true
        if (closed || !panelOpen || inFlight) return
        if (next == null) return
        val unreadOnly = filter == NotificationFilter.UNREAD
        moreJob =
            stateScope.launch {
                try {
                    val page = source.page(unreadOnly, next)
                    val known = items.map { it.id }.toSet()
                    items = items + page.items.filter { it.id !in known }
                    cursor = page.nextCursor
                    error = null
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    error = e.asApiError()
                }
                publish()
            }
    }

    /** Marca uma como lida; o contador é relido. Sem confirmação, avisa e relê a lista e o contador. */
    fun markRead(id: String) {
        if (closed || id in reading) return
        reading = reading + id
        stateScope.launch {
            try {
                replace(source.read(id))
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = NotificationText.readFailure(e.asApiError())
                requestList()
            } finally {
                reading = reading - id
            }
            requestCount()
        }
    }

    /** Marca todas e relê a lista e o contador: não zera às cegas (uma nova pode ter chegado durante a chamada). */
    fun readAll() {
        if (closed || busy) return
        busy = true
        message = null
        stateScope.launch {
            try {
                source.readAll()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = NotificationText.readFailure(e.asApiError())
            } finally {
                busy = false
            }
            requestList()
            requestCount()
        }
    }

    /** Abre o detalhe; o de uma não lida a marca como lida. */
    fun openDetail(id: String) {
        if (closed) return
        val row = rows.firstOrNull { it.id == id } ?: return
        detail = row
        if (row.unread) markRead(id)
    }

    fun closeDetail() {
        detail = null
    }

    /** Assina de novo se a assinatura acabou, relê o contador e, com o painel aberto, a lista. */
    fun retry() {
        if (closed) return
        error = null
        message = null
        if (subscription?.isActive != true) {
            disconnected = false
            subscribe()
        }
        requestCount()
        if (panelOpen) restartList()
    }

    /** A sessão acabou ou a casca saiu de cena: cancela a assinatura e as leituras em voo. */
    fun close() {
        closed = true
        jobs.cancel()
    }

    private fun subscribe() {
        subscription =
            stateScope.launch {
                try {
                    // Completa normalmente no fim da sessão.
                    source.events(setOf(NOTIFICATIONS_TOPIC)).collect { onEvent() }
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    // O sino fica com o último valor: a falha do tempo real não derruba a casca.
                    currentCoroutineContext().ensureActive()
                }
                disconnected = true
            }
    }

    /** `ready`, `reset` e qualquer mensagem do tópico: o contador é relido, e a lista também com o painel aberto. */
    private fun onEvent() {
        requestCount()
        requestList()
    }

    private fun requestCount() {
        if (closed) return
        if (countJob?.isActive == true) {
            countPending = true
            return
        }
        countPending = false
        countJob =
            stateScope.launch {
                readCount()
                while (countPending) {
                    countPending = false
                    readCount()
                }
            }
    }

    private suspend fun readCount() {
        try {
            count = source.unreadCount()
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            // Mantém o último valor.
            currentCoroutineContext().ensureActive()
        }
    }

    /** Recomeça a lista do zero (abrir o painel, outro filtro, "Tentar de novo"), com as leituras de apoio. */
    private fun restartList() {
        listJob?.cancel()
        moreJob?.cancel()
        listPending = false
        loading = true
        listJob =
            stateScope.launch {
                readLookups()
                readFirstPage()
                drainList()
            }
    }

    /** A releitura pedida pelo stream ou por uma escrita: uma em voo e uma pendente. */
    private fun requestList() {
        if (closed || !panelOpen) return
        if (listJob?.isActive == true) {
            listPending = true
            return
        }
        moreJob?.cancel()
        listPending = false
        listJob =
            stateScope.launch {
                readFirstPage()
                drainList()
            }
    }

    private suspend fun drainList() {
        while (listPending) {
            listPending = false
            readFirstPage()
        }
    }

    private suspend fun readFirstPage() {
        try {
            val page = source.page(filter == NotificationFilter.UNREAD, null)
            items = page.items
            cursor = page.nextCursor
            error = null
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            error = e.asApiError()
        }
        loading = false
        publish()
    }

    /** As preferências (rótulos) e o fuso, cada um lido uma vez; o que falha fica para a próxima abertura. */
    private suspend fun readLookups() {
        if (labels == null) {
            try {
                labels = source.preferences().associate { it.type to it.description }
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
            }
        }
        if (!zoneRead) {
            try {
                zone = source.businessDay().zone
                zoneRead = true
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
            }
        }
    }

    private fun replace(fresh: AppNotification) {
        items = items.map { if (it.id == fresh.id) fresh else it }
        publish()
        if (detail?.id == fresh.id) detail = rowOf(fresh)
    }

    private fun publish() {
        rows = items.map(::rowOf)
        hasMore = cursor != null
    }

    private fun rowOf(notification: AppNotification) =
        NotificationRow(
            notification,
            NotificationText.typeLabel(notification.type, labels.orEmpty()),
            NotificationText.time(notification.createdAt, zone),
        )
}

private fun Exception.asApiError(): ApiError = this as? ApiError ?: ApiError.Network(this)
