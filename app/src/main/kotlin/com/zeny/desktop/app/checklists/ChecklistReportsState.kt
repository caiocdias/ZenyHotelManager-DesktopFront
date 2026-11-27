package com.zeny.desktop.app.checklists

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.rooms.TO_BEFORE_FROM
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.FailedItem
import com.zeny.desktop.core.facade.LocationHistoryEntry
import com.zeny.desktop.core.facade.ReportPeriod
import com.zeny.desktop.core.facade.TemplateCompliance
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val REPORTS_READ = "checklists.reports.read"
private const val ROOMS_READ = "rooms.status.read"
private const val PERIOD_INVALID = "CHECKLIST_REPORT_PERIOD_INVALID"

/** O período padrão: os 30 dias que terminam na data operacional, inclusive. */
private const val DEFAULT_DAYS_BEFORE = 29L

/** Uma linha da conformidade, com os números do servidor como vieram; o nome do modelo fica fora do [toString]. */
data class ComplianceLine(
    val template: String,
    val executions: String,
    val ok: String,
    val notOk: String,
    val notApplicable: String,
    val rate: String,
    val bar: Float,
) {
    override fun toString(): String = "ComplianceLine(executions=$executions, rate=$rate)"
}

/** Um item reprovado: o rótulo, o modelo, as reprovações e a taxa; os nomes ficam fora do [toString]. */
data class FailedLine(
    val item: String,
    val template: String,
    val failures: String,
    val rate: String,
) {
    override fun toString(): String = "FailedLine(failures=$failures, rate=$rate)"
}

/** Uma execução no histórico da UH; o modelo, o executor e o id ficam fora do [toString]. */
data class HistoryLine(
    val executionId: String,
    val date: String,
    val template: String,
    val situation: String,
    val executor: String,
    val rate: String,
) {
    override fun toString(): String = "HistoryLine(situation=$situation, rate=$rate)"
}

/** Um relatório da aba: as linhas, a leitura em voo, a falha e o vazio (a leitura chegou sem linhas). */
class ReportSection<T> internal constructor() {
    var lines by mutableStateOf<List<T>>(emptyList())
        internal set
    var loading by mutableStateOf(false)
        internal set
    var error by mutableStateOf<ApiError?>(null)
        internal set
    internal var loaded by mutableStateOf(false)
    internal var generation = 0

    val empty: Boolean
        get() = loaded && !loading && error == null && lines.isEmpty()

    override fun toString(): String = "ReportSection(lines=${lines.size}, loading=$loading, error=${error != null})"
}

/**
 * A aba "Relatórios" da área "Checklists", que existe com `checklists.reports.read` ([offered]). O período ([from] e
 * [to], dd/mm/aaaa) é comum aos três relatórios; ao abrir pela primeira vez, ele vira os 30 dias que terminam na data
 * operacional. [open] (a aba aberta) e [apply] ("Aplicar") leem a conformidade e os itens mais reprovados, e o
 * histórico da UH escolhida ([selectRoom]); antes da escolha, o histórico não é lido. A data ilegível e o período
 * invertido ficam no campo, sem ir à rede; o `400 CHECKLIST_REPORT_PERIOD_INVALID` vira a [message] do catálogo.
 * Cada relatório tem o seu "Tentar de novo"; a resposta de uma leitura superada é descartada; "Carregar mais" do
 * histórico segue a UH e o período mostrados e não repete linhas. As UHs vêm com `rooms.status.read`
 * ([canChooseRoom]); o executor, pelos [authors] da área. Os números são os do servidor, sem recálculo. [close]
 * cancela o que voa.
 */
