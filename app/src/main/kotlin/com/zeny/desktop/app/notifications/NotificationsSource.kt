package com.zeny.desktop.app.notifications

import com.zeny.desktop.core.facade.AppNotification
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.NotificationPreference
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import kotlinx.coroutines.flow.Flow

/**
 * O que o sino e o painel usam do servidor: as notificações do usuário logado (só autenticação; o servidor decide o
 * que é de cada um), as preferências (para o rótulo do tipo), o dia do hotel (para o fuso) e o tempo real.
 */
interface NotificationsSource {
    /** Uma página, da mais nova para a mais antiga; só as não lidas se [unreadOnly]; `nextCursor` nulo é o fim. */
    suspend fun page(
        unreadOnly: Boolean,
        cursor: String?,
    ): Page<AppNotification>

    suspend fun unreadCount(): Int

    suspend fun notification(id: String): AppNotification

    /** Marca como lida (idempotente no servidor) e devolve a notificação. */
    suspend fun read(id: String): AppNotification

    /** Marca todas como lidas e devolve quantas foram marcadas agora. */
    suspend fun readAll(): Int

    suspend fun preferences(): List<NotificationPreference>

    suspend fun businessDay(): BusinessDay

    fun events(topics: Set<String>): Flow<RealtimeEvent>
}
