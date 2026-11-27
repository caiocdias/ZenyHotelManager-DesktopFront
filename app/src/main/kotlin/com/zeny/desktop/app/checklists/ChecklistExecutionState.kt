package com.zeny.desktop.app.checklists

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.ChecklistAnswersRejected
import com.zeny.desktop.core.facade.ChecklistCompletion
import com.zeny.desktop.core.facade.ChecklistExecutionVersion
import com.zeny.desktop.sdk.model.ChecklistExecutionResponse
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse.Status
import com.zeny.desktop.sdk.model.ChecklistVersionResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

private const val EXECUTE = "checklists.executions.execute"
private const val READ_TEMPLATES = "checklists.templates.read"
private const val ALREADY_STARTED = "CHECKLIST_EXECUTION_ALREADY_STARTED"
private const val PRECONDITION_REQUIRED = 428

/** Um modelo ativo com versão publicada, como o diálogo "Nova execução" o oferece. Sem nome no `toString`. */
data class TemplateOption(
    val id: String,
    val name: String,
) {
    override fun toString(): String = "TemplateOption(id=$id)"
}

/**
 * A execução aberta na área "Checklists" e o diálogo "Nova execução".
 *
 * "Nova execução" ([newExecution], com `checklists.executions.execute` e `checklists.templates.read`) oferece os
 * modelos ativos com versão publicada; [start] inicia a avulsa sem `Idempotency-Key`: o resultado desconhecido não se
 * repete, avisa e refaz a lista. [assume] assume a pendente de rotina; outra pessoa antes (`409`) avisa e refaz a
 * lista. O início e a rotina assumida abrem a execução.
 *
 * [open] lê a execução com o `ETag`. Só o executor (o [user] da casca) responde e conclui, e só na em andamento e com
 * `checklists.executions.execute` ([editable]); as outras abrem para leitura. [save] confere o formato e grava as
 * respostas com o `ETag` da leitura mais recente; o `412`/`428` relê, mantém o que o usuário mudou e avisa. [complete]
 * confere os obrigatórios, grava as respostas se mudaram e conclui uma vez: a já concluída (`409`) é sucesso; o
 * resultado desconhecido relê (concluída é sucesso; senão, avisa). Os obrigatórios do `422` vão aos itens. Uma ação
 * por vez ([busy]); com uma foto subindo, nada grava. [onListChanged] refaz a lista. [close] cancela o que voa e
 * fecha o formulário. O `toString` não mostra respostas, nomes nem ids.
 */
