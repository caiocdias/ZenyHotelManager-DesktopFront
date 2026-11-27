package com.zeny.desktop.app.endofday

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.EndOfDayRun
import com.zeny.desktop.core.facade.RunIssue
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.realtime.RealtimeEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val RUNS_READ = "endofday.runs.read"
private const val END_OF_DAY_TOPIC = "end-of-day"
private const val RUN_EVENT = "endofday.run"
private const val PAGE_LIMIT = 50

/** Uma execução na lista, com a [version] que a releitura pelo tópico compara. */
data class RunLine(
    val id: String,
    val version: Long,
    val text: String,
)

/** Uma pendência da execução; o texto (com a `message` do servidor) fica fora do `toString`. */
data class RunIssueLine(
    val id: String,
    val text: String,
) {
    override fun toString(): String = "RunIssueLine(id=$id)"
}

/** A execução aberta: o título (a linha da lista), as etapas na ordem do servidor e as pendências carregadas. */
data class RunDetailView(
    val id: String,
    val version: Long,
    val title: String,
    val steps: List<String>,
    val issues: List<RunIssueLine>,
    val issuesHasMore: Boolean,
) {
    override fun toString(): String =
        "RunDetailView(id=$id, version=$version, steps=${steps.size}, issues=${issues.size})"
}

/**
 * A aba "Execuções" do fechamento: a lista por data operacional (da mais nova para a mais antiga, "Carregar mais"
 * pelo cursor) e a execução aberta ([open]) com as etapas e as pendências dela ("Carregar mais" pelo cursor). Só com
 * `endofday.runs.read` nas [permissions] da casca ela lê e assina o tópico `end-of-day`:
 *
 * - um `endofday.run` de uma execução fora da lista relê a primeira página; de uma conhecida, relê a execução e só
 *   aplica a resposta (na linha e no detalhe aberto, com as pendências relidas) se a `version` for maior que a
 *   mostrada, de modo que releituras que voltam fora de ordem não trazem a versão mais velha de volta; a primeira
 *   página relida também mantém a linha de versão maior já mostrada;
 * - o primeiro `ready` da assinatura, o `reset` e o [retry] ("Tentar de novo") releem a lista e o detalhe aberto,
 *   sem escrever nada (o primeiro `ready` cobre o evento publicado antes de o stream ficar pronto);
 * - a resposta do detalhe de uma execução que deixou de ser a aberta é descartada, e a de uma página superada também;
 * - o [error] é o da lista ou, sem ele, o do detalhe; a releitura da lista que dá certo limpa o da lista, e a do
 *   detalhe aberto, o do detalhe.
 *
 * Os instantes vão no fuso do hotel, lido uma vez com sucesso (sem ele, "—"). As mutações correm no escopo da UI.
 * [close] cancela a assinatura e o que voa.
 */
