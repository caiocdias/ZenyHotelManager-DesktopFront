package com.zeny.desktop.app.checklists

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.rooms.dateOf
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ChecklistExecutionFilter
import com.zeny.desktop.core.facade.ExecutionStatus
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse.Status
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val EXECUTE = "checklists.executions.execute"
private const val READ_TEMPLATES = "checklists.templates.read"

/**
 * Uma execução como a lista a mostra: o modelo pelo nome (sem ele, "Checklist"), a situação, o executor pelo nome
 * ("Sem executor" na pendente de rotina), a data (a do dia da rotina, ou a da criação no fuso do hotel) e as ações
 * da linha. O nome do executor e a execução lida ficam fora do [toString].
 */
data class ChecklistLine(
    val execution: ChecklistExecutionSummaryResponse,
    val template: String,
    val situation: String,
    val executor: String,
    val date: String,
    val canAssume: Boolean,
    val canOpen: Boolean,
) {
    override fun toString(): String = "ChecklistLine(executionId=${execution.id}, situation=$situation)"
}

/**
 * A lista das execuções do usuário na área "Checklists", com os filtros "Pendentes" (inclui as de rotina que ele pode
 * assumir), "Em andamento" e "Concluídas". Lê em [open] (a área aberta) e em [refresh] ("Atualizar" e "Tentar de
 * novo"); "Carregar mais" ([loadMore]) segue o filtro mostrado e não repete linhas; a resposta de uma leitura
 * superada é descartada. Os nomes dos modelos vêm dos modelos ativos, lidos a cada primeira página só com
 * `checklists.templates.read` (a falha deixa "Checklist"). "Assumir" só na pendente, com
 * `checklists.executions.execute`; "Abrir" nas outras. "Nova execução" ([canStartNew]) pede também
 * `checklists.templates.read`. [close] cancela o que voa.
 */
class ChecklistListState(
    private val source: ChecklistsSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val authors: AuthorNames,
) {
    private val canExecute = EXECUTE in permissions
    private val canReadTemplates = READ_TEMPLATES in permissions

    /** "Nova execução": iniciar e escolher o modelo. */
    val canStartNew = canExecute && canReadTemplates

    var filter by mutableStateOf(ExecutionStatus.PENDING)
        private set
    var lines by mutableStateOf<List<ChecklistLine>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<ApiError?>(null)
        private set

    private var nextCursor by mutableStateOf<String?>(null)
    private var loaded by mutableStateOf(false)
    private var templateNames: Map<String, String> = emptyMap()
    private var zone: ZoneId? = null
    private var generation = 0
    private var closed = false

    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    /** A leitura chegou e não há execução no filtro. */
    val empty: Boolean
        get() = loaded && !loading && error == null && lines.isEmpty()

    val hasMore: Boolean
        get() = nextCursor != null

    /** A área foi aberta: lê o filtro mostrado. */
    fun open() = refresh()

    /** Lê a primeira página do filtro mostrado. */
    fun refresh() {
        if (!closed) fetch(null)
    }

    /** Troca o filtro: as linhas do anterior saem na hora (as ações delas não ficam à mão) e o novo é lido. */
    fun select(status: ExecutionStatus) {
        if (status != filter) {
            lines = emptyList()
            nextCursor = null
            loaded = false
        }
        filter = status
        refresh()
    }

    fun loadMore() {
        if (closed || loading) return
        nextCursor?.let(::fetch)
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "ChecklistListState(filter=$filter, lines=${lines.size}, loading=$loading)"

    /** Sem [cursor], a primeira página, que substitui as linhas e vence toda leitura anterior. */
    private fun fetch(cursor: String?) {
        val mine = ++generation
        val status = filter
        loading = true
        if (cursor == null) error = null
        ownScope.launch {
            try {
                if (cursor == null && canReadTemplates) templateNames = namesOfTemplates()
                val page = source.executions(ChecklistExecutionFilter(status, null), cursor)
                val zone = hotelZone()
                val read = page.items.map { line(it, zone) }
                if (mine != generation) return@launch
                if (cursor == null) {
                    lines = read
                } else {
                    val known = lines.map { it.execution.id }.toSet()
                    lines = lines + read.filter { it.execution.id !in known }
                }
                nextCursor = page.nextCursor
                loaded = true
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine != generation) return@launch
                error = e as? ApiError ?: ApiError.Network(e)
            }
            loading = false
        }
    }

    /** Id → nome dos modelos ativos; a falha não derruba a lista (os nomes ficam "Checklist"). */
    private suspend fun namesOfTemplates(): Map<String, String> =
        try {
            source.activeTemplates().associate { it.id.toString() to it.name }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            emptyMap()
        }

    /** O fuso do hotel, lido uma vez com sucesso; a falha deixa a data como "—" e tenta na próxima leitura. */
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

    private suspend fun line(
        execution: ChecklistExecutionSummaryResponse,
        zone: ZoneId?,
    ): ChecklistLine {
        val executor = execution.executorId.orNull()?.toString()
        val pending = execution.status == Status.PENDING
        return ChecklistLine(
            execution = execution,
            template = templateNames[execution.templateId.toString()] ?: ChecklistText.NO_TEMPLATE,
            situation = ChecklistText.situation(execution.status),
            executor = ChecklistText.executor(executor?.let { authors.authorOf(it) }),
            date = dateText(execution, zone),
            canAssume = pending && canExecute,
            canOpen = !pending,
        )
    }
}

/** O dia da rotina, ou a criação no fuso do hotel (a avulsa não tem dia). */
internal fun dateText(
    execution: ChecklistExecutionSummaryResponse,
    zone: ZoneId?,
): String {
    val day = execution.businessDate.orNull()
    if (day != null) return DateInput.format(dateOf(day))
    return ReceptionText.instant(execution.createdAt, zone) ?: ChecklistText.NO_DATE
}

private fun <T> Option<T?>.orNull(): T? = (this as? Option.Some)?.value
