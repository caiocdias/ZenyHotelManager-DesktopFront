package com.zeny.desktop.app.reports

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.core.facade.ExportRequest
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.export.ExportSaveResult
import com.zeny.desktop.design.export.FileExport
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Um relatório [view] lido para o período de [from] a [to]. */
private class Shown<V>(
    val from: BusinessDate,
    val to: BusinessDate,
    val view: V,
)

/** O que muda de um relatório de período para outro: o prefixo do arquivo, a leitura e o pedido de exportação. */
class PeriodReportKind<V : Any>(
    val filePrefix: String,
    val load: suspend (BusinessDate, BusinessDate) -> V,
    val request: (BusinessDate, BusinessDate) -> ExportRequest,
)

/**
 * Um relatório de período (governança ou manutenção): "De" e "Até" (dd/mm/aaaa) começam no primeiro dia do mês de
 * [today] até [today]; sem [today] os campos começam vazios e nada é lido. [apply] lê o período dos campos: data
 * ilegível fica no campo, sem pedido; fim antes do início e período acima de 366 dias vão ao servidor, que recusa com
 * `REPORT_PERIOD_INVALID` (a mensagem do catálogo vai em [error]). A resposta de uma leitura superada é descartada.
 * Com o [export], "Salvar CSV" e "Salvar XLSX" ([save]) exportam o período à vista e sugerem
 * `<prefixo>-<de>-a-<até>.<ext>`; sem ele, o relatório não exporta. [close] cancela o que voa.
 */
class PeriodReportState<V : Any> internal constructor(
    scope: CoroutineScope,
    today: BusinessDate?,
    private val export: FileExport?,
    private val kind: PeriodReportKind<V>,
    private val send: suspend (ExportRequest, ExportFormat) -> ByteArray,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var generation = 0
    private var closed = false
    private var shown by mutableStateOf<Shown<V>?>(null)
    private var base: BusinessDate? = today

    /** O texto de "De" e de "Até" (dd/mm/aaaa). */
    var from by mutableStateOf(monthStart(today))
    var to by mutableStateOf(today?.let(DateInput::format).orEmpty())
    var fromError by mutableStateOf<String?>(null)
        private set
    var toError by mutableStateOf<String?>(null)
        private set

    /** O relatório do período à vista; `null` antes da leitura ou na falha. */
    val view: V? get() = shown?.view

    var loading by mutableStateOf(false)
        private set

    /** A falha da leitura em pt-BR (a do período recusado inclusive), ou `null`. */
    var error by mutableStateOf<String?>(null)
        private set

    val canExport: Boolean get() = export != null

    private val blocked: Boolean get() = closed || saving

    /** Há uma exportação em curso (o pedido ao servidor ou o "Salvar como…"). */
    var saving by mutableStateOf(false)
        private set

    var savedMessage by mutableStateOf<String?>(null)
        private set

    var exportError by mutableStateOf<String?>(null)
        private set

    init {
        if (today != null) apply()
    }

    /**
     * A data operacional do topo chegou ou mudou: se "De" e "Até" ainda são o período padrão (ou nenhum), passam para
     * o novo e o relatório é lido; o que a pessoa digitou fica como está.
     */
    fun followToday(today: BusinessDate?) {
        if (closed || today == null || today == base) return
        val untouched = from == monthStart(base) && to == base?.let(DateInput::format).orEmpty()
        base = today
        if (untouched) {
            from = monthStart(today)
            to = DateInput.format(today)
            apply()
        }
    }

    private fun monthStart(day: BusinessDate?): String =
        day?.let { DateInput.format(BusinessDate(it.value.withDayOfMonth(1))) }.orEmpty()

    /** Lê o período dos campos; uma data ilegível fica no campo e nada vai ao servidor. */
    fun apply() {
        if (closed) return
        val start = date(from)
        val end = date(to)
        fromError = if (start == null) ReportsText.INVALID_DATE else null
        toError = if (end == null) ReportsText.INVALID_DATE else null
        if (start != null && end != null) {
            read(start, end)
        } else {
            generation++
            loading = false
            shown = null
            error = null
        }
    }

    private fun date(text: String): BusinessDate? = (DateInput.parse(text) as? InputResult.Valid)?.value

    private fun read(
        start: BusinessDate,
        end: BusinessDate,
    ) {
        val mine = ++generation
        loading = true
        error = null
        ownScope.launch {
            try {
                val result = kind.load(start, end)
                currentCoroutineContext().ensureActive()
                if (mine == generation) shown = Shown(start, end, result)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) {
                    shown = null
                    error = (e as? ApiError ?: ApiError.Network(e)).userMessage
                }
            } finally {
                if (mine == generation) loading = false
            }
        }
    }

    /** Exporta o período à vista no [format]; sem relatório, sem exportação ou com uma em curso, nada faz. */
    fun save(format: ExportFormat) {
        val target = export
        val current = shown
        if (target == null || current == null || blocked) return
        saving = true
        savedMessage = null
        exportError = null
        ownScope.launch {
            try {
                val bytes = send(kind.request(current.from, current.to), format)
                val name = "${kind.filePrefix}-${current.from.toApi()}-a-${current.to.toApi()}.${format.extension}"
                when (val result = target.save(bytes, name)) {
                    is ExportSaveResult.Saved -> savedMessage = result.message
                    is ExportSaveResult.Failed -> exportError = result.message
                    ExportSaveResult.Cancelled -> Unit
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                exportError = (e as? ApiError ?: ApiError.Network(e)).userMessage
            } finally {
                saving = false
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "PeriodReportState(loaded=${shown != null}, loading=$loading)"
}

/** Os nomes de [read], ou vazio quando a leitura falha (403 inclusive): quem pede cai em "Não identificado". */
internal suspend fun namesOrEmpty(read: suspend () -> Map<String, String>): Map<String, String> =
    try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught") _: Exception,
    ) {
        emptyMap()
    }

internal fun Map<String, String>.nameOf(id: String): String = this[id] ?: ReportsText.NOT_IDENTIFIED