@Suppress("TooManyFunctions") // as ações da tela e um passo por regra das releituras
class EndOfDayRunsState(
    private val source: EndOfDaySource,
    private val scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val reads = RUNS_READ in permissions
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var detailScope = newDetailScope()
    private var listPager: CursorPager<EndOfDayRun>? = null
    private var issuesPager: CursorPager<RunIssue>? = null
    private var issuesLoading = false
    private var zone: ZoneId? = null
    private var closed = false

    /** As execuções carregadas; nula até a primeira página chegar. */
    var runs by mutableStateOf<List<RunLine>?>(null)
        private set

    var hasMore by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)
        private set

    /** A execução aberta, desde o [open]; o [detail] chega depois. */
    var openId by mutableStateOf<String?>(null)
        private set

    var detail by mutableStateOf<RunDetailView?>(null)
        private set

    private var listError by mutableStateOf<ApiError?>(null)
    private var detailError by mutableStateOf<ApiError?>(null)

    /** A falha da última leitura da lista ou, sem ela, a do detalhe aberto. */
    val error: ApiError? get() = listError ?: detailError

    init {
        if (reads) {
            ownScope.launch { listen() }
            reloadList()
        }
    }

    /** Abre a execução [runId]; a leitura da que estava aberta é cancelada. */
    fun open(runId: String) {
        if (closed || !reads) return
        resetDetail()
        openId = runId
        readDetail(runId, onlyNewer = false)
    }

    fun closeDetail() {
        resetDetail()
        openId = null
    }

    /** A próxima página da lista; uma por vez. */
    fun loadMore() {
        val pager = listPager ?: return
        if (closed || loading || !pager.hasMore) return
        loading = true
        ownScope.launch {
            try {
                val items = pager.next()
                val shown = items.map { lineOf(it, hotelZone()) }
                currentCoroutineContext().ensureActive()
                if (pager === listPager) {
                    runs = runs.orEmpty() + shown
                    hasMore = pager.hasMore
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (pager === listPager) listError = apiErrorOf(e)
            } finally {
                if (pager === listPager) loading = false
            }
        }
    }

    /** A próxima página das pendências da execução aberta; uma por vez. */
    fun loadMoreIssues() {
        val pager = issuesPager ?: return
        if (closed || issuesLoading || !pager.hasMore) return
        issuesLoading = true
        detailScope.launch {
            try {
                val items = pager.next()
                val shown = items.map { RunIssueLine(it.id, EndOfDayText.issue(it, hotelZone())) }
                currentCoroutineContext().ensureActive()
                val current = detail
                if (pager === issuesPager && current != null) {
                    detail = current.copy(issues = current.issues + shown, issuesHasMore = pager.hasMore)
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (pager === issuesPager) detailError = apiErrorOf(e)
            } finally {
                if (pager === issuesPager) issuesLoading = false
            }
        }
    }

    /** "Tentar de novo": relê a lista e o detalhe aberto. */
    fun retry() {
        if (closed || !reads) return
        listError = null
        detailError = null
        reloadAll()
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String =
        "EndOfDayRunsState(runs=${runs?.size}, openId=$openId, loading=$loading, error=${error != null})"

    private fun reloadAll() {
        reloadList()
        openId?.let { readDetail(it, onlyNewer = false) }
    }

    /** Relê a primeira página; a lista à vista fica até a nova chegar, e uma página da lista antiga é descartada. */
    private fun reloadList() {
        val pager = CursorPager(PAGE_LIMIT) { cursor, limit -> source.runs(cursor, limit) }
        listPager = pager
        loading = true
        ownScope.launch {
            try {
                val items = pager.next()
                val shown = items.map { lineOf(it, hotelZone()) }
                currentCoroutineContext().ensureActive()
                if (pager === listPager) {
                    runs = newerOf(shown, runs.orEmpty())
                    hasMore = pager.hasMore
                    listError = null
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (pager === listPager) listError = apiErrorOf(e)
            } finally {
                if (pager === listPager) loading = false
            }
        }
    }

    /**
     * Lê a execução [runId] (ou usa a [known], já lida) e a primeira página das pendências dela e mostra no detalhe
     * se ela ainda é a aberta e se a versão é maior que a mostrada (ou, fora do tópico, não menor).
     */
    private fun readDetail(
        runId: String,
        onlyNewer: Boolean,
        known: EndOfDayRun? = null,
    ) {
        detailScope.launch {
            try {
                val run = known ?: source.run(runId)
                if (openId == runId) detailError = null
                if (!showsOver(run, onlyNewer)) return@launch
                val pager = CursorPager(PAGE_LIMIT) { cursor, limit -> source.issues(runId, cursor, limit) }
                val issues = pager.next()
                val zone = hotelZone()
                currentCoroutineContext().ensureActive()
                if (openId != runId || !showsOver(run, onlyNewer)) return@launch
                detail =
                    RunDetailView(
                        id = run.id,
                        version = run.version,
                        title = EndOfDayText.run(run, zone),
                        steps = run.steps.map { EndOfDayText.step(it, zone) },
                        issues = issues.map { RunIssueLine(it.id, EndOfDayText.issue(it, zone)) },
                        issuesHasMore = pager.hasMore,
                    )
                issuesPager = pager
                issuesLoading = false
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (openId == runId) detailError = apiErrorOf(e)
            }
        }
    }

    /** A execução [run] entra no detalhe aberto: é a aberta e não traz uma versão mais velha que a mostrada. */
    private fun showsOver(
        run: EndOfDayRun,
        onlyNewer: Boolean,
    ): Boolean {
        val shown = detail?.takeIf { it.id == run.id }
        return when {
            openId != run.id -> false
            shown == null -> true
            onlyNewer -> run.version > shown.version
            else -> run.version >= shown.version
        }
    }

    private suspend fun listen() {
        var readySeen = false
        try {
            source.events(setOf(END_OF_DAY_TOPIC)).collect { event ->
                val firstReady = event == RealtimeEvent.Ready && !readySeen
                if (event == RealtimeEvent.Ready) readySeen = true
                onEvent(event, firstReady)
            }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            // O fim da assinatura só tira o acompanhamento ao vivo; a aba segue.
            currentCoroutineContext().ensureActive()
        }
    }

    private fun onEvent(
        event: RealtimeEvent,
        firstReady: Boolean,
    ) {
        if (closed) return
        when (event) {
            RealtimeEvent.Ready -> {
                if (firstReady) reloadAll()
            }

            RealtimeEvent.Reset -> {
                reloadAll()
            }

            is RealtimeEvent.Message -> {
                if (event.topic == END_OF_DAY_TOPIC && event.type == RUN_EVENT) onRunChanged(event.id)
            }
        }
    }

    /** Execução fora da lista: relê a primeira página; conhecida: relê a execução, uma vez para a linha e o detalhe. */
    private fun onRunChanged(runId: String) {
        if (runs.orEmpty().none { it.id == runId }) {
            reloadList()
            if (openId == runId) readDetail(runId, onlyNewer = true)
            return
        }
        ownScope.launch {
            val run =
                try {
                    source.run(runId)
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    listError = apiErrorOf(e)
                    return@launch
                }
            val line = lineOf(run, hotelZone())
            currentCoroutineContext().ensureActive()
            runs = runs?.map { if (it.id == run.id && run.version > it.version) line else it }
            listError = null
            if (openId == runId) readDetail(runId, onlyNewer = true, known = run)
        }
    }

    private fun resetDetail() {
        detailScope.coroutineContext[Job]?.cancel()
        detailScope = newDetailScope()
        detail = null
        detailError = null
        issuesPager = null
        issuesLoading = false
    }

    private fun newDetailScope() = CoroutineScope(scope.coroutineContext + SupervisorJob(jobs))

    private fun lineOf(
        run: EndOfDayRun,
        zone: ZoneId?,
    ) = RunLine(run.id, run.version, EndOfDayText.run(run, zone))

    /** O fuso do hotel, lido uma vez com sucesso; a falha deixa os instantes como "—" e tenta na próxima leitura. */
    private suspend fun hotelZone(): ZoneId? {
        zone?.let { return it }
        return try {
            source.hotelZone().also { zone = it }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }
    }
}

private fun apiErrorOf(e: Exception): ApiError = e as? ApiError ?: ApiError.Network(e)

/** A primeira página relida, com a linha já mostrada no lugar da relida quando a mostrada tem versão maior. */
private fun newerOf(
    read: List<RunLine>,
    shown: List<RunLine>,
): List<RunLine> {
    val byId = shown.associateBy { it.id }
    return read.map { line -> byId[line.id]?.takeIf { it.version > line.version } ?: line }
}