@Suppress("TooManyFunctions") // as ações da aba: abrir, aplicar, escolher a UH, paginar e um "Tentar de novo" por parte
class ChecklistReportsState(
    private val source: ChecklistsSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val authors: AuthorNames,
) {
    val offered = REPORTS_READ in permissions
    val canChooseRoom = offered && ROOMS_READ in permissions

    /** O texto digitado em "De" e "Até" (dd/mm/aaaa); em branco não limita. */
    var from by mutableStateOf("")
    var to by mutableStateOf("")
    var fromError by mutableStateOf<String?>(null)
        private set
    var toError by mutableStateOf<String?>(null)
        private set

    /** O período recusado pelo servidor, já em pt-BR. */
    var message by mutableStateOf<String?>(null)
        private set

    val compliance = ReportSection<ComplianceLine>()
    val failed = ReportSection<FailedLine>()
    val history = ReportSection<HistoryLine>()

    var rooms by mutableStateOf<List<RoomChoice>>(emptyList())
        private set
    var roomsLoading by mutableStateOf(false)
        private set
    var roomsError by mutableStateOf<ApiError?>(null)
        private set
    var room by mutableStateOf<RoomChoice?>(null)
        private set

    private var historyCursor by mutableStateOf<String?>(null)
    private var shownHistory: Pair<RoomChoice, ReportPeriod>? = null
    private var applied: ReportPeriod? = null
    private var zone: ZoneId? = null
    private var starting = false
    private var closed = false

    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    val historyHasMore: Boolean
        get() = historyCursor != null

    /** A aba foi aberta: na primeira vez, o período padrão; depois, o período dos campos. Lê as UHs uma vez. */
    fun open() {
        if (!offered || closed) return
        apply()
        if (canChooseRoom && rooms.isEmpty() && !roomsLoading) loadRooms()
    }

    /** "Aplicar": o período dos campos, ou a recusa no campo sem ir à rede. */
    fun apply() {
        if (!offered || closed) return
        if (zone == null) start() else checkedPeriod()?.let(::read)
    }

    /** Escolhe a UH do histórico, pelo índice em [rooms], e lê a primeira página no período aplicado. */
    fun selectRoom(index: Int) {
        val chosen = rooms.getOrNull(index)?.takeUnless { closed } ?: return
        room = chosen
        history.lines = emptyList()
        history.loaded = false
        historyCursor = null
        applied?.let { readHistory(chosen, it, null) }
    }

    fun loadMoreHistory() {
        val (shownRoom, period) = shownHistory?.takeUnless { closed || history.loading } ?: return
        historyCursor?.let { readHistory(shownRoom, period, it) }
    }

    fun retryCompliance() = retry { readCompliance(it) }

    fun retryFailed() = retry { readFailed(it) }

    fun retryHistory() =
        retry { period ->
            room?.let { readHistory(it, period, null) }
        }

    fun retryRooms() {
        if (canChooseRoom && !closed) loadRooms()
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String =
        "ChecklistReportsState(offered=$offered, compliance=$compliance, failed=$failed, history=$history)"

    /** Sem a data operacional ainda, o "Tentar de novo" recomeça a aba; com ela, relê a parte no período aplicado. */
    private fun retry(read: (ReportPeriod) -> Unit) {
        if (!offered || closed) return
        val period = applied
        if (zone == null || period == null) start() else read(period)
    }

    private fun read(period: ReportPeriod) {
        message = null
        applied = period
        readCompliance(period)
        readFailed(period)
        room?.let { readHistory(it, period, null) }
    }

    /** A data operacional (e o fuso) uma vez: o período padrão vai para os campos e os relatórios são lidos. */
    private fun start() {
        if (starting) return
        starting = true
        compliance.loading = true
        failed.loading = true
        compliance.error = null
        failed.error = null
        ownScope.launch {
            try {
                val day = source.businessDay()
                val period = ReportPeriod(BusinessDate(day.date.value.minusDays(DEFAULT_DAYS_BEFORE)), day.date)
                zone = day.zone
                from = DateInput.format(checkNotNull(period.from))
                to = DateInput.format(day.date)
                read(period)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                val error = e as? ApiError ?: ApiError.Network(e)
                compliance.error = error
                failed.error = error
                compliance.loading = false
                failed.loading = false
            } finally {
                starting = false
            }
        }
    }

    private fun readCompliance(period: ReportPeriod) =
        readFirst(compliance) {
            source.compliance(period).map(::complianceLine)
        }

    private fun readFailed(period: ReportPeriod) =
        readFirst(failed) {
            source.failedItems(period).map(::failedLine)
        }

    /** Lê a [section] inteira de novo: as linhas do pedido anterior saem na hora. */
    private fun <T> readFirst(
        section: ReportSection<T>,
        call: suspend () -> List<T>,
    ) {
        section.lines = emptyList()
        section.loaded = false
        launchRead(section, firstPage = true, call) { section.lines = it }
    }

    /** Sem [cursor], a primeira página da [chosen], que substitui as linhas; com ele, acrescenta as que faltam. */
    private fun readHistory(
        chosen: RoomChoice,
        period: ReportPeriod,
        cursor: String?,
    ) {
        if (cursor == null) {
            history.lines = emptyList()
            history.loaded = false
            historyCursor = null
        }
        launchRead(history, firstPage = cursor == null, {
            val page = source.locationHistory(chosen.id, period, cursor)
            page.items.map { historyLine(it) } to page.nextCursor
        }) { (read, next) ->
            val known = history.lines.map { it.executionId }.toSet()
            history.lines = history.lines + read.filter { it.executionId !in known }.distinctBy { it.executionId }
            historyCursor = next
            shownHistory = chosen to period
        }
    }

    /** A leitura da [section]: a resposta de um pedido superado (outro já saiu depois) é descartada. */
    private fun <R> launchRead(
        section: ReportSection<*>,
        firstPage: Boolean,
        call: suspend () -> R,
        show: (R) -> Unit,
    ) {
        val mine = ++section.generation
        section.loading = true
        if (firstPage) section.error = null
        ownScope.launch {
            try {
                val result = call()
                if (mine != section.generation) return@launch
                show(result)
                section.loaded = true
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine != section.generation) return@launch
                fail(section, e as? ApiError ?: ApiError.Network(e))
            }
            section.loading = false
        }
    }

    /** O período recusado pelo servidor é a [message], comum aos relatórios; o resto é a falha da parte. */
    private fun fail(
        section: ReportSection<*>,
        error: ApiError,
    ) {
        if ((error as? ApiError.Problem)?.code == PERIOD_INVALID) {
            message = error.userMessage
        } else {
            section.error = error
        }
    }

    private fun loadRooms() {
        roomsLoading = true
        roomsError = null
        ownScope.launch {
            try {
                rooms = source.rooms()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                roomsError = e as? ApiError ?: ApiError.Network(e)
            }
            roomsLoading = false
        }
    }

    /** O período dos campos, ou `null` com a recusa no campo. */
    private fun checkedPeriod(): ReportPeriod? {
        val start = DateInput.parse(from)
        val end = DateInput.parse(to)
        fromError = (start as? InputResult.Invalid)?.message
        toError = (end as? InputResult.Invalid)?.message
        val startDate = (start as? InputResult.Valid)?.value
        val endDate = (end as? InputResult.Valid)?.value
        if (startDate != null && endDate != null && endDate.value.isBefore(startDate.value)) toError = TO_BEFORE_FROM
        return if (fromError == null && toError == null) ReportPeriod(startDate, endDate) else null
    }

    private suspend fun historyLine(entry: LocationHistoryEntry): HistoryLine =
        HistoryLine(
            executionId = entry.executionId,
            date = ReceptionText.instant(entry.referenceAt, zone) ?: ChecklistText.NO_DATE,
            template = entry.templateName,
            situation = ChecklistText.situation(entry.status),
            executor = entry.executorId?.let { authors.authorOf(it) } ?: ChecklistText.NO_EXECUTOR,
            rate = ChecklistText.rate(entry.rate),
        )
}

private fun complianceLine(row: TemplateCompliance): ComplianceLine =
    ComplianceLine(
        template = row.templateName,
        executions = row.executions.toString(),
        ok = row.ok.toString(),
        notOk = row.notOk.toString(),
        notApplicable = row.notApplicable.toString(),
        rate = ChecklistText.rate(row.rate),
        bar = ChecklistText.bar(row.rate),
    )

private fun failedLine(item: FailedItem): FailedLine =
    FailedLine(
        item = item.itemLabel,
        template = item.templateName,
        failures = item.notOk.toString(),
        rate = ChecklistText.rate(item.failureRate),
    )
