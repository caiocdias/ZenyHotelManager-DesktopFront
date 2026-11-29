package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.account.AccessText
import com.zeny.desktop.core.facade.PrintJob
import com.zeny.desktop.core.facade.PrintJobStatus
import com.zeny.desktop.core.facade.Printer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

/** Um trabalho da fila em texto de pessoa; [detail] explica a espera ou a falha. */
data class PrintJobRow(
    val id: String,
    val printerName: String,
    val document: String,
    val status: String,
    val detail: String?,
    val createdAt: String,
)

/**
 * A aba "Fila": os trabalhos de impressão dos mais novos aos mais antigos, com filtro por situação e impressora e
 * "Carregar mais" pelo cursor. Um trabalho `PENDING` diz que espera o agente (sem agente, fica assim; não é erro);
 * `FAILED` mostra o motivo. A resposta de uma leitura superada é descartada. Só leitura (`printing.jobs.read`).
 */
class PrintJobsState(
    private val source: PrintingSource,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var generation = 0
    private var closed = false
    private var cursor: String? = null
    private var zone: ZoneId? = null
    private var printersRead = true

    var printers by mutableStateOf<List<Printer>>(emptyList())
        private set
    var statusFilter by mutableStateOf<PrintJobStatus?>(null)
        private set
    var printerFilter by mutableStateOf<String?>(null)
        private set
    var rows by mutableStateOf<List<PrintJobRow>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    init {
        reload()
    }

    /** Relê a primeira página com os filtros de agora. */
    fun reload() {
        if (closed) return
        val mine = ++generation
        loading = true
        error = null
        cursor = null
        hasMore = false
        ownScope.launch {
            printersRead =
                try {
                    printers = source.printers()
                    true
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    false
                }
            zone = zone ?: readOr<ZoneId?>(null) { source.hotelZone() } ?: ZoneId.systemDefault()
            readPage(mine, null, append = false)
        }
    }

    fun chooseStatus(choice: PrintJobStatus?) {
        statusFilter = choice
        reload()
    }

    fun choosePrinter(id: String?) {
        printerFilter = id
        reload()
    }

    /** A próxima página dos mesmos filtros. */
    fun loadMore() {
        val next = cursor
        if (closed || loading || next == null) return
        val mine = ++generation
        loading = true
        error = null
        ownScope.launch { readPage(mine, next, append = true) }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "PrintJobsState(rows=${rows.size}, loading=$loading)"

    private suspend fun readPage(
        mine: Int,
        from: String?,
        append: Boolean,
    ) {
        try {
            val page = source.jobs(statusFilter, printerFilter, from)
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

    /** Sem a lista de impressoras lida, o nome é desconhecido; "removida" só vale com a lista em mãos. */
    private fun unmatchedPrinter(): String =
        if (printersRead) PrintingText.REMOVED_PRINTER else PrintingText.UNKNOWN_PRINTER

    private fun rowOf(job: PrintJob): PrintJobRow =
        PrintJobRow(
            id = job.id,
            printerName = printers.firstOrNull { it.id == job.printerId }?.name ?: unmatchedPrinter(),
            document = PrintingText.document(job.documentType),
            status = PrintingText.status(job.status),
            detail =
                when (job.status) {
                    "PENDING" -> PrintingText.WAITING_FOR_AGENT
                    "FAILED" -> job.failureCode?.let(PrintingText::failure)
                    else -> null
                },
            createdAt = AccessText.dateTime(job.createdAt, zone),
        )
}
