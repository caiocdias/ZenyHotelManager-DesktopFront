package com.zeny.desktop.app.endofday

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.EndOfDayRun
import com.zeny.desktop.core.facade.RunIssue
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.types.BusinessDate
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
private const val FAILED = "FAILED"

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

/**
 * A execução aberta: o título (a linha da lista), as etapas na ordem do servidor, as pendências carregadas e se ela
 * pode ser retomada (só a `FAILED`).
 */
data class RunDetailView(
    val id: String,
    val version: Long,
    val title: String,
    val steps: List<String>,
    val issues: List<RunIssueLine>,
    val issuesHasMore: Boolean,
    val resumable: Boolean = false,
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
 *   página relida também mantém a linha de versão maior já mostrada e, se traz a execução aberta numa versão maior
 *   que a do detalhe, leva o detalhe a ela (uma execução já lida, como a resposta do disparo, só vale no detalhe se
 *   a linha não for mais nova; senão a execução é relida);
 * - o primeiro `ready` da assinatura, o `reset` e o [retry] ("Tentar de novo") releem a lista e o detalhe aberto,
 *   sem escrever nada (o primeiro `ready` cobre o evento publicado antes de o stream ficar pronto);
 * - a resposta do detalhe de uma execução que deixou de ser a aberta é descartada, e a de uma página superada também;
 * - o [error] é o da lista ou, sem ele, o do detalhe; a releitura da lista que dá certo limpa o da lista, e a do
 *   detalhe aberto, o do detalhe;
 * - cada `endofday.run`, o `reset` e o primeiro `ready` também relêem a data operacional, que fecha a confirmação
 *   aberta numa data outra.
 *
 * "Fechar o dia" ([askStart], [confirmStart], [cancelStart]) e "Retomar" ([resume], só na execução aberta `FAILED`)
 * ficam no [EndOfDayWrites], com o [approval] da sessão (nulo fora da casca); a execução disparada abre no detalhe e
 * segue pelo tópico. Na casca, as escritas são as da [session]: sair da área não cancela a que voa, e a aba que nasce
 * na volta mostra o resultado dela (ou segue ocupada até ele); sem a [session], são da aba e fecham com ela.
 *
 * Os instantes vão no fuso do hotel, lido uma vez com sucesso (sem ele, "—"). As mutações correm no escopo da UI.
 * [close] cancela a assinatura e o que voa.
 */
@Suppress("TooManyFunctions") // as ações da tela e um passo por regra das releituras
class EndOfDayRunsState(
    private val source: EndOfDaySource,
    private val scope: CoroutineScope,
    permissions: Set<String>,
    approval: ApprovalCoordinator? = null,
    session: EndOfDaySession? = null,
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

    /** A data cuja execução a próxima primeira página relida abre, depois de uma escrita (qualquer releitura serve). */
    private var openDateOnReload: BusinessDate? = null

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

    private val writesHost = WritesHost()

    /** As da [session], que sobrevivem a esta aba, ou, sem ela (fora da casca), as da própria aba. */
    private val writes = session?.writes ?: EndOfDayWrites(source, ownScope, approval)

    /** O texto da confirmação de "Fechar o dia", com a data que vai ao servidor; nulo com o diálogo fechado. */
    val confirmation: String? get() = writes.confirming?.let(EndOfDayText::confirmStart)

    /** "Fechar o dia" ou "Retomar" em voo (ou a data da confirmação sendo lida): os botões ficam desabilitados. */
    val writing: Boolean get() = writes.busy

    /** O aviso da última escrita (`eod-write-error`). */
    val writeMessage: String? get() = writes.message

    /** A execução aberta falhou: "Retomar" aparece. */
    val canResume: Boolean get() = detail?.takeIf { it.id == openId }?.resumable == true

    init {
        if (reads) {
            ownScope.launch { listen() }
            reloadList()
        }
        // Depois da primeira leitura: o que uma escrita terminada sem aba pediu vale sobre ela.
        writes.attach(writesHost)
    }

    /** Abre a execução [runId]; a leitura da que estava aberta é cancelada. */
    fun open(runId: String) {
        if (closed || !reads) return
        openDateOnReload = null
        resetDetail()
        openId = runId
        readDetail(runId, onlyNewer = false)
    }

    fun closeDetail() {
        openDateOnReload = null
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

    /** "Fechar o dia": relê a data operacional e abre a confirmação com ela. */
    fun askStart() {
        if (!closed && reads) writes.askStart()
    }

    /** Envia a data mostrada na confirmação, se ela ainda for a data operacional. */
    fun confirmStart() {
        if (!closed && reads) writes.confirmStart()
    }

    fun cancelStart() = writes.cancelStart()

    /** "Retomar" a execução aberta, se ela falhou. */
    fun resume() {
        val runId = openId
        if (closed || runId == null || !canResume) return
        writes.resume(runId)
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
        writes.detach(writesHost)
    }

    override fun toString(): String =
        "EndOfDayRunsState(runs=${runs?.size}, openId=$openId, loading=$loading, error=${error != null})"

    private fun reloadAll() {
        reloadList()
        openId?.let { readDetail(it, onlyNewer = false) }
    }

    /**
     * Relê a primeira página; a lista à vista fica até a nova chegar, e uma página da lista antiga é descartada. A
     * primeira página que chega com uma data a abrir pendente abre a execução dessa data, se ela estiver lá.
     */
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
                    val ofDate = openDateOnReload?.let { date -> items.firstOrNull { it.businessDate == date } }
                    openDateOnReload = null
                    ofDate?.let { open(it.id) } ?: followNewerInList(items)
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
     * Lê a execução [runId] (ou usa a [known], já lida, se a linha da lista não trouxer uma versão maior) e a primeira
     * página das pendências dela e mostra no detalhe se ela ainda é a aberta e se a versão é maior que a mostrada (ou,
     * fora do tópico, não menor).
     */
    private fun readDetail(
        runId: String,
        onlyNewer: Boolean,
        known: EndOfDayRun? = null,
    ) {
        detailScope.launch {
            try {
                val listed = runs?.firstOrNull { it.id == runId }?.version
                val run = known?.takeUnless { listed != null && listed > it.version } ?: source.run(runId)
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
                        resumable = run.status == FAILED,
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
                if (firstReady) {
                    reloadAll()
                    writes.refreshBusinessDate()
                }
            }

            RealtimeEvent.Reset -> {
                reloadAll()
                writes.refreshBusinessDate()
            }

            is RealtimeEvent.Message -> {
                if (event.topic == END_OF_DAY_TOPIC && event.type == RUN_EVENT) {
                    onRunChanged(event.id)
                    writes.refreshBusinessDate()
                }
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
            listError = null
            showRun(run, onlyNewer = true)
        }
    }

    /** A página relida traz a execução aberta numa versão maior que a do detalhe: o detalhe passa a ela. */
    private fun followNewerInList(items: List<EndOfDayRun>) {
        val shown = detail ?: return
        val newer = items.firstOrNull { it.id == shown.id && it.version > shown.version } ?: return
        if (openId == newer.id) readDetail(newer.id, onlyNewer = true, known = newer)
    }

    /** A execução [run] já lida: na linha, se a versão for maior, e no detalhe aberto, pela regra de [readDetail]. */
    private suspend fun showRun(
        run: EndOfDayRun,
        onlyNewer: Boolean,
    ) {
        val line = lineOf(run, hotelZone())
        currentCoroutineContext().ensureActive()
        runs = runs?.map { if (it.id == run.id && run.version > it.version) line else it }
        if (openId == run.id) readDetail(run.id, onlyNewer, known = run)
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

    /** O que o [EndOfDayWrites] pede à aba depois de uma escrita. */
    private inner class WritesHost : EndOfDayRunsHost {
        override fun showStarted(run: EndOfDayRun) {
            if (closed) return
            reloadList()
            resetDetail()
            openId = run.id
            readDetail(run.id, onlyNewer = false, known = run)
        }

        override fun showResumed(run: EndOfDayRun) {
            if (!closed) ownScope.launch { showRun(run, onlyNewer = false) }
        }

        override fun openRun(runId: String) {
            if (closed) return
            reloadList()
            open(runId)
        }

        override fun openRunOf(date: BusinessDate) {
            if (closed) return
            openDateOnReload = date
            reloadList()
        }

        override fun rereadRun(runId: String) {
            if (!closed) onRunChanged(runId)
        }
    }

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
