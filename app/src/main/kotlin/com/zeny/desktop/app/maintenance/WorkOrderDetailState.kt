package com.zeny.desktop.app.maintenance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.guests.GuestFileTools
import com.zeny.desktop.app.housekeeping.HousekeepingText
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.LocalValidationException
import com.zeny.desktop.core.facade.WorkOrderCompletion
import com.zeny.desktop.core.facade.WorkOrderVersion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import com.zeny.desktop.sdk.model.WorkOrderResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.Instant
import java.time.format.DateTimeParseException

private const val REQUEST = "maintenance.workorders.request"
private const val MANAGE = "maintenance.workorders.manage"
private const val PRECONDITION_REQUIRED = 428
private const val MAX_REASON = 500
private const val MAX_NOTES = 2000
private const val MAX_NOTE = 1000
private const val MONEY_SCALE = 2
private val MAX_COST = BigDecimal("99999.99")

/** Os `409` que mostram a mensagem do catálogo e relêem a ordem: a situação lida não vale mais. */
private val REREAD_CONFLICTS = setOf("WORK_ORDER_TRANSITION_NOT_ALLOWED", "CONCURRENT_UPDATE")

/** A aprovação de uma escrita que pode pedi-la; `null` é a aprovação cancelada (nada foi feito). */
typealias ApproveWorkOrder = suspend (ApprovableAction<WorkOrderVersion>) -> ApiResponse<WorkOrderVersion>?

/** As ações da gestão sobre a situação da ordem. */
enum class WorkOrderAction(
    val label: String,
) {
    START(MaintenanceText.START),
    HOLD(MaintenanceText.HOLD),
    RESUME(MaintenanceText.RESUME),
    COMPLETE(MaintenanceText.COMPLETE),
    CANCEL(MaintenanceText.CANCEL_ORDER),
}

/** Os três custos que a conclusão (e a edição) levam. */
enum class CostField { LABOR, PARTS, THIRD_PARTY }

/** Uma observação do detalhe, com o autor pelo nome. O texto é livre e fica fora do `toString`. */
class NoteView(
    val author: String,
    val at: String,
    val text: String,
) {
    override fun toString(): String = "NoteView"
}

/** O detalhe como a tela o mostra; a descrição e os textos livres ficam fora do `toString`. */
class WorkOrderDetailView(
    val number: String,
    val lines: List<String>,
    val description: String,
    val freeTexts: List<String>,
    val notes: List<NoteView>,
) {
    override fun toString(): String = "WorkOrderDetailView(number=$number)"
}

/** As ações que a situação [status] aceita; situação final ou desconhecida não tem nenhuma. */
internal fun actionsFor(status: String): List<WorkOrderAction> =
    when (status) {
        "OPEN" -> listOf(WorkOrderAction.START, WorkOrderAction.HOLD, WorkOrderAction.CANCEL)
        "IN_PROGRESS" -> listOf(WorkOrderAction.HOLD, WorkOrderAction.COMPLETE, WorkOrderAction.CANCEL)
        "ON_HOLD" -> listOf(WorkOrderAction.RESUME, WorkOrderAction.CANCEL)
        else -> emptyList()
    }

/** O custo digitado (`1.234,56`) de 0,00 a 99999,99; em branco, fora da faixa ou ilegível é recusa, com a mensagem. */
internal fun parseWorkOrderCost(text: String): InputResult<Money> =
    when (val parsed = MoneyInput.parse(text)) {
        InputResult.Empty -> {
            InputResult.Invalid(MaintenanceText.COST_REQUIRED)
        }

        is InputResult.Invalid -> {
            parsed
        }

        is InputResult.Valid -> {
            if (parsed.value.amount.signum() < 0 || parsed.value.amount > MAX_COST) {
                InputResult.Invalid(MaintenanceText.COST_RANGE)
            } else {
                parsed
            }
        }
    }

/**
 * A ordem aberta: a leitura por id com o `ETag` ([version]), as ações da gestão ([canManage], com
 * `maintenance.workorders.manage`) e as observações (com `.request` ou `.manage`). As [actions] são só as que a
 * situação aceita e só com a versão lida e fora de voo; situação final ou desconhecida não tem nenhuma. Iniciar e
 * retomar vão num clique; pausar, concluir e cancelar abrem o painel ([panel]) com os campos, e [confirm] manda, já
 * conferidos no campo (motivo aparado, obrigatório, até 500; notas até 2000; custos de 0,00 a 99999,99 pelo mesmo
 * parser das telas de dano, cada um obrigatório e começando pelo valor lido).
 *
 * Toda escrita leva o `If-Match` da versão lida ou da última resposta, sem repetição automática. O `412` (e o `428`) e
 * os `409` da situação relêem a ordem e avisam, **mantendo o que foi digitado**; o resultado desconhecido (rede,
 * resposta ilegível, `5xx`) avisa e relê, sem reenviar; outra recusa mostra a mensagem do catálogo. O cancelamento
 * passa pelo [approve]; cancelada a aprovação, nada muda. Toda releitura apaga a versão conhecida antes de pedir a nova
 * (as ações esperam por ela), e a escrita bem-sucedida supera a releitura em voo. Os textos livres ficam fora do
 * `toString`. As mutações correm no escopo da UI; [close] cancela o que voa.
 */
