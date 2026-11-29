package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.FnrhSubmissionStatus
import com.zeny.desktop.sdk.model.FnrhStatusResponse
import com.zeny.desktop.sdk.model.FnrhSubmissionResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val PAGE_SIZE = 50
private const val HTTP_CONFLICT = 409
private val CONFLICT_CODES = setOf("FNRH_SUBMISSION_NOT_RETRYABLE", "FNRH_SUBMISSION_NOT_DISMISSABLE")
private val ACTIONABLE = setOf("FAILED", "INVALID")

/** O status da integração em texto de pessoa. */
data class FnrhStatusView(
    val integration: String,
    val environment: String,
    val lastSuccess: String,
    val lastFailure: String,
)

/** Uma linha da fila: o texto já em pt-BR, os erros das `INVALID` e o que a situação permite. */
data class FnrhQueueRow(
    val id: String,
    val reservationId: String,
    val reservationCode: String,
    val summary: String,
    val errors: List<String>,
    val canAct: Boolean,
)

/**
 * A aba "Fila de envio": o status da integração e as submissões por situação, da mais antiga à mais nova, com
 * "Carregar mais" pelo cursor. "Reenviar" e "Descartar" só existem nas `FAILED` e `INVALID` e com
 * `fnrh.submissions.manage`; o sucesso troca a linha pela resposta, o `409` mostra a mensagem em pt-BR e relê a página,
 * e o segundo disparo da mesma linha enquanto a primeira corre não manda nada. A resposta de uma leitura superada é
 * descartada.
 */
@Suppress("TooManyFunctions") // uma função por ação da tela
class FnrhQueueState(
    private val source: FnrhSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val canManage = FNRH_SUBMISSIONS_MANAGE in permissions
    private var generation = 0
    private var closed = false
    private var zone: ZoneId? = null
    private var cursor: String? = null
    private val busy = mutableSetOf<String>()

    var status by mutableStateOf<FnrhStatusView?>(null)
        private set
    var statusError by mutableStateOf<String?>(null)
        private set
    var filter by mutableStateOf<FnrhSubmissionStatus?>(null)
        private set
    var rows by mutableStateOf<List<FnrhQueueRow>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** O envio cujo descarte espera a confirmação. */
    var pendingDismissal by mutableStateOf<String?>(null)
        private set

    /** O aviso da última ação recusada (por exemplo, o `409`). */
    var notice by mutableStateOf<String?>(null)
        private set

    init {
        reload()
    }

    /** Relê o status e a primeira página da situação escolhida. */
    fun reload() {
        if (closed) return
        val mine = ++generation
        loading = true
        error = null
        statusError = null
        ownScope.launch { readAll(mine) }
    }

    fun chooseFilter(choice: FnrhSubmissionStatus?) {
        filter = choice
        notice = null
        reload()
    }

    /** A próxima página da mesma situação. */
    fun loadMore() {
        val next = cursor
        if (closed || loading || next == null) return
        val mine = ++generation
        loading = true
        error = null
        ownScope.launch { readPage(mine, next, append = true) }
    }

    /** Devolve o envio à fila de envio. */
    fun retry(id: String) = act(id) { source.retry(id) }

    /** Pede a confirmação de descartar: o descarte é terminal. A tela chama este; [dismiss] age direto. */
    fun requestDismiss(id: String) {
        val allowed = canManage && !closed && rows.any { it.id == id && it.canAct }
        if (!allowed) return
        notice = null
        pendingDismissal = id
    }

    fun cancelDismissal() {
        pendingDismissal = null
    }

    /** Descarta o envio que a pessoa confirmou. */
    fun confirmDismissal() {
        val id = pendingDismissal ?: return
        pendingDismissal = null
        dismiss(id)
    }

    /** Descarta o envio. */
    fun dismiss(id: String) = act(id) { source.dismiss(id) }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "FnrhQueueState(rows=${rows.size}, loading=$loading)"

    private fun act(
        id: String,
        call: suspend () -> FnrhSubmissionResponse,
    ) {
        val allowed = canManage && !closed && rows.any { it.id == id && it.canAct }
        if (!allowed || !busy.add(id)) return
        notice = null
        ownScope.launch {
            try {
                val response = call()
                currentCoroutineContext().ensureActive()
                rows = rows.map { if (it.id == id) rowOf(response) else it }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                val failure = e.asApiError()
                notice = failure.userMessage
                if (failure.isConflict()) reload()
            } finally {
                busy.remove(id)
            }
        }
    }

    private suspend fun readAll(mine: Int) {
        try {
            val at = hotelZone()
            val read = source.status()
            currentCoroutineContext().ensureActive()
            if (mine == generation) status = fnrhStatusView(read, at)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            if (mine == generation) statusError = e.asApiError().userMessage
        }
        readPage(mine, null, append = false)
    }

    private suspend fun readPage(
        mine: Int,
        from: String?,
        append: Boolean,
    ) {
        try {
            val page = source.submissions(filter, from, PAGE_SIZE)
            currentCoroutineContext().ensureActive()
            if (mine != generation) return
            val fresh = page.items.map(::rowOf)
            rows = if (append) rows + fresh else fresh
            cursor = page.nextCursor
            hasMore = page.nextCursor != null
            loading = false
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            if (mine != generation) return
            error = e.asApiError().userMessage
            loading = false
        }
    }

    private fun rowOf(item: FnrhSubmissionResponse): FnrhQueueRow =
        FnrhQueueRow(
            id = item.id.toString(),
            reservationId = item.reservationId.toString(),
            reservationCode = item.reservationCode,
            summary =
                FnrhText.submission(
                    item.operation,
                    item.status,
                    item.attempts,
                    (item.lastFailure as? Option.Some)?.value,
                ),
            errors = item.errors.map { FnrhText.error(it.field, it.code) }.distinct(),
            canAct = canManage && item.status in ACTIONABLE,
        )

    /** O fuso do hotel, lido uma vez com sucesso; sem ele, o do computador. */
    private suspend fun hotelZone(): ZoneId? {
        zone?.let { return it }
        return readOr(null) { source.hotelZone() }?.also { zone = it } ?: ZoneId.systemDefault()
    }

    private fun ApiError.isConflict(): Boolean =
        this is ApiError.Problem && status == HTTP_CONFLICT && code in CONFLICT_CODES
}

/** O status da integração em texto de pessoa, com as datas no fuso do hotel. */
internal fun fnrhStatusView(
    read: FnrhStatusResponse,
    at: ZoneId?,
): FnrhStatusView =
    FnrhStatusView(
        integration = FnrhText.integration(read.configured, read.enabled),
        environment = FnrhText.environment(read.environment),
        lastSuccess = FnrhText.lastSuccess((read.lastSuccessAt as? Option.Some)?.value, at),
        lastFailure =
            FnrhText.lastFailure(
                (read.lastFailureAt as? Option.Some)?.value,
                (read.lastFailureOutcome as? Option.Some)?.value,
                at,
            ),
    )
