package com.zeny.desktop.app.reports

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.DayPanelRooms
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.core.facade.ExportRequest
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.export.ExportSaveResult
import com.zeny.desktop.design.export.FileExport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

const val DEFAULT_DAYS = 7
const val MIN_DAYS = 1
const val MAX_DAYS = 30

/** O painel como a tela o mostra: a data operacional, os [days] pedidos, as UHs de hoje e uma linha por dia. */
data class DayPanelView(
    val businessDate: BusinessDate,
    val days: Int,
    val rooms: DayPanelRooms,
    val lines: List<String>,
)

/**
 * O painel do dia: lê ao nascer e ao trocar os [days] (1 a 30, padrão 7) ou em [refresh]; a resposta de uma leitura
 * superada é descartada. Com o [export], "Salvar CSV" e "Salvar XLSX" ([save]) pedem a exportação do que está à vista
 * (mesmos dias), abrem o "Salvar como…" com `painel-do-dia-<data>.<ext>` e avisam onde o arquivo ficou; sem ele, o
 * painel não exporta. [close] cancela o que voa.
 */
class DayPanelState(
    private val source: ReportsSource,
    scope: CoroutineScope,
    private val export: FileExport? = null,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var generation = 0
    private var closed = false

    var days by mutableIntStateOf(DEFAULT_DAYS)
        private set

    var view by mutableStateOf<DayPanelView?>(null)
        private set

    var loading by mutableStateOf(false)
        private set

    /** A falha da leitura em pt-BR, ou `null`. */
    var error by mutableStateOf<String?>(null)
        private set

    val canExport: Boolean get() = export != null

    /** Há uma exportação em curso (o pedido ao servidor ou o "Salvar como…"). */
    var saving by mutableStateOf(false)
        private set

    var savedMessage by mutableStateOf<String?>(null)
        private set

    var exportError by mutableStateOf<String?>(null)
        private set

    init {
        refresh()
    }

    /** Troca os dias (limitados a 1..30) e lê de novo. */
    fun selectDays(value: Int) {
        days = value.coerceIn(MIN_DAYS, MAX_DAYS)
        refresh()
    }

    fun refresh() {
        if (closed) return
        val mine = ++generation
        val asked = days
        loading = true
        error = null
        ownScope.launch {
            try {
                val panel = source.dayPanel(asked)
                currentCoroutineContext().ensureActive()
                if (mine == generation) {
                    view = DayPanelView(panel.businessDate, asked, panel.rooms, panel.days.map(ReportsText::dayLine))
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) {
                    view = null
                    error = (e as? ApiError ?: ApiError.Network(e)).userMessage
                }
            } finally {
                if (mine == generation) loading = false
            }
        }
    }

    /** Exporta o painel à vista no [format]; sem painel, sem exportação ou com uma em curso, nada faz. */
    fun save(format: ExportFormat) {
        val target = export
        val shown = view
        val unavailable = closed || saving
        if (target == null || shown == null || unavailable) return
        saving = true
        savedMessage = null
        exportError = null
        ownScope.launch {
            try {
                val file = source.export(ExportRequest.DayPanel(shown.days), format)
                val name = "${ReportsText.DAY_PANEL_FILE_NAME}-${shown.businessDate.toApi()}.${format.extension}"
                when (val result = target.save(file.bytes, name)) {
                    is ExportSaveResult.Saved -> savedMessage = ReportsText.saved(result.folder)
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

    override fun toString(): String = "DayPanelState(days=$days, loaded=${view != null}, loading=$loading)"
}