@Suppress("TooManyFunctions", "LongParameterList") // as ações da tela, um passo por regra e a assinatura do plano
class WorkOrderDetailState(
    private val source: MaintenanceSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val id: String,
    internal val labels: WorkOrderLabels,
    private val authors: AuthorNames,
    private val approve: ApproveWorkOrder,
    files: GuestFileTools? = null,
    private val onChanged: (WorkOrderVersion) -> Unit,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var generation = 0
    private var closed = false
    private var authorNames by mutableStateOf<Map<String, String>>(emptyMap())

    /** A ordem com o `ETag` da última leitura ou escrita; nula enquanto lê. */
    var version by mutableStateOf<WorkOrderVersion?>(null)
        private set
    var error by mutableStateOf<ApiError?>(null)
        private set

    /** O aviso da última escrita: a recusa, o `412`, o resultado desconhecido. */
    var notice by mutableStateOf<String?>(null)
        private set
    var writing by mutableStateOf(false)
        private set

    /** A ação com painel aberto (pausar, concluir ou cancelar). */
    var panel by mutableStateOf<WorkOrderAction?>(null)
        private set

    var holdReason by mutableStateOf("")
    var cancelReason by mutableStateOf("")
    var completionNotes by mutableStateOf("")
    var laborCost by mutableStateOf("")
    var partsCost by mutableStateOf("")
    var thirdPartyCost by mutableStateOf("")
    var noteText by mutableStateOf("")

    var reasonError by mutableStateOf<String?>(null)
        private set
    var notesError by mutableStateOf<String?>(null)
        private set
    var noteError by mutableStateOf<String?>(null)
        private set
    private var costErrors by mutableStateOf<Map<CostField, String>>(emptyMap())

    val canManage: Boolean = MANAGE in permissions

    /** A edição da ordem; nula sem `maintenance.workorders.manage`. */
    val edit: WorkOrderEditFormState? = if (canManage) WorkOrderEditFormState(this, source, labels) else null

    /** O bloqueio da UH pela ordem; nulo sem `maintenance.workorders.manage`. */
    val block: WorkOrderBlockState? =
        if (canManage) {
            WorkOrderBlockState(
                this,
                source,
                labels,
                approve,
                ownScope,
            )
        } else {
            null
        }

    /** Os anexos da ordem; anexar e retirar só com `maintenance.workorders.manage` e o seletor de arquivos. */
    val attachments = WorkOrderAttachmentsState(this, source, files, ownScope)

    private val canWriteNote = MANAGE in permissions || REQUEST in permissions

    /** As ações da ordem lida: só para quem gere, com a versão lida e fora de voo. */
    val actions: List<WorkOrderAction>
        get() {
            val read = version
            return if (canManage && !writing && read != null) actionsFor(read.order.status) else emptyList()
        }

    /** Pode registrar observação: com `.request` ou `.manage`, com a versão lida e fora de voo. */
    val canNote: Boolean get() =
        canWriteNote && !writing &&
            version?.let { actionsFor(it.order.status).isNotEmpty() } == true

    val view: WorkOrderDetailView?
        get() = version?.order?.let(::viewOf)

    init {
        reload()
    }

    fun costError(field: CostField): String? = costErrors[field]

    /** Relê a ordem por id; a versão conhecida sai antes e a resposta só vale se for a releitura mais recente. */
    fun reload() {
        if (closed) return
        val mine = ++generation
        version = null
        error = null
        ownScope.launch {
            try {
                val read = source.workOrder(id)
                currentCoroutineContext().ensureActive()
                if (mine == generation) shown(read)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) error = e as? ApiError ?: ApiError.Network(e)
            }
        }
    }

    /** Iniciar e retomar vão na hora; pausar, concluir e cancelar abrem o painel com os campos. */
    fun perform(action: WorkOrderAction) {
        val read = version
        if (closed || read == null || action !in actions) return
        when (action) {
            WorkOrderAction.START -> {
                send({ source.start(it) })
            }

            WorkOrderAction.RESUME -> {
                send({ source.resume(it) })
            }

            WorkOrderAction.HOLD, WorkOrderAction.CANCEL -> {
                openPanel(action)
            }

            WorkOrderAction.COMPLETE -> {
                openPanel(action)
                laborCost = costText(read.order.laborCost)
                partsCost = costText(read.order.partsCost)
                thirdPartyCost = costText(read.order.thirdPartyCost)
            }
        }
    }

    /** Fecha o painel sem mandar; os campos ficam como estão. */
    fun dismissPanel() {
        if (writing) return
        clearErrors()
        panel = null
    }

    /** Manda a ação do painel aberto, já conferida no campo. */
    fun confirm() {
        if (closed || writing || version == null) return
        when (panel) {
            WorkOrderAction.HOLD -> {
                reasonOf(holdReason)?.let { reason -> send({ source.hold(it, reason) }) { holdReason = "" } }
            }

            WorkOrderAction.CANCEL -> {
                reasonOf(cancelReason)?.let { reason ->
                    send({ approve(source.cancel(it, reason))?.value }) { cancelReason = "" }
                }
            }

            WorkOrderAction.COMPLETE -> {
                completion()?.let { done -> send({ source.complete(it, done) }) }
            }

            else -> {
                Unit
            }
        }
    }

    /** Registra a observação digitada (aparada, obrigatória, até 1000); o `ETag` não muda. */
    fun addNote() {
        if (closed || !canNote) return
        val text = noteText.trim()
        noteError =
            when {
                text.isEmpty() -> MaintenanceText.NOTE_REQUIRED
                text.length > MAX_NOTE -> MaintenanceText.NOTE_TOO_LONG
                else -> null
            }
        if (noteError == null) send({ source.addNote(it, text) }) { noteText = "" }
    }

    fun close() {
        closed = true
        attachments.close()
        jobs.cancel()
    }

    override fun toString(): String = "WorkOrderDetailState(version=$version, writing=$writing, panel=$panel)"

    /**
     * Uma escrita por vez, com a versão lida; [write] devolve a ordem escrita, ou `null` quando nada foi feito (a
     * aprovação cancelada). O resultado vira a versão, avisa a lista e roda [onDone]; a recusa segue [refused].
     * Devolve se a escrita começou: `false` com a ordem relendo, outra escrita em voo ou o detalhe fechado.
     */
    internal fun send(
        write: suspend (WorkOrderVersion) -> WorkOrderVersion?,
        onDone: () -> Unit = {},
    ): Boolean {
        val current = version
        if (closed || writing || current == null) return false
        writing = true
        notice = null
        ownScope.launch {
            try {
                val written = write(current)
                currentCoroutineContext().ensureActive()
                if (written != null) {
                    generation++
                    shown(written)
                    clearErrors()
                    panel = null
                    onDone()
                    onChanged(written)
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                refused(e)
            } finally {
                writing = false
            }
        }
        return true
    }

    private fun shown(read: WorkOrderVersion) {
        version = read
        error = null
        loadAuthors(read.order)
    }

    private fun refused(e: Exception) {
        val api = e as? ApiError
        val code = (api as? ApiError.Problem)?.code
        when {
            e is LocalValidationException -> {
                notice = MaintenanceText.INVALID
            }

            api == null || classifyWriteFailure(api) != WriteFailure.DEFINITIVE -> {
                notice = MaintenanceText.UNKNOWN_OUTCOME
                reload()
            }

            api.isStale() -> {
                notice = MaintenanceText.STALE
                reload()
            }

            code in REREAD_CONFLICTS -> {
                notice = api.userMessage
                reload()
            }

            else -> {
                notice = api.userMessage
            }
        }
    }

    private fun openPanel(action: WorkOrderAction) {
        clearErrors()
        notice = null
        panel = action
    }

    private fun clearErrors() {
        reasonError = null
        notesError = null
        noteError = null
        costErrors = emptyMap()
    }

    /** O motivo aparado, ou `null` com a recusa no campo (vazio, ou acima de 500). */
    private fun reasonOf(text: String): String? {
        val reason = text.trim()
        reasonError =
            when {
                reason.isEmpty() -> MaintenanceText.REASON_REQUIRED
                reason.length > MAX_REASON -> MaintenanceText.REASON_TOO_LONG
                else -> null
            }
        return reason.takeIf { reasonError == null }
    }

    /** A conclusão conferida (notas até 2000 e os três custos), ou `null` com as recusas nos campos. */
    private fun completion(): WorkOrderCompletion? {
        val notes = completionNotes.trim()
        notesError = MaintenanceText.NOTES_TOO_LONG.takeIf { notes.length > MAX_NOTES }
        val parsed =
            mapOf(
                CostField.LABOR to parseWorkOrderCost(laborCost),
                CostField.PARTS to parseWorkOrderCost(partsCost),
                CostField.THIRD_PARTY to parseWorkOrderCost(thirdPartyCost),
            )
        costErrors =
            parsed
                .mapNotNull { (field, result) -> (result as? InputResult.Invalid)?.let { field to it.message } }
                .toMap()

        fun cost(field: CostField): Money? = (parsed.getValue(field) as? InputResult.Valid)?.value
        return if (notesError == null && costErrors.isEmpty()) {
            WorkOrderCompletion(
                notes.ifEmpty { null },
                cost(CostField.LABOR),
                cost(CostField.PARTS),
                cost(CostField.THIRD_PARTY),
            )
        } else {
            null
        }
    }

    /** Os nomes dos autores das observações, um a um; o que falta aparece como "—" até chegar. */
    private fun loadAuthors(order: WorkOrderResponse) {
        val missing =
            order.notes
                .map { it.authorId.toString() }
                .distinct()
                .filter { it !in authorNames }
        if (missing.isEmpty()) return
        ownScope.launch {
            val resolved = missing.associateWith { authors.authorOf(it) }
            currentCoroutineContext().ensureActive()
            authorNames = authorNames + resolved
        }
    }

    private fun viewOf(order: WorkOrderResponse): WorkOrderDetailView {
        val zone = labels.zone
        val lines =
            buildList {
                add("${MaintenanceText.STATUS}: ${MaintenanceText.status(order.status)}")
                add("${MaintenanceText.CATEGORY}: ${MaintenanceText.category(order.category)}")
                add("${MaintenanceText.PRIORITY}: ${MaintenanceText.priority(order.priority)}")
                add("${MaintenanceText.ORIGIN}: ${MaintenanceText.origin(order.origin)}")
                add("${MaintenanceText.LOCATION}: ${labels.location(order)}")
                add("${MaintenanceText.ASSIGNEE}: ${labels.assignee(order)}")
                order.dueAt.text()?.let { add("${MaintenanceText.DUE}: ${dueText(it, zone)}") }
                add("Aberta em: ${instantText(order.openedAt, zone)}")
                add("${MaintenanceText.LABOR_COST}: ${moneyText(order.laborCost)}")
                add("${MaintenanceText.PARTS_COST}: ${moneyText(order.partsCost)}")
                add("${MaintenanceText.THIRD_PARTY_COST}: ${moneyText(order.thirdPartyCost)}")
            }
        val texts =
            listOfNotNull(
                order.thirdPartyName.text()?.let { "Terceiro: $it" },
                order.holdReason.text()?.let { "${MaintenanceText.HOLD_REASON}: $it" },
                order.cancellationReason.text()?.let { "${MaintenanceText.CANCEL_REASON}: $it" },
                order.completionNotes.text()?.let { "${MaintenanceText.COMPLETION_NOTES}: $it" },
            )
        val notes =
            order.notes.map {
                val author = authorNames[it.authorId.toString()] ?: MaintenanceText.NO_LABEL
                NoteView(author, instantText(it.createdAt, zone), it.text)
            }
        return WorkOrderDetailView(order.number, lines, order.description, texts, notes)
    }
}

