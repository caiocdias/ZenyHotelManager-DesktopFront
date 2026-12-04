package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.checklists.ChecklistAnswersState
import com.zeny.desktop.app.checklists.PhotoPort
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.ChecklistAnswersRejected
import com.zeny.desktop.core.facade.ChecklistCheck
import com.zeny.desktop.core.facade.ChecklistItemsMissing
import com.zeny.desktop.core.facade.FoundOccupancy
import com.zeny.desktop.core.facade.HousekeepingInspection
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.facade.InspectionCompletion
import com.zeny.desktop.core.facade.InspectionOutcome
import com.zeny.desktop.core.facade.InspectionResult
import com.zeny.desktop.core.facade.LocalValidationException
import com.zeny.desktop.core.facade.RefusalReason
import com.zeny.desktop.core.facade.TaskCompletion
import com.zeny.desktop.core.types.BusinessDate
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val EXECUTE = "housekeeping.tasks.execute"
private const val INSPECT = "housekeeping.inspections.perform"
private const val CHECKLIST_READ = "checklists.executions.read"
private const val AWAITING_INSPECTION = "AWAITING_INSPECTION"
private const val PRECONDITION_REQUIRED = 428
private const val TRANSITION_NOT_ALLOWED = "HOUSEKEEPING_TASK_TRANSITION_NOT_ALLOWED"
private const val ALREADY_OPEN = "HOUSEKEEPING_INSPECTION_ALREADY_OPEN"
private const val MIN_GUESTS = 1
private const val MAX_GUESTS = 40
private val OCCUPANCY_FIELDS = setOf("foundOccupancy", "foundGuestCount")

/** As ações que a tela oferece; o servidor decide. */
enum class ExecutionAction { START, PAUSE, RESUME, REFUSE, RETRY, COMPLETE, START_INSPECTION }

/** As ações por status da tarefa (a tela oferece; o servidor decide). */
private val ACTIONS_BY_STATUS =
    mapOf(
        "ASSIGNED" to listOf(ExecutionAction.START, ExecutionAction.REFUSE),
        "REJECTED" to listOf(ExecutionAction.START),
        "IN_PROGRESS" to listOf(ExecutionAction.PAUSE, ExecutionAction.COMPLETE),
        "PAUSED" to listOf(ExecutionAction.RESUME),
        "REFUSED" to listOf(ExecutionAction.RETRY),
        AWAITING_INSPECTION to listOf(ExecutionAction.START_INSPECTION),
    )

/**
 * A conclusão em edição: o checklist da tarefa ([checklist], nulo numa tarefa sem checklist), a ocupação encontrada
 * (só numa tarefa de UH) e as pessoas encontradas (texto, só com "Ocupada").
 */
class CompletionForm internal constructor(
    val checklist: ChecklistAnswersState?,
    val roomTask: Boolean,
) {
    var occupancy by mutableStateOf<FoundOccupancy?>(null)
        internal set

    var guestCount by mutableStateOf("")
        internal set

    var occupancyError by mutableStateOf<String?>(null)
        internal set

    override fun toString(): String = "CompletionForm(checklist=${checklist != null}, occupancy=$occupancy)"
}

/**
 * A inspeção aberta nesta sessão: o checklist dela ([checklist], nulo sem modelo) e, na reprovação, os itens
 * marcados ([rejecting] e [rejected]).
 */
class InspectionForm internal constructor(
    val inspection: HousekeepingInspection,
    val checklist: ChecklistAnswersState?,
) {
    var rejecting by mutableStateOf(false)
        internal set

    var rejected by mutableStateOf<Set<String>>(emptySet())
        internal set

    var rejectError by mutableStateOf<String?>(null)
        internal set

    /** As chaves e os rótulos dos itens à mostra, para escolher os reprovados. */
    val items: List<Pair<String, String>>
        get() =
            checklist
                ?.items
                ?.filter { it.visible }
                ?.map { it.key to it.definition.label }
                .orEmpty()

    override fun toString(): String = "InspectionForm(inspection=${inspection.id}, rejecting=$rejecting)"
}

