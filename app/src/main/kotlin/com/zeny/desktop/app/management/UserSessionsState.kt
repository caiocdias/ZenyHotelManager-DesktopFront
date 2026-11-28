package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.account.AccessText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.types.parseApiInstant
import com.zeny.desktop.sdk.model.SessionResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * As sessões de um usuário: dispositivo, criação, último uso e validade em data e hora do hotel, a corrente como "Esta
 * sessão" (sem "Revogar"; para encerrá-la, "Sair") e "Revogar" com confirmação, que relê a lista. Exige
 * `iam.sessions.manage`: sem ela, nada é lido nem revogado. Um envio por vez.
 */
class UserSessionsState(
    private val source: AccessSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    val userId: String,
    val userName: String,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var job: Job? = null
    private var closed = false

    val canManage = IAM_SESSIONS_MANAGE in permissions

    var items by mutableStateOf<List<SessionResponse>>(emptyList())
        private set
    var loading by mutableStateOf(canManage)
        private set
    var error by mutableStateOf<ApiError?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** A sessão que espera a confirmação de revogar. */
    var pendingRevoke by mutableStateOf<SessionResponse?>(null)
        private set

    private var zone: ZoneId? = null

    init {
        reload()
    }

    fun canRevoke(session: SessionResponse): Boolean = canManage && !session.current

    fun deviceOf(session: SessionResponse): String = AccessText.sessionDeviceLabel(session)

    fun createdOf(session: SessionResponse): String = AccessText.dateTime(session.createdAt, zone)

    fun lastSeenOf(session: SessionResponse): String = AccessText.dateTime(session.lastSeenAt, zone)

    fun expiresOf(session: SessionResponse): String = AccessText.dateTime(session.expiresAt, zone)

    /** Relê a lista; a leitura anterior em voo é cancelada. */
    fun reload() {
        if (closed || !canManage) return
        job?.cancel()
        loading = true
        error = null
        job =
            ownScope.launch {
                try {
                    zone = readOr(zone) { source.hotelZone() }
                    items = newestFirst(source.userSessions(userId))
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    error = e.asApiError()
                }
                loading = false
            }
    }

    fun askRevoke(session: SessionResponse) {
        if (closed || busy || !canRevoke(session)) return
        pendingRevoke = session
    }

    fun cancelRevoke() {
        pendingRevoke = null
    }

    /** Revoga a sessão confirmada e relê a lista; a falha mostra a mensagem do catálogo. */
    fun confirmRevoke() {
        val session = pendingRevoke ?: return
        pendingRevoke = null
        if (closed || busy || !canRevoke(session)) return
        message = null
        busy = true
        ownScope.launch {
            try {
                source.revokeUserSession(userId, session.id.toString())
                currentCoroutineContext().ensureActive()
                message = UsersText.REVOKED
                items = newestFirst(source.userSessions(userId))
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = listOfNotNull(message, e.asApiError().userMessage).joinToString(" ")
            } finally {
                busy = false
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "UserSessionsState(loading=$loading, busy=$busy)"
}

/** Da sessão criada mais recentemente para a mais antiga; uma data ilegível vai para o fim. */
private fun newestFirst(list: List<SessionResponse>): List<SessionResponse> =
    list.sortedByDescending {
        try {
            parseApiInstant(it.createdAt)
        } catch (
            @Suppress("SwallowedException") e: IllegalArgumentException,
        ) {
            Instant.MIN
        }
    }
