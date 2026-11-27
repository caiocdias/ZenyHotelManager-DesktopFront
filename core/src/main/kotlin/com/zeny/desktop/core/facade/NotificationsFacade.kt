package com.zeny.desktop.core.facade

import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.client.NotificationsApi
import com.zeny.desktop.sdk.model.NotificationPreferenceRequest
import com.zeny.desktop.sdk.model.NotificationPreferenceResponse
import com.zeny.desktop.sdk.model.NotificationPreferencesRequest
import com.zeny.desktop.sdk.model.NotificationResponse
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

private const val NOTIFICATIONS_LIMIT = 30

/** Uma notificação; [type] é texto livre. Título e corpo podem citar UH, reserva ou OS: o `toString` não os mostra. */
data class AppNotification(
    val id: String,
    val type: String,
    val title: String,
    val body: String,
    val createdAt: String,
    val readAt: String?,
    val version: Long,
) {
    override fun toString(): String = "AppNotification(id=$id, type=$type, version=$version, read=${readAt != null})"
}

/** A preferência de um tipo; [type] é texto livre (`<módulo>.<nome>`) e [description] vem pronta, em pt-BR. */
data class NotificationPreference(
    val type: String,
    val description: String,
    val inApp: Boolean,
    val push: Boolean,
    val mandatory: Boolean,
) {
    override fun toString(): String =
        "NotificationPreference(type=$type, inApp=$inApp, push=$push, mandatory=$mandatory)"
}

/** A mudança de um tipo; os dois canais vão sempre explícitos. */
data class PreferenceChange(
    val type: String,
    val inApp: Boolean,
    val push: Boolean,
)

/**
 * As notificações do usuário logado e as preferências (só autenticação; o servidor decide o que é de cada um). Título e
 * corpo podem citar UH, reserva ou OS: nunca vão a log. A lista de mudanças vazia, o tipo repetido e o push sem painel
 * lançam `LocalValidationException` antes da rede; um `id` que não é UUID lança `IllegalArgumentException`.
 */
class NotificationsFacade internal constructor(
    private val notifications: NotificationsApi,
    private val executor: ApiExecutor,
) {
    /** Uma página, da mais nova à mais antiga; `unread = true` só se [unreadOnly]; `nextCursor` em branco é o fim. */
    suspend fun page(
        unreadOnly: Boolean,
        cursor: String?,
        limit: Int = NOTIFICATIONS_LIMIT,
    ): Page<AppNotification> {
        val page =
            executor
                .execute {
                    notifications.listNotifications(
                        unread = true.takeIf { unreadOnly },
                        cursor = cursor,
                        limit = limit,
                        block = it.headers,
                    )
                }.value
        return Page(
            page.items.map(::notificationOf),
            (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() },
        )
    }

    /** O contador de não lidas, como o servidor conta. */
    suspend fun unreadCount(): Int = executor.execute { notifications.countUnreadNotifications(it.headers) }.value.count

    /** Uma notificação; de outro usuário ou inexistente: `404 NOTIFICATION_NOT_FOUND`. */
    suspend fun notification(id: String): AppNotification {
        val uuid = uuidOf(id)
        return notificationOf(executor.execute { notifications.getNotification(uuid, it.headers) }.value)
    }

    /** Marca como lida (idempotente no servidor) e devolve a notificação. */
    suspend fun read(id: String): AppNotification {
        val uuid = uuidOf(id)
        return notificationOf(executor.execute { notifications.readNotification(uuid, it.headers) }.value)
    }

    /** Marca todas como lidas e devolve quantas foram marcadas agora. */
    suspend fun readAll(): Int = executor.execute { notifications.readAllNotifications(it.headers) }.value.read

    /** Todos os tipos do catálogo, na ordem do servidor. */
    suspend fun preferences(): List<NotificationPreference> =
        executor
            .execute { notifications.getNotificationPreferences(it.headers) }
            .value.preferences
            .map(::preferenceOf)

    /** Define só os tipos dados (os outros ficam) e devolve todos. */
    suspend fun updatePreferences(changes: List<PreferenceChange>): List<NotificationPreference> {
        validate(changes)
        val request =
            NotificationPreferencesRequest(
                changes.map { NotificationPreferenceRequest(inApp = it.inApp, push = it.push, type = it.type) },
            )
        return executor
            .execute { notifications.updateNotificationPreferences(request, it.headers) }
            .value.preferences
            .map(::preferenceOf)
    }

    private fun validate(changes: List<PreferenceChange>) {
        val problem =
            when {
                changes.isEmpty() -> "nenhuma preferência para gravar"
                changes.map { it.type }.toSet().size != changes.size -> "tipo repetido"
                changes.any { it.push && !it.inApp } -> "push exige o painel ligado"
                else -> null
            }
        if (problem != null) throw LocalValidationException(problem)
    }

    private fun notificationOf(it: NotificationResponse) =
        AppNotification(
            id = it.id.toString(),
            type = it.type,
            title = it.title,
            body = it.body,
            createdAt = it.createdAt,
            readAt = (it.readAt as? Option.Some)?.value,
            version = it.version,
        )

    private fun preferenceOf(it: NotificationPreferenceResponse) =
        NotificationPreference(it.type, it.description, it.inApp, it.push, it.mandatory)

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")
}