/**
 * As ações do detalhe da tarefa [task]: execução com `housekeeping.tasks.execute`, inspeção com
 * `housekeeping.inspections.perform`, os checklists com `checklists.executions.read` (a foto, o servidor decide por
 * `checklists.executions.execute`). Toda ação leva a versão conhecida da tarefa; a resposta é a fonte do estado e vai à
 * lista por [onWritten] (que guarda as observações e os itens reprovados da última leitura). `412`/`428` relê a tarefa
 * e avisa; a transição recusada mostra o catálogo e relê; resultado desconhecido (rede, 5xx, resposta ilegível) relê e
 * avisa, sem repetir. Os botões ficam desligados com a escrita em voo. A inspeção aberta fica no registro da sessão
 * ([openInspections]); sem ele, o `409 HOUSEKEEPING_INSPECTION_ALREADY_OPEN` mostra o aviso fixo e nunca conclui sem
 * checklist. [update] recebe da lista a tarefa de versão maior (outra sessão). Corre no escopo da UI; [close] cancela o
 * que voa.
 */
@Suppress("TooManyFunctions", "LargeClass", "LongParameterList") // uma função por ação; a tarefa e as portas
class HousekeepingExecutionState(
    private val source: HousekeepingExecutionSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    task: HousekeepingTask,
    private val photos: PhotoPort?,
    private val openInspections: OpenInspections,
    private val onWritten: (HousekeepingTask) -> Unit,
) {
    private val executes = EXECUTE in permissions
    private val inspects = INSPECT in permissions
    private val readsChecklist = CHECKLIST_READ in permissions
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    /**
     * O início da inspeção corre no escopo de quem criou o estado, não no dele: fechar o detalhe com o início em voo
     * não pode perder a inspeção que o servidor abriu (sem leitura dela no contrato, PF-08), que entra no registro da
     * sessão mesmo assim.
     */
    private val startScope = scope
    private var closed = false

    var task by mutableStateOf(task)
        private set

    /** A data operacional; nula até chegar (e "Iniciar" fica fora até lá). */
    var businessDate by mutableStateOf<BusinessDate?>(null)
        private set

    var busy by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    var notice by mutableStateOf<String?>(null)
        private set

    /** A escolha do motivo da recusa está aberta. */
    var refusing by mutableStateOf(false)
        private set

    var completion by mutableStateOf<CompletionForm?>(null)
        private set

    var inspection by mutableStateOf<InspectionForm?>(null)
        private set

    /** A inspeção desta tarefa está aberta fora desta sessão: o aviso fixo, sem "Aprovar"/"Reprovar". */
    var inspectionElsewhere by mutableStateOf(false)
        private set

    /** As ações da tarefa no status dela, pelas permissões; "Iniciar" só até a data operacional. */
    val actions: List<ExecutionAction>
        get() {
            val day = businessDate
            return ACTIONS_BY_STATUS[task.status]
                .orEmpty()
                .filter { if (it == ExecutionAction.START_INSPECTION) inspects && readsChecklist else executes }
                .filter { it != ExecutionAction.START || (day != null && task.date.value <= day.value) }
                .filter { it != ExecutionAction.COMPLETE || task.checklistExecutionId == null || readsChecklist }
                .filter { it != ExecutionAction.START_INSPECTION || (inspection == null && !inspectionElsewhere) }
        }

    /** O aviso de permissão que tira uma ação da tela. */
    val permissionNotice: String?
        get() =
            when {
                executes && !readsChecklist && task.status == "IN_PROGRESS" && task.checklistExecutionId != null -> {
                    HousekeepingText.COMPLETE_NEEDS_CHECKLIST
                }

                inspects && !readsChecklist && task.status == AWAITING_INSPECTION -> {
                    HousekeepingText.INSPECT_NEEDS_CHECKLIST
                }

                else -> {
                    null
                }
            }

    init {
        ownScope.launch { readBusinessDay() }
        resumeInspection()
    }

    /** A tarefa de versão maior vinda da lista (outra sessão); o formulário aberto fica. */
    fun update(newer: HousekeepingTask) {
        val known = task.version
        val version = newer.version
        val isNewer = version != null && (known == null || version > known)
        if (!closed && newer.id == task.id && isNewer) accept(newer)
    }

    fun start() = act { source.start(task.id, it) }

    fun pause() = act { source.pause(task.id, it) }

    fun resume() = act { source.resume(task.id, it) }

    fun retry() = act { source.retry(task.id, it) }

    fun openRefuse() {
        if (!closed && !busy) refusing = true
    }

    fun cancelRefuse() {
        refusing = false
    }

    fun refuse(reason: RefusalReason) {
        refusing = false
        act { source.refuse(task.id, it, reason) }
    }

    /** "Concluir": abre o formulário (com o checklist da tarefa lido, se houver). */
    fun beginComplete() {
        if (closed || busy || completion != null) return
        val executionId = task.checklistExecutionId
        if (executionId == null) {
            completion = CompletionForm(null, task.roomId != null)
        } else if (readsChecklist) {
            photos?.let { loadCompletion(executionId, it) }
        }
    }

    private fun loadCompletion(
        executionId: String,
        port: PhotoPort,
    ) {
        val roomTask = task.roomId != null
        busy = true
        clearMessages()
        ownScope.launch {
            try {
                val form = checklistOf(executionId, port)?.let { CompletionForm(it, roomTask) }
                if (form != null && !closed) completion = form
            } finally {
                busy = false
            }
        }
    }

    /** O formulário do checklist [executionId]; a falha da leitura fica no aviso e devolve nulo. */
    private suspend fun checklistOf(
        executionId: String,
        port: PhotoPort,
    ): ChecklistAnswersState? =
        try {
            val version = source.checklist(executionId).detail
            val model = version.checklistVersion.someOrNull()
            if (model == null) error = HousekeepingText.CHECKLIST_UNREADABLE
            model?.let { ChecklistAnswersState(it, version.answers, port, ownScope) }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            error = apiErrorOf(e).userMessage
            null
        }

    fun cancelComplete() {
        completion?.checklist?.close()
        completion = null
    }

    fun setOccupancy(value: FoundOccupancy?) {
        val form = completion ?: return
        form.occupancy = value
        form.occupancyError = null
        if (value != FoundOccupancy.OCCUPIED) form.guestCount = ""
    }

    fun setGuestCount(text: String) {
        val form = completion ?: return
        form.guestCount = text.filter(Char::isDigit).take(2)
        form.occupancyError = null
    }

    /** Envia a conclusão: confere o checklist e as pessoas antes da rede. */
    fun submitComplete() {
        val form = completion ?: return
        val checklist = form.checklist
        val valid = !closed && !busy && checklist?.validate() != false
        val occupancy = form.occupancy.takeIf { form.roomTask }
        val guests = if (occupancy == FoundOccupancy.OCCUPIED) form.guestCount.ifEmpty { null } else null
        val count = guests?.toIntOrNull()?.takeIf { it in MIN_GUESTS..MAX_GUESTS }
        if (valid && guests != null && count == null) form.occupancyError = HousekeepingText.GUESTS_RANGE
        if (!valid || (guests != null && count == null)) return
        val input = TaskCompletion(checklist?.answers(), occupancy, count)
        act(onFailure = { completionFailure(form, it) }) { source.complete(task.id, it, input) }
    }

    /** "Iniciar inspeção": abre a inspeção e o checklist dela; guarda-a no registro da sessão. */
    fun startInspection() {
        val version = task.version
        val idle = !closed && !busy
        if (!idle || inspection != null || version == null) return
        // A inspeção já aberta nesta sessão (o checklist dela não chegou): só relê o checklist.
        if (openInspections.of(task.id) != null) resumeInspection() else openInspection(version)
    }

    private fun openInspection(version: Long) {
        busy = true
        clearMessages()
        val taskId = task.id
        startScope.launch {
            try {
                val outcome = source.startInspection(taskId, version)
                openInspections.opened(taskId, outcome.inspection)
                if (closed) {
                    onWritten(outcome.task)
                    return@launch
                }
                accept(outcome.task)
                onWritten(outcome.task)
                loadInspection(outcome.inspection)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                val failure = apiErrorOf(e)
                if (failure is ApiError.Problem && failure.code == ALREADY_OPEN) {
                    inspectionElsewhere = true
                } else {
                    fail(failure)
                }
            } finally {
                busy = false
            }
        }
    }

    /** "Aprovar": conclui a inspeção aprovada, com as respostas do checklist dela. */
    fun approve() {
        val form = inspection ?: return
        if (form.checklist != null && !form.checklist.validate()) return
        completeInspection(form, InspectionResult.APPROVED, emptyList())
    }

    /** "Reprovar": confere o checklist e abre a escolha dos itens (os marcados "Não OK" já vêm escolhidos). */
    fun beginReject() {
        val form = inspection ?: return
        val checklist = form.checklist
        when {
            closed || busy -> {
                return
            }

            checklist == null -> {
                completeInspection(form, InspectionResult.REJECTED, emptyList())
            }

            checklist.validate() -> {
                form.rejected =
                    checklist.items
                        .filter { it.visible && it.check == ChecklistCheck.NOT_OK }
                        .map { it.key }
                        .toSet()
                form.rejectError = null
                form.rejecting = true
            }
        }
    }

    fun toggleRejected(key: String) {
        val form = inspection ?: return
        form.rejected = if (key in form.rejected) form.rejected - key else form.rejected + key
        form.rejectError = null
    }

    fun cancelReject() {
        inspection?.rejecting = false
    }

    /** Conclui a reprovação com os itens escolhidos; sem nenhum, a recusa fica no formulário, sem ir à rede. */
    fun confirmReject() {
        val form = inspection ?: return
        if (form.rejected.isEmpty()) {
            form.rejectError = HousekeepingText.REJECT_NEEDS_ITEMS
            return
        }
        val keys = form.items.map { it.first }.filter { it in form.rejected }
        completeInspection(form, InspectionResult.REJECTED, keys)
    }

    fun close() {
        closed = true
        completion?.checklist?.close()
        inspection?.checklist?.close()
        jobs.cancel()
    }

    override fun toString(): String =
        "HousekeepingExecutionState(task=${task.id}, status=${task.status}, version=${task.version}, busy=$busy)"

    private suspend fun readBusinessDay() {
        try {
            val day = source.businessDay()
            if (!closed) businessDate = day.date
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            error = apiErrorOf(e).userMessage
        }
    }

    /** Com a inspeção aberta nesta sessão, reabrir o detalhe retoma o checklist dela. */
    private fun resumeInspection() {
        val open = openInspections.of(task.id) ?: return
        when {
            task.status != AWAITING_INSPECTION -> {
                openInspections.clear(task.id)
            }

            inspects -> {
                busy = true
                ownScope.launch {
                    try {
                        loadInspection(open)
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }

    private suspend fun loadInspection(open: HousekeepingInspection) {
        val executionId = open.checklistExecutionId
        val port = photos
        if (executionId == null) {
            inspection = InspectionForm(open, null)
        } else if (port != null) {
            val checklist = checklistOf(executionId, port)
            if (checklist != null && !closed) inspection = InspectionForm(open, checklist)
        }
    }

    private fun completeInspection(
        form: InspectionForm,
        result: InspectionResult,
        rejected: List<String>,
    ) {
        if (closed || busy) return
        val version = task.version ?: return
        val input = InspectionCompletion(result, form.checklist?.answers(), rejected)
        busy = true
        clearMessages()
        ownScope.launch {
            try {
                val outcome: InspectionOutcome = source.completeInspection(task.id, version, input)
                if (closed) return@launch
                openInspections.clear(task.id)
                form.checklist?.close()
                inspection = null
                accept(outcome.task)
                onWritten(outcome.task)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                when (e) {
                    is ChecklistItemsMissing -> {
                        form.rejecting = false
                        form.checklist?.showMissing(e.keys)
                    }

                    is ChecklistAnswersRejected -> {
                        form.rejecting = false
                        form.checklist?.showRejected(e)
                    }

                    else -> {
                        fail(apiErrorOf(e))
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    /** Uma ação da tarefa com a versão conhecida; sem versão (a leitura por id não chegou), nada. */
    private fun act(
        onFailure: (Exception) -> Boolean = { false },
        call: suspend (Long) -> HousekeepingTask,
    ) {
        if (closed || busy) return
        val version = task.version ?: return
        busy = true
        clearMessages()
        ownScope.launch {
            try {
                val written = call(version)
                if (closed) return@launch
                completion?.checklist?.close()
                completion = null
                accept(written)
                onWritten(written)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (!onFailure(e)) fail(apiErrorOf(e))
            } finally {
                busy = false
            }
        }
    }

    /** As recusas que ficam no formulário da conclusão; as outras seguem a regra comum. */
    private fun completionFailure(
        form: CompletionForm,
        e: Exception,
    ): Boolean =
        when {
            e is ChecklistItemsMissing && form.checklist != null -> {
                form.checklist.showMissing(e.keys)
                true
            }

            e is ChecklistAnswersRejected && form.checklist != null -> {
                form.checklist.showRejected(e)
                true
            }

            e is ApiError.Problem && e.fieldErrors.any { it.field in OCCUPANCY_FIELDS } -> {
                form.occupancyError = e.userMessage
                true
            }

            e is LocalValidationException -> {
                form.occupancyError = HousekeepingText.GUESTS_RANGE
                true
            }

            else -> {
                false
            }
        }

    private fun fail(failure: ApiError) {
        when {
            failure is ApiError.PreconditionFailed ||
                (failure is ApiError.Problem && failure.status == PRECONDITION_REQUIRED) -> {
                notice = HousekeepingText.STALE_TASK
                reread()
            }

            failure is ApiError.Problem && failure.code == TRANSITION_NOT_ALLOWED -> {
                error = failure.userMessage
                reread()
            }

            classifyWriteFailure(failure) != WriteFailure.DEFINITIVE -> {
                notice = HousekeepingText.ACTION_UNCONFIRMED
                reread()
            }

            else -> {
                error = failure.userMessage
            }
        }
    }

    /** Relê a tarefa e a entrega à lista, que a aplica só com versão maior ou igual; a falha fica no aviso. */
    private fun reread() {
        ownScope.launch {
            try {
                val read = source.task(task.id)
                if (closed) return@launch
                onWritten(read)
                update(read)
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                // O aviso já pede para conferir a tarefa; "Atualizar" relê a lista.
                currentCoroutineContext().ensureActive()
            }
        }
    }

    /**
     * A tarefa nova no estado: as observações e os itens reprovados da última leitura ficam, se ela não os traz. Uma
     * resposta mais velha que a conhecida (um evento de outra sessão chegou antes dela) não volta a tarefa.
     */
    private fun accept(next: HousekeepingTask) {
        val previous = task
        val known = previous.version
        val version = next.version
        if (known != null && version != null && version < known) return
        task =
            next.copy(
                notes = next.notes ?: previous.notes,
                rejectedItems = next.rejectedItems.ifEmpty { previous.rejectedItems },
            )
        if (task.status != AWAITING_INSPECTION) {
            openInspections.clear(task.id)
            inspection?.checklist?.close()
            inspection = null
            inspectionElsewhere = false
        }
        if (task.status != "IN_PROGRESS") {
            completion?.checklist?.close()
            completion = null
        }
    }

    private fun clearMessages() {
        error = null
        notice = null
    }
}

private fun <T> Option<T?>.someOrNull(): T? = (this as? Option.Some)?.value

private fun apiErrorOf(e: Exception): ApiError = e as? ApiError ?: ApiError.Network(e)
