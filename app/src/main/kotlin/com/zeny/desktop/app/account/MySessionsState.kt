package com.zeny.desktop.app.account

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.management.asApiError
import com.zeny.desktop.core.types.parseApiInstant
import com.zeny.desktop.design.feedback.errorMessage
import com.zeny.desktop.sdk.model.SessionResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** Uma sessão da lista, com as datas já no fuso do hotel; [badge] marca a corrente, que não se revoga daqui. */
data class SessionRow(
    val id: String,
    val device: String,
    val current: Boolean,
    val created: String,
    val lastSeen: String,
    val expires: String,
) {
    val badge: String? get() = if (current) AccessText.THIS_SESSION else null
    val revocable: Boolean get() = !current
}

/**
 * "Minhas sessões": as sessões da pessoa logada, da mais nova para a mais antiga, com a corrente marcada "Esta sessão"
 * e sem "Revogar" (para encerrá-la, "Sair"). Revogar pede confirmação ([requestRevoke], [confirmRevoke]) e relê a
 * lista, também quando o servidor recusa (a sessão já pode ter sumido); a mensagem é a do catálogo. [close] cancela as
 * chamadas em voo.
 */
class MySessionsState(
    private val source: MySessionsSource,
    scope: CoroutineScope,
) {
    var visible by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var rows by mutableStateOf<List<SessionRow>>(emptyList())
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** A sessão à espera da confirmação de "Revogar". */
    var pendingRevoke by mutableStateOf<SessionRow?>(null)
        private set

    /** A revogação em voo: nenhum outro pedido nem fechamento até ela voltar. */
    var revoking by mutableStateOf(false)
        private set

    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val stateScope = CoroutineScope(scope.coroutineContext + jobs)
    private var loadJob: Job? = null
    private var closed = false

    /** Abre o diálogo e lê as sessões do servidor. */
    fun open() {
        if (closed || revoking) return
        visible = true
        message = null
        pendingRevoke = null
        rows = emptyList()
        load()
    }

    fun requestRevoke(row: SessionRow) {
        if (closed || revoking || !row.revocable) return
        pendingRevoke = row
    }

    fun cancelRevoke() {
        if (!revoking) pendingRevoke = null
    }

    fun confirmRevoke() {
        val row = pendingRevoke ?: return
        if (closed || revoking) return
        revoking = true
        message = null
        stateScope.launch {
            try {
                source.revokeMySession(row.id)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = errorMessage(e.asApiError())
            } finally {
                pendingRevoke = null
                revoking = false
            }
            load()
        }
    }

    /** Fecha o diálogo; não durante a revogação. */
    fun cancel() {
        if (revoking) return
        loadJob?.cancel()
        loading = false
        visible = false
        message = null
        pendingRevoke = null
    }

    /** A sessão acabou ou a casca saiu de cena: cancela as chamadas em voo e não abre mais. */
    fun close() {
        closed = true
        jobs.cancel()
        visible = false
    }

    private fun load() {
        loading = true
        loadJob?.cancel()
        loadJob =
            stateScope.launch {
                try {
                    val zone = hotelZone()
                    rows = source.mySessions().sortedByDescending(::createdAt).map { rowOf(it, zone) }
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    rows = emptyList()
                    message = errorMessage(e.asApiError())
                } finally {
                    loading = false
                }
            }
    }

    /** Sem o fuso (a leitura falhou ou o servidor não o mandou) as datas aparecem como "—"; a lista não some. */
    private suspend fun hotelZone(): ZoneId? =
        try {
            source.hotelZone()
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }

    private fun createdAt(session: SessionResponse): Instant =
        try {
            parseApiInstant(session.createdAt)
        } catch (
            @Suppress("SwallowedException") e: IllegalArgumentException,
        ) {
            Instant.MIN
        }

    private fun rowOf(
        session: SessionResponse,
        zone: ZoneId?,
    ) = SessionRow(
        id = session.id.toString(),
        device = AccessText.sessionDeviceLabel(session),
        current = session.current,
        created = AccessText.dateTime(session.createdAt, zone),
        lastSeen = AccessText.dateTime(session.lastSeenAt, zone),
        expires = AccessText.dateTime(session.expiresAt, zone),
    )
}
