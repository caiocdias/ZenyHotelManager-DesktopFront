package com.zeny.desktop.app.rooms

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.RoomStatusChangeResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

internal const val NO_TIME = "—"

/** Uma mudança do histórico como o painel a mostra: tudo em pt-BR, o autor pelo nome e a hora no fuso do hotel. */
data class HistoryLine(
    val id: String,
    val field: String,
    val change: String,
    val origin: String,
    val author: String,
    val at: String,
) {
    override fun toString(): String = "HistoryLine(id=$id)"
}

/**
 * O histórico de status da UH aberta no painel, da mudança mais recente à mais antiga: lê a primeira página ao nascer
 * e, a cada versão mais nova que [onStatus] recebe do mapa, relê a primeira página; a resposta de uma leitura mais
 * velha é descartada. [more] traz a página seguinte sem repetir linhas. A falha não derruba o painel: fica em
 * [error], e [retry] repete a leitura que falhou. Sem o fuso do hotel, a hora aparece como [NO_TIME]. Como o
 * `RoomActionsState`: as mutações correm no escopo da UI, e [close] cancela a leitura em voo.
 */
class RoomHistoryState(
    private val source: RoomsSource,
    scope: CoroutineScope,
    private val roomId: String,
    private val authors: AuthorNames,
) {
    var lines by mutableStateOf<List<HistoryLine>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set

    /** O texto da falha da última leitura, já em pt-BR. */
    var error by mutableStateOf<String?>(null)
        private set

    private var nextCursor by mutableStateOf<String?>(null)
    private var failedCursor: String? = null
    private var generation = 0
    private var knownVersion: Long? = null
    private var zone: ZoneId? = null
    private var closed = false

    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    /** Há página seguinte e nenhuma leitura em voo nem falha à espera do "Tentar de novo". */
    val hasMore: Boolean
        get() = nextCursor != null && !loading && error == null

    init {
        load(null)
    }

    /** A versão do mapa; mais nova que a conhecida, a UH mudou e o histórico relê a primeira página. */
    fun onStatus(status: RoomStatusResponse) {
        if (closed) return
        val known = knownVersion
        if (known != null && status.version <= known) return
        knownVersion = status.version
        if (known != null) load(null)
    }

    fun more() {
        val cursor = nextCursor
        if (!hasMore || cursor == null) return
        load(cursor)
    }

    /** Repete a leitura que falhou: a primeira página ou a seguinte. */
    fun retry() {
        if (closed || error == null || loading) return
        load(failedCursor)
    }

    /** O painel saiu de cena ou mudou de UH: cancela a leitura em voo. */
    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "RoomHistoryState(roomId=$roomId, lines=${lines.size})"

    /** Sem [cursor], a primeira página, que substitui as linhas e vence toda leitura anterior. */
    private fun load(cursor: String?) {
        if (cursor == null) generation++
        val mine = generation
        loading = true
        error = null
        ownScope.launch {
            try {
                val page = source.historyPage(roomId, cursor)
                val zone = hotelZone()
                val read = page.items.map { line(it, zone) }
                if (mine != generation) return@launch
                lines = if (cursor == null) read else lines + read.filter { new -> lines.none { it.id == new.id } }
                nextCursor = page.nextCursor
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine != generation) return@launch
                error = (e as? ApiError ?: ApiError.Network(e)).userMessage
                failedCursor = cursor
            }
            loading = false
        }
    }

    private suspend fun line(
        change: RoomStatusChangeResponse,
        zone: ZoneId?,
    ) = HistoryLine(
        id = change.id.toString(),
        field = historyFieldLabel(change.field),
        change =
            "${historyValueLabel(change.field, change.from.valueOrNull())} → " +
                historyValueLabel(change.field, change.to.valueOrNull()),
        origin = historySourceLabel(change.source),
        author = authors.authorOf(change.changedBy.valueOrNull()?.toString()),
        at = ReceptionText.instant(change.changedAt, zone) ?: NO_TIME,
    )

    /** O fuso do hotel, lido uma vez com sucesso; a falha deixa a hora como [NO_TIME] e tenta na próxima leitura. */
    private suspend fun hotelZone(): ZoneId? {
        zone?.let { return it }
        return try {
            source.businessDay().zone.also { zone = it }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }
    }
}

private fun <T> Option<T?>.valueOrNull(): T? = (this as? Option.Some)?.value