private fun Option<String?>.text(): String? = (this as? Option.Some)?.value?.takeIf { it.isNotBlank() }

private fun instantText(
    text: String,
    zone: java.time.ZoneId?,
): String =
    try {
        HousekeepingText.instant(Instant.parse(text), zone)
    } catch (_: DateTimeParseException) {
        MaintenanceText.NO_LABEL
    }

/** O prazo no fuso do hotel; sem o fuso lido, em UTC com o rótulo "UTC" (nunca o fuso da JVM). */
private fun dueText(
    text: String,
    zone: java.time.ZoneId?,
): String =
    if (zone != null) {
        instantText(text, zone)
    } else {
        instantText(text, java.time.ZoneOffset.UTC)
            .takeUnless { it == MaintenanceText.NO_LABEL }
            ?.let { "$it ${MaintenanceText.UTC}" } ?: MaintenanceText.NO_LABEL
    }

/** O custo do contrato (`12.50`) como o `MoneyInput` o lê (`12,50`), para o campo; ilegível, vazio. */
internal fun costText(text: String): String =
    try {
        BigDecimal(text).setScale(MONEY_SCALE).toPlainString().replace('.', ',')
    } catch (_: NumberFormatException) {
        ""
    } catch (_: ArithmeticException) {
        ""
    }

private fun moneyText(text: String): String =
    try {
        MoneyInput.format(Money(BigDecimal(text)))
    } catch (_: NumberFormatException) {
        MaintenanceText.NO_LABEL
    }

/** O `412`, e o `428` com corpo (`Problem`) ou sem (`Unexpected`): a versão lida não serve, relê. */
private fun ApiError.isStale(): Boolean =
    this is ApiError.PreconditionFailed ||
        (this is ApiError.Problem && status == PRECONDITION_REQUIRED) ||
        (this is ApiError.Unexpected && status == PRECONDITION_REQUIRED)