@Suppress("TooManyFunctions", "LongParameterList") // as ações da execução; o que a área entrega
class ChecklistExecutionState(
    private val source: ChecklistsSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val user: SessionUser?,
    private val authors: AuthorNames,
    private val photos: PhotoPort,
    private val onListChanged: () -> Unit = {},
    private val decoding: CoroutineContext = Dispatchers.Default,
) {
    private val canExecute = EXECUTE in permissions
    private val canStartNew = canExecute && READ_TEMPLATES in permissions
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var current: ChecklistExecutionVersion? = null
    private var closed = false

    /** O diálogo "Nova execução" aberto. */
    var choosing by mutableStateOf(false)
        private set
    var templates by mutableStateOf<List<TemplateOption>>(emptyList())
        private set
    var templatesLoading by mutableStateOf(false)
        private set
    var templatesError by mutableStateOf<String?>(null)
        private set

    /** O índice do modelo escolhido em [templates]. */
    var selectedTemplate by mutableStateOf<Int?>(null)
        private set

    /** O formulário da execução aberta; nulo na lista. */
    var form by mutableStateOf<ChecklistAnswersState?>(null)
        private set
    var title by mutableStateOf("")
        private set
    var situation by mutableStateOf("")
        private set
    var executor by mutableStateOf("")
        private set
    var editable by mutableStateOf(false)
        private set
    var completed by mutableStateOf(false)
        private set

    /** Uma ação em voo: ler, iniciar, assumir, salvar ou concluir. */
    var busy by mutableStateOf(false)
        private set

    /** O resultado da última ação, já em pt-BR. */
    var message by mutableStateOf<String?>(null)
        private set

    /** "Salvar" e "Concluir": a execução é do usuário, nada voa e nenhuma foto sobe. */
    val canSave: Boolean
        get() = editable && !busy && form?.uploading == false

    /** Abre o diálogo e lê os modelos ativos com versão publicada. */
    fun newExecution() {
        if (!canStartNew || closed || busy) return
        choosing = true
        selectedTemplate = null
        templates = emptyList()
        templatesError = null
        templatesLoading = true
        ownScope.launch {
            try {
                templates =
                    source
                        .activeTemplates()
                        .filter { it.publishedVersion.orNull() != null }
                        .map { TemplateOption(it.id.toString(), it.name) }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                templatesError = apiErrorOf(e).userMessage
            } finally {
                templatesLoading = false
            }
        }
    }

    fun selectTemplate(index: Int) {
        if (index in templates.indices) selectedTemplate = index
    }

    fun dismissNew() {
        choosing = false
        selectedTemplate = null
    }

    /** "Iniciar": a avulsa do modelo escolhido. Sem `Idempotency-Key`, o resultado desconhecido não se repete. */
    fun start() {
        val template = selectedTemplate?.let(templates::getOrNull) ?: return
        if (!choosing || busy) return
        dismissNew()
        act {
            try {
                show(source.start(template.id))
                onListChanged()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                val error = apiErrorOf(e)
                if (classifyWriteFailure(error) == WriteFailure.DEFINITIVE) {
                    message = error.userMessage
                } else {
                    message = ChecklistText.START_UNCONFIRMED
                    onListChanged()
                }
            }
        }
    }

    /** "Assumir": a pendente de rotina; outra pessoa antes avisa e refaz a lista. */
    fun assume(executionId: String) {
        if (!canExecute || busy) return
        act {
            try {
                show(source.startScheduled(executionId))
                onListChanged()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                val error = apiErrorOf(e)
                val taken = (error as? ApiError.Problem)?.code == ALREADY_STARTED
                val unknown = classifyWriteFailure(error) != WriteFailure.DEFINITIVE
                message =
                    when {
                        taken -> ChecklistText.TAKEN
                        unknown -> ChecklistText.ASSUME_UNCONFIRMED
                        else -> error.userMessage
                    }
                if (taken || unknown) onListChanged()
            }
        }
    }

    /** "Abrir": lê a execução com as respostas, a versão do modelo e o `ETag`. */
    fun open(executionId: String) {
        if (busy) return
        act { show(source.execution(executionId)) }
    }

    /** "Salvar": confere só o formato e grava as respostas com o `ETag` da leitura mais recente. */
    fun save() {
        val answers = form
        if (!canSave || answers == null || !answers.validate(requireAnswers = false)) return
        act { if (write(answers)) message = ChecklistText.SAVED }
    }

    /** "Concluir": confere os obrigatórios, grava as respostas se mudaram e conclui uma vez. */
    fun complete() {
        val answers = form
        if (!canSave || answers == null || !answers.validate()) return
        act {
            if (answers.changedKeys().isEmpty() || write(answers)) finish(answers)
        }
    }

    /** Volta à lista: fecha o formulário (solta as fotos) e refaz a lista. */
    fun back() {
        if (busy) return
        form?.close()
        form = null
        current = null
        message = null
        onListChanged()
    }

    fun close() {
        closed = true
        jobs.cancel()
        form?.close()
    }

    override fun toString(): String =
        "ChecklistExecutionState(open=${current != null}, editable=$editable, completed=$completed, busy=$busy)"

    /** Uma ação por vez; a falha não tratada vira a mensagem. */
    private fun act(block: suspend () -> Unit) {
        if (closed) return
        busy = true
        message = null
        ownScope.launch {
            try {
                block()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = apiErrorOf(e).userMessage
            } finally {
                busy = false
            }
        }
    }

    /**
     * Grava as respostas com o `ETag` da leitura mais recente; devolve se gravou. A recusa por item vai aos itens; o
     * `412`/`428` relê, mantém os itens que o usuário mudou e avisa.
     */
    private suspend fun write(answers: ChecklistAnswersState): Boolean {
        val version = current ?: return false
        val changed = answers.changedKeys()
        return try {
            show(source.replaceAnswers(version, answers.answers()))
            true
        } catch (e: ChecklistAnswersRejected) {
            answers.showRejected(e)
            false
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            val error = apiErrorOf(e)
            if (!changedElsewhere(error)) throw error
            show(
                source.execution(
                    version.detail.execution.id
                        .toString(),
                ),
                keep = changed,
            )
            message = ChecklistText.CHANGED_ELSEWHERE
            false
        }
    }

    /** A conclusão: uma chamada; a já concluída é sucesso; o resultado desconhecido relê. */
    private suspend fun finish(answers: ChecklistAnswersState) {
        val version = current ?: return
        val id =
            version.detail.execution.id
                .toString()
        val outcome =
            try {
                source.complete(id)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                val error = apiErrorOf(e)
                if (classifyWriteFailure(error) == WriteFailure.DEFINITIVE) throw error
                null
            }
        when (outcome) {
            null -> confirmCompletion(id)
            is ChecklistCompletion.Completed -> showCompleted(outcome.detail, version.etag)
            ChecklistCompletion.AlreadyCompleted -> show(source.execution(id))
            is ChecklistCompletion.ItemsMissing -> answers.showMissing(outcome.keys)
        }
        if (completed) {
            message = ChecklistText.COMPLETED
            onListChanged()
        }
    }

    /** O resultado desconhecido: relê; concluída é sucesso, senão avisa (a releitura falhando também). */
    private suspend fun confirmCompletion(id: String) {
        try {
            show(source.execution(id))
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
        }
        if (!completed) message = ChecklistText.COMPLETION_UNCONFIRMED
    }

    /** A concluída que a conclusão devolve; sem a versão do modelo na resposta, relê. */
    private suspend fun showCompleted(
        detail: ChecklistExecutionResponse,
        etag: String,
    ) {
        if (detail.checklistVersion.orNull() == null) {
            show(source.execution(detail.execution.id.toString()))
        } else {
            show(ChecklistExecutionVersion(detail, etag))
        }
    }

    /**
     * Mostra a [version]: o formulário da mesma execução é relido (com os itens de [keep] como o usuário os deixou);
     * o de outra execução é trocado. Sem a versão do modelo, o servidor quebrou o contrato.
     */
    private suspend fun show(
        version: ChecklistExecutionVersion,
        keep: Set<String> = emptySet(),
    ) {
        val detail = version.detail
        val checklist: ChecklistVersionResponse =
            detail.checklistVersion.orNull()
                ?: throw ApiError.IncompatibleResponse(IllegalStateException("execução sem a versão do modelo"))
        val summary = detail.execution
        val executorId = summary.executorId.orNull()?.toString()
        executor = ChecklistText.executor(executorId?.let { authors.authorOf(it) })
        currentCoroutineContext().ensureActive()
        val existing = form
        if (existing != null && current?.detail?.execution?.id == summary.id) {
            existing.reload(checklist, detail.answers, keep)
        } else {
            existing?.close()
            form = ChecklistAnswersState(checklist, detail.answers, photos, ownScope, decoding)
        }
        current = version
        title = checklist.name
        situation = ChecklistText.situation(summary.status)
        completed = summary.status == Status.COMPLETED
        editable = canExecute && summary.status == Status.IN_PROGRESS && user != null && executorId == user.id
    }
}

private fun changedElsewhere(error: ApiError): Boolean =
    error is ApiError.PreconditionFailed || (error is ApiError.Problem && error.status == PRECONDITION_REQUIRED)

private fun apiErrorOf(e: Exception): ApiError = e as? ApiError ?: ApiError.Network(e)

private fun <T> Option<T?>.orNull(): T? = (this as? Option.Some)?.value
