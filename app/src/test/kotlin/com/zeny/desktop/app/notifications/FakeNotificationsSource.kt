package com.zeny.desktop.app.notifications

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AppNotification
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.NotificationPreference
import com.zeny.desktop.core.facade.PreferenceChange
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.time.LocalDate
import java.time.ZoneId

val NOTIFICATIONS_ZONE: ZoneId = ZoneId.of("America/Sao_Paulo")

fun notificationId(n: Int): String = "30000000-0000-0000-0000-" + n.toString().padStart(12, '0')

fun notification(
    n: Int,
    type: String = "notifications.room-released",
    read: Boolean = false,
    createdAt: String = "2026-11-27T13:0$n:00Z",
) = AppNotification(
    id = notificationId(n),
    type = type,
    title = "UH 10$n liberada",
    body = "A UH 10$n está pronta para o check-in.",
    createdAt = createdAt,
    readAt = if (read) "2026-11-27T14:00:00Z" else null,
    version = 1,
)

val SAMPLE_PREFERENCES =
    listOf(
        NotificationPreference("notifications.room-released", "UH liberada", true, true, false),
        NotificationPreference("notifications.task-assigned", "Tarefa atribuída a você", true, true, false),
    )

/** Uma parte do catálogo do servidor, com um obrigatório, em ordem de tipo. */
val CATALOG_PREFERENCES =
    listOf(
        NotificationPreference("notifications.integration-failure", "Falha de integração", true, true, true),
        NotificationPreference("notifications.room-released", "UH liberada", true, true, false),
        NotificationPreference("notifications.task-assigned", "Tarefa atribuída a você", true, false, false),
    )

fun networkError(): ApiError = ApiError.Network(java.io.IOException("caiu"))

/**
 * Servidor de mentira das notificações: a lista fica em [server], da mais nova para a mais antiga, e sai em páginas
 * de [pageSize] (o cursor é o índice da primeira linha). Cada leitura tira a foto no momento da chamada e, com o
 * `hold`, só responde quando o teste solta o portão. Os eventos entram por [emit] e a assinatura termina com [end].
 */
class FakeNotificationsSource : NotificationsSource {
    val server = mutableListOf<AppNotification>()
    var pageSize = 2
    var preferences = SAMPLE_PREFERENCES
    var zone: ZoneId? = NOTIFICATIONS_ZONE

    var countError: Exception? = null
    var pageError: Exception? = null
    var readError: Exception? = null
    var readAllError: Exception? = null
    var preferencesError: Exception? = null
    var businessDayError: Exception? = null
    var updateError: Exception? = null

    var holdCount = false
    val heldCount = mutableListOf<CompletableDeferred<Unit>>()
    var holdReadAll = false
    val heldReadAll = mutableListOf<CompletableDeferred<Unit>>()
    var holdPages = false
    val heldPages = mutableListOf<CompletableDeferred<Unit>>()
    var holdUpdate = false
    val heldUpdate = mutableListOf<CompletableDeferred<Unit>>()

    var countCalls = 0
    val pageCalls = mutableListOf<Pair<Boolean, String?>>()
    val readCalls = mutableListOf<String>()
    var readAllCalls = 0
    var preferencesCalls = 0
    val updateCalls = mutableListOf<List<PreferenceChange>>()
    var businessDayCalls = 0

    var subscriptions = 0
    var activeSubscriptions = 0
    val subscribedTopics = mutableListOf<Set<String>>()
    private var channel = Channel<RealtimeEvent>(Channel.UNLIMITED)

    fun emit(event: RealtimeEvent) {
        channel.trySend(event)
    }

    fun message(n: Int) =
        emit(RealtimeEvent.Message("notifications", "notifications.notification", notificationId(n), 1))

    /** Uma notificação nova chega no servidor (no topo) e a mensagem dela sai no tópico. */
    fun arrive(n: Int) {
        server.add(0, notification(n))
        message(n)
    }

    fun end(error: Throwable? = null) {
        channel.close(error)
        channel = Channel(Channel.UNLIMITED)
    }

    override suspend fun unreadCount(): Int {
        countCalls++
        val snapshot = server.count { it.readAt == null }
        if (holdCount) CompletableDeferred<Unit>().also { heldCount += it }.await()
        countError?.let { throw it }
        return snapshot
    }

    override suspend fun page(
        unreadOnly: Boolean,
        cursor: String?,
    ): Page<AppNotification> {
        pageCalls += unreadOnly to cursor
        val all = server.filter { !unreadOnly || it.readAt == null }
        val start = cursor?.toInt() ?: 0
        val end = minOf(start + pageSize, all.size)
        val snapshot = Page(all.subList(start, end).toList(), end.takeIf { it < all.size }?.toString())
        if (holdPages) CompletableDeferred<Unit>().also { heldPages += it }.await()
        pageError?.let { throw it }
        return snapshot
    }

    override suspend fun notification(id: String): AppNotification = server.first { it.id == id }

    override suspend fun read(id: String): AppNotification {
        readCalls += id
        readError?.let { throw it }
        val index = server.indexOfFirst { it.id == id }
        val read = server[index].copy(readAt = server[index].readAt ?: "2026-11-27T15:00:00Z", version = 2)
        server[index] = read
        return read
    }

    override suspend fun readAll(): Int {
        readAllCalls++
        val marked = server.count { it.readAt == null }
        readAllError?.let { throw it }
        server.replaceAll { it.copy(readAt = it.readAt ?: "2026-11-27T15:00:00Z") }
        if (holdReadAll) CompletableDeferred<Unit>().also { heldReadAll += it }.await()
        return marked
    }

    override suspend fun preferences(): List<NotificationPreference> {
        preferencesCalls++
        preferencesError?.let { throw it }
        return preferences
    }

    /** Como o servidor: define só os tipos enviados (os outros ficam) e devolve todos. */
    override suspend fun updatePreferences(changes: List<PreferenceChange>): List<NotificationPreference> {
        updateCalls += changes
        if (holdUpdate) CompletableDeferred<Unit>().also { heldUpdate += it }.await()
        updateError?.let { throw it }
        preferences =
            preferences.map { current ->
                changes.firstOrNull { it.type == current.type }?.let { current.copy(inApp = it.inApp, push = it.push) }
                    ?: current
            }
        return preferences
    }

    override suspend fun businessDay(): BusinessDay {
        businessDayCalls++
        businessDayError?.let { throw it }
        return BusinessDay(BusinessDate(LocalDate.of(2026, 11, 27)), zone)
    }

    override fun events(topics: Set<String>): Flow<RealtimeEvent> =
        flow {
            subscriptions++
            activeSubscriptions++
            subscribedTopics += topics
            val events = channel
            try {
                for (event in events) emit(event)
            } finally {
                activeSubscriptions--
            }
        }
}
