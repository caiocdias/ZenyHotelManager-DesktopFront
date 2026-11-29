package com.zeny.desktop.app.reports

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reception.RegistrationCardState
import com.zeny.desktop.core.error.ApiError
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

/** Um documento do arquivo: o tipo em pt-BR, a criação na hora local do hotel e o id para o "Abrir". */
data class ArchiveLine(
    val fileId: String,
    val kind: String,
    val createdAt: String,
) {
    override fun toString(): String = "ArchiveLine(kind=$kind)"
}

/**
 * O arquivo do fechamento: a lista dos documentos da data (a [initial], se houver, lida ao nascer), buscada por
 * [search] com a data digitada em `dd/MM/aaaa`; data inválida vira [dateError], sem pedido. A resposta de uma leitura
 * superada é descartada. [open] baixa o PDF do documento da data à vista pelo [newViewer] (o visualizador de PDF,
 * criado por abertura, com a data ISO como código) e [closeViewer] o fecha. [close] cancela o que voa.
 */
class ArchiveState(
    private val source: ReportsSource,
    scope: CoroutineScope,
    initial: BusinessDate?,
    private val newViewer: (fileId: String, code: String) -> RegistrationCardState,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var generation = 0
    private var closed = false
    private var shownDate: BusinessDate? = null
    private var zone: ZoneId? = null

    var dateText by mutableStateOf(initial?.let(DateInput::format).orEmpty())
        private set

    var dateError by mutableStateOf<String?>(null)
        private set

    /** Os documentos da data buscada; `null` antes da primeira leitura ou na falha. */
    var lines by mutableStateOf<List<ArchiveLine>?>(null)
        private set

    var loading by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    /** O PDF aberto, ou `null`. */
    var viewer by mutableStateOf<RegistrationCardState?>(null)
        private set

    init {
        if (initial != null) read(initial)
    }

    fun onDateText(text: String) {
        dateText = text
        dateError = null
    }

    /** Busca os documentos da data digitada; data inválida ou vazia não pede nada. */
    fun search() {
        if (closed) return
        when (val parsed = DateInput.parse(dateText)) {
            is InputResult.Valid -> {
                dateError = null
                read(parsed.value)
            }

            else -> {
                generation++
                loading = false
                lines = null
                error = null
                dateError = ReportsText.INVALID_DATE
            }
        }
    }

    /** Baixa o PDF do documento [fileId] da data à vista e o mostra no visualizador. */
    fun open(fileId: String) {
        val date = shownDate
        if (closed || date == null) return
        viewer?.close()
        viewer = newViewer(fileId, date.toApi()).also { it.start() }
    }

    fun closeViewer() {
        viewer?.close()
        viewer = null
    }

    fun close() {
        closed = true
        jobs.cancel()
        viewer?.close()
        viewer = null
    }

    override fun toString(): String = "ArchiveState(loaded=${lines != null}, loading=$loading)"

    private fun read(date: BusinessDate) {
        val mine = ++generation
        loading = true
        error = null
        ownScope.launch {
            try {
                val reports = source.archive(date)
                val at = hotelZone()
                currentCoroutineContext().ensureActive()
                if (mine == generation) {
                    shownDate = date
                    lines =
                        reports.map {
                            ArchiveLine(
                                it.fileId,
                                ReportsText.archiveKind(it.kind),
                                ReportsText.instant(it.createdAt, at),
                            )
                        }
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) {
                    lines = null
                    error = (e as? ApiError ?: ApiError.Network(e)).userMessage
                }
            } finally {
                if (mine == generation) loading = false
            }
        }
    }

    /** O fuso do hotel, lido uma vez com sucesso; sem ele, o do computador. */
    private suspend fun hotelZone(): ZoneId {
        zone?.let { return it }
        return try {
            source.hotelZone()?.also { zone = it } ?: ZoneId.systemDefault()
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            ZoneId.systemDefault()
        }
    }
}
