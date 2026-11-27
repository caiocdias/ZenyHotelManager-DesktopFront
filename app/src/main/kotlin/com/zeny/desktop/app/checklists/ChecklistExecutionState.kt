package com.zeny.desktop.app.checklists

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.ChecklistAnswersRejected
import com.zeny.desktop.core.facade.ChecklistCompletion
import com.zeny.desktop.core.facade.ChecklistExecutionVersion
import com.zeny.desktop.sdk.model.ChecklistExecutionResponse
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse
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
import java.io.IOException
import kotlin.coroutines.CoroutineContext

private const val EXECUTE = "checklists.executions.execute"
private const val READ_TEMPLATES = "checklists.templates.read"
private const val ALREADY_STARTED = "CHECKLIST_EXECUTION_ALREADY_STARTED"
private const val ALREADY_COMPLETED = "CHECKLIST_EXECUTION_ALREADY_COMPLETED"
private const val EXECUTOR_REQUIRED = "CHECKLIST_EXECUTOR_REQUIRED"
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
 * respostas com o `ETag` da leitura mais recente; o `412`/`428` relê, mantém o que o usuário mudou e avisa (concluída
 * por fora, a releitura mostra só o que o servidor tem). [complete]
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
                templatesError = messageOf(e)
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
                // Só a rede ou a E/S deixam o início desconhecido; o erro local não foi ao servidor.
                val error = failureOf(e)
                if (error == null || classifyWriteFailure(error) == WriteFailure.DEFINITIVE) {
                    message = messageOf(e)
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
                val error = failureOf(e)
                val taken = (error as? ApiError.Problem)?.code == ALREADY_STARTED
                val unknown = error != null && classifyWriteFailure(error) != WriteFailure.DEFINITIVE
                message =
                    when {
                        taken -> ChecklistText.TAKEN
                        unknown -> ChecklistText.ASSUME_UNCONFIRMED
                        else -> messageOf(e)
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

    /**
     * "Concluir": confere os obrigatórios, grava as respostas se mudaram e conclui uma vez. Concluída por fora (a
     * gravação recebe `412` ou `409` e a releitura está concluída), termina na concluída, sem outra conclusão.
     */
    fun complete() {
        val answers = form
        if (!canSave || answers == null || !answers.validate()) return
        act {
            if (answers.changedKeys().isEmpty() || write(answers)) {
                finish(answers)
            } else if (completed) {
                // Concluída por fora: a releitura descartou as edições locais não gravadas.
                message = ChecklistText.COMPLETED_ELSEWHERE
                onListChanged()
            }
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
                message = messageOf(e)
            } finally {
                busy = false
            }
        }
    }

    /**
     * Grava as respostas com o `ETag` da leitura mais recente; devolve se gravou. A recusa por item vai aos itens; o
     * `412`/`428` e o `409` de já concluída relêem ([rereadAfterConflict]).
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
            val error = failureOf(e) ?: throw e
            val completedElsewhere = (error as? ApiError.Problem)?.code == ALREADY_COMPLETED
            if (!changedElsewhere(error) && !completedElsewhere) throw error
            rereadAfterConflict(
                version.detail.execution.id
                    .toString(),
                changed,
            )
            false
        }
    }

    /**
     * A releitura depois do conflito: ainda do usuário, mantém os itens que ele mudou e pede para salvar de novo;
     * concluída por fora ou de outro executor, mostra o que o servidor tem, sem as respostas locais não gravadas.
     */
    private suspend fun rereadAfterConflict(
        id: String,
        changed: Set<String>,
    ) {
        val reread = source.execution(id)
        if (editableOf(reread.detail.execution)) {
            show(reread, keep = changed)
            message = ChecklistText.CHANGED_ELSEWHERE
        } else {
            show(reread)
            message = catalogText(if (completed) ALREADY_COMPLETED else EXECUTOR_REQUIRED)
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
                val error = failureOf(e) ?: throw e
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
        editable = editableOf(summary)
    }

    /** Responde e conclui só o executor (o usuário da casca), na em andamento e com `.execute`. */
    private fun editableOf(summary: ChecklistExecutionSummaryResponse): Boolean =
        canExecute &&
            summary.status == Status.IN_PROGRESS &&
            user != null &&
            summary.executorId.orNull()?.toString() == user.id
}

private fun changedElsewhere(error: ApiError): Boolean =
    error is ApiError.PreconditionFailed || (error is ApiError.Problem && error.status == PRECONDITION_REQUIRED)

/** A falha que veio do servidor ou da rede; nula num erro local (que não chegou a sair). */
private fun failureOf(e: Exception): ApiError? =
    when (e) {
        is ApiError -> e
        is IOException -> ApiError.Network(e)
        else -> null
    }

/** O texto de pessoa da falha; o erro local mostra a mensagem genérica. */
private fun messageOf(e: Exception): String = failureOf(e)?.userMessage ?: ErrorCatalog.GENERIC_MESSAGE

private fun catalogText(code: String): String = ErrorCatalog.message(code) ?: ErrorCatalog.GENERIC_MESSAGE

private fun <T> Option<T?>.orNull(): T? = (this as? Option.Some)?.value
