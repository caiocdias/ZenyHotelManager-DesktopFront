package com.zeny.desktop.app.rooms

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.OutOfOrderEdit
import com.zeny.desktop.core.facade.OutOfOrderInput
import com.zeny.desktop.core.facade.OutOfOrderVersion
import com.zeny.desktop.core.facade.ReturnHousekeeping
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.OutOfOrderResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.temporal.ChronoUnit

private const val OUT_OF_ORDER_READ = "rooms.outoforder.read"
private const val OUT_OF_SERVICE_MANAGE = "rooms.outofservice.manage"
private const val NOT_FOUND = "OUT_OF_ORDER_NOT_FOUND"
private const val RELEASED = "OUT_OF_ORDER_RELEASED"
private const val PRECONDITION_REQUIRED = 428
private const val MAX_REASON = 500
private const val MAX_RESPONSIBLE = 120
private const val MAX_DAYS = 365L

internal const val START_FIELD = "startsOn"
internal const val END_FIELD = "endsOn"
internal const val REASON_FIELD = "reason"
internal const val RESPONSIBLE_FIELD = "responsible"
private val FIELDS = setOf(START_FIELD, END_FIELD, REASON_FIELD, RESPONSIBLE_FIELD)

internal const val STALE_BLOCK =
    "O bloqueio foi alterado por outra pessoa. Os dados foram recarregados; confira e salve de novo."
internal const val UNCONFIRMED_BLOCK = "Não foi possível confirmar o bloqueio. Confira a lista antes de abrir de novo."
private const val START_REQUIRED = "Informe o início."
private const val END_REQUIRED = "Informe o fim."
private const val END_BEFORE_START = "O fim não pode ser antes do início."
private const val TOO_LONG_PERIOD = "O bloqueio pode ter no máximo 365 dias."
private const val REASON_REQUIRED = "Informe o motivo."
private const val RESPONSIBLE_REQUIRED = "Informe o responsável."
private const val REASON_TOO_LONG = "O motivo pode ter no máximo 500 caracteres."
private const val RESPONSIBLE_TOO_LONG = "O responsável pode ter no máximo 120 caracteres."

/** O que o formulário conferiu e vai enviar. Motivo e responsável (dado pessoal) ficam fora do [toString]. */
private class Draft(
    val startsOn: BusinessDate,
    val endsOn: BusinessDate,
    val reason: String,
    val responsible: String,
) {
    override fun toString(): String = "Draft(startsOn=${startsOn.toApi()}, endsOn=${endsOn.toApi()})"
}

/**
 * O formulário do bloqueio, um por área e sessão: "Novo bloqueio" pelo painel da UH ([openFor]) e "Editar bloqueio"
 * pela lista ([edit], que lê o período com o `ETag`). Existe ([offered]) para quem pode abrir algum tipo: OOO com
 * `rooms.outoforder.read` (sem `rooms.outoforder.manage`, o servidor pede a aprovação), OOS só com
 * `rooms.outofservice.manage`; na edição, o tipo não muda.
 *
 * As datas (dd/mm/aaaa, o fim não antes do início, até 365 dias), o motivo e o responsável (aparados, obrigatórios,
 * até 500 e 120 caracteres) são conferidos no campo, sem ir à rede. A escrita vai pelo [approve]; cancelada a
 * aprovação, nada mais vai e o formulário fica. O sucesso fecha e refaz a lista ([onDone]). O `412` e o `428` relêem e
 * mantêm o formulário com os valores do servidor; o período liberado ou que sumiu fecha com a mensagem e refaz a
 * lista. Sem `Idempotency-Key`, o resultado desconhecido não se repete: a abertura avisa e refaz a lista, a edição
 * avisa e relê. As mutações correm no escopo da UI, e [close] cancela o que voa.
 */
@Suppress("TooManyFunctions", "LongParameterList") // as entradas, a leitura e o resultado; a assinatura é a do plano
class OutOfOrderFormState(
    private val source: RoomsSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val roomNumber: (String) -> String?,
    private val approve: ApproveBlock,
    private val onDone: () -> Unit,
) {
    private val allowedKinds =
        buildList {
            if (OUT_OF_ORDER_READ in permissions) add(BlockKind.OUT_OF_ORDER)
            if (OUT_OF_SERVICE_MANAGE in permissions) add(BlockKind.OUT_OF_SERVICE)
        }

    /** "Bloquear UH" aparece no painel. */
    val offered = allowedKinds.isNotEmpty()

    var visible by mutableStateOf(false)
        private set
    var editing by mutableStateOf(false)
        private set

    /** A UH pelo número ("UH" sem ele, nunca o id). */
    var room by mutableStateOf("UH")
        private set

    var startsOn by mutableStateOf("")
    var endsOn by mutableStateOf("")
    var reason by mutableStateOf("")
    var responsible by mutableStateOf("")
    var returnStatus by mutableStateOf(ReturnHousekeeping.DIRTY)

    /** A recusa de cada campo (local ou do `errors[]` do `400`), pelo nome do campo do contrato. */
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** O resultado da última escrita ou leitura, já em pt-BR; fica depois de o formulário fechar com ele. */
    var message by mutableStateOf<String?>(null)
        private set
    var writing by mutableStateOf(false)
        private set

    private var kindValue by mutableStateOf(BlockKind.OUT_OF_ORDER)
    private var loading by mutableStateOf(false)
    private var readFailed by mutableStateOf(false)
    private var version by mutableStateOf<OutOfOrderVersion?>(null)
    private var roomId: String? = null
    private var periodId: String? = null
    private var generation = 0
    private var closed = false

    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    val title: String
        get() = if (editing) "Editar bloqueio" else "Novo bloqueio"

    /** Os tipos que o formulário oferece; na edição, só o do período. */
    val kinds: List<BlockKind>
        get() = if (editing) listOf(kindValue) else allowedKinds

    var kind: BlockKind
        get() = kindValue
        set(value) {
            if (!editing && !writing && value in allowedKinds) kindValue = value
        }

    /** Aberto, fora da leitura e da escrita e, na edição, com o período lido. */
    val canSave: Boolean
        get() = visible && !writing && !loading && (!editing || version != null)

    /** A primeira leitura da edição falhou e o formulário ainda não tem o período: "Tentar de novo". */
    val retryOffered: Boolean
        get() = visible && editing && readFailed && version == null && !loading

    /** "Bloquear UH": "Início" na data operacional, "Fim" vazio e "Suja". */
    fun openFor(roomId: String) {
        if (closed || !offered || writing) return
        val mine = reset(roomId, editing = false)
        kindValue = allowedKinds.first()
        loading = true
        ownScope.launch {
            try {
                val today = source.businessDay().date
                if (mine == generation && startsOn.isEmpty()) startsOn = DateInput.format(today)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) message = e.asBlockError().userMessage
            } finally {
                if (mine == generation) loading = false
            }
        }
    }

    /** "Editar" da lista: lê o período com o `ETag` e mostra os valores lidos. OOS só com a permissão dele. */
    fun edit(period: OutOfOrderResponse) {
        val periodKind = blockKindOf(period.kind)
        if (closed || writing || periodKind !in allowedKinds) return
        val mine = reset(period.roomId.toString(), editing = true)
        kindValue = periodKind
        periodId = period.id.toString()
        reread(period.roomId.toString(), period.id.toString(), mine, notice = null)
    }

    /** "Tentar de novo": repete a leitura da edição que falhou. */
    fun retry() {
        if (closed || !retryOffered) return
        message = null
        // Na edição, a UH e o período vêm do [edit].
        reread(checkNotNull(roomId), checkNotNull(periodId), generation, notice = null)
    }

    /** Tira o aviso com que o formulário fechou ("Atualizar", filtro, aba aberta, liberação); aberto, não faz nada. */
    fun dismissNotice() {
        if (!visible) message = null
    }

    fun save() {
        if (closed || !canSave) return
        val draft = checked() ?: return
        val action = actionFor(draft)
        message = null
        writing = true
        ownScope.launch {
            try {
                val response = approve(action)
                currentCoroutineContext().ensureActive()
                // Cancelada a aprovação, nada foi feito: o formulário fica como estava.
                if (response != null) closeWith(null)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asBlockError())
            } finally {
                writing = false
            }
        }
    }

    /** "Cancelar": fecha sem enviar; com a escrita em voo, não faz nada. A leitura em voo é descartada. */
    fun cancel() {
        if (writing) return
        generation++
        visible = false
        loading = false
        message = null
        fieldErrors = emptyMap()
    }

    fun close() {
        closed = true
        visible = false
        jobs.cancel()
    }

    override fun toString(): String = "OutOfOrderFormState(visible=$visible, editing=$editing, writing=$writing)"

    private fun reset(
        roomId: String,
        editing: Boolean,
    ): Int {
        this.roomId = roomId
        this.editing = editing
        room = roomNumber(roomId)?.let { "UH $it" } ?: "UH"
        startsOn = ""
        endsOn = ""
        reason = ""
        responsible = ""
        returnStatus = ReturnHousekeeping.DIRTY
        fieldErrors = emptyMap()
        message = null
        version = null
        periodId = null
        loading = false
        readFailed = false
        visible = true
        return ++generation
    }

    /** Lê o período e mostra os valores do servidor; o [notice] fica se a leitura dá certo. */
    private fun reread(
        roomId: String,
        periodId: String,
        mine: Int,
        notice: String?,
    ) {
        loading = true
        readFailed = false
        ownScope.launch {
            try {
                val fresh = source.outOfOrderPeriod(roomId, periodId)
                if (mine != generation) return@launch
                show(fresh)
                message = notice
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine != generation) return@launch
                val failure = e.asBlockError()
                if (failure.code() == NOT_FOUND) {
                    closeWith(failure.userMessage)
                } else {
                    message = failure.userMessage
                    readFailed = true
                }
            } finally {
                if (mine == generation) loading = false
            }
        }
    }

    private fun show(fresh: OutOfOrderVersion) {
        val period = fresh.period
        startsOn = DateInput.format(dateOf(period.startsOn))
        endsOn = DateInput.format(dateOf(period.endsOn))
        reason = period.reason
        responsible = period.responsible
        returnStatus = returnHousekeepingOf(period.returnStatus)
        fieldErrors = emptyMap()
        version = fresh
    }

    /** Fecha o formulário com a [text] (ou nenhuma) e refaz a lista. */
    private fun closeWith(text: String?) {
        generation++
        visible = false
        message = text
        onDone()
    }

    private fun actionFor(draft: Draft): ApprovableAction<OutOfOrderResponse> {
        val current = version
        return if (editing && current != null) {
            val edit = OutOfOrderEdit(draft.startsOn, draft.endsOn, draft.reason, draft.responsible, returnStatus)
            source.updateOutOfOrder(current, edit)
        } else {
            val input =
                OutOfOrderInput(kindValue, draft.startsOn, draft.endsOn, draft.reason, draft.responsible, returnStatus)
            source.openOutOfOrder(checkNotNull(roomId), input)
        }
    }

    private fun fail(failure: ApiError) {
        val current = version
        when {
            editing && current != null && failure.isPreconditionFailure() -> {
                reread(current, STALE_BLOCK)
            }

            classifyWriteFailure(failure) != WriteFailure.DEFINITIVE -> {
                if (editing && current != null) {
                    reread(current, UNCONFIRMED_CHANGE)
                } else {
                    message = UNCONFIRMED_BLOCK
                    onDone()
                }
            }

            failure.code() == NOT_FOUND || failure.code() == RELEASED -> {
                closeWith(failure.userMessage)
            }

            else -> {
                showRefusal(failure)
            }
        }
    }

    private fun reread(
        current: OutOfOrderVersion,
        notice: String,
    ) = reread(current.period.roomId.toString(), current.period.id.toString(), generation, notice)

    /** O `errors[]` do `400` vai aos campos do formulário; o resto (e o campo que ele não tem) vai à mensagem. */
    private fun showRefusal(failure: ApiError) {
        val errors = (failure as? ApiError.Problem)?.fieldErrors.orEmpty()
        val known = errors.filter { it.field in FIELDS }.associate { it.field to it.message }
        fieldErrors = known
        message = if (known.isEmpty() || errors.any { it.field !in FIELDS }) failure.userMessage else null
    }

    /** Confere os campos sem ir à rede; com alguma recusa, ela fica no campo e devolve `null`. */
    private fun checked(): Draft? {
        val errors = mutableMapOf<String, String>()
        val start = dateIn(startsOn, START_FIELD, START_REQUIRED, errors)
        val end = dateIn(endsOn, END_FIELD, END_REQUIRED, errors)
        if (start != null && end != null) {
            when {
                end.value.isBefore(start.value) -> errors[END_FIELD] = END_BEFORE_START
                ChronoUnit.DAYS.between(start.value, end.value) + 1 > MAX_DAYS -> errors[END_FIELD] = TOO_LONG_PERIOD
            }
        }
        val reasonText = textIn(reason, REASON_FIELD, MAX_REASON, REASON_REQUIRED to REASON_TOO_LONG, errors)
        val responsibleText =
            textIn(
                responsible,
                RESPONSIBLE_FIELD,
                MAX_RESPONSIBLE,
                RESPONSIBLE_REQUIRED to RESPONSIBLE_TOO_LONG,
                errors,
            )
        fieldErrors = errors
        // Sem recusa, todo campo foi lido.
        if (errors.isNotEmpty()) return null
        return Draft(checkNotNull(start), checkNotNull(end), checkNotNull(reasonText), checkNotNull(responsibleText))
    }
}

private fun dateIn(
    text: String,
    field: String,
    required: String,
    errors: MutableMap<String, String>,
): BusinessDate? =
    when (val parsed = DateInput.parse(text)) {
        is InputResult.Valid -> {
            parsed.value
        }

        is InputResult.Invalid -> {
            errors[field] = parsed.message
            null
        }

        InputResult.Empty -> {
            errors[field] = required
            null
        }
    }

/** O texto aparado, ou `null` com a recusa no campo: em branco, a primeira de [refusals]; acima de [max], a segunda. */
private fun textIn(
    text: String,
    field: String,
    max: Int,
    refusals: Pair<String, String>,
    errors: MutableMap<String, String>,
): String? {
    val trimmed = text.trim()
    val refusal =
        when {
            trimmed.isEmpty() -> refusals.first
            trimmed.length > max -> refusals.second
            else -> return trimmed
        }
    errors[field] = refusal
    return null
}

private fun blockKindOf(kind: OutOfOrderResponse.Kind): BlockKind =
    when (kind) {
        OutOfOrderResponse.Kind.OUT_OF_ORDER -> BlockKind.OUT_OF_ORDER
        OutOfOrderResponse.Kind.OUT_OF_SERVICE -> BlockKind.OUT_OF_SERVICE
    }

private fun returnHousekeepingOf(status: OutOfOrderResponse.ReturnStatus): ReturnHousekeeping =
    when (status) {
        OutOfOrderResponse.ReturnStatus.DIRTY -> ReturnHousekeeping.DIRTY
        OutOfOrderResponse.ReturnStatus.CLEAN -> ReturnHousekeeping.CLEAN
        OutOfOrderResponse.ReturnStatus.INSPECTED -> ReturnHousekeeping.INSPECTED
    }

private fun ApiError.code(): String? = (this as? ApiError.Problem)?.code

/** O `412` e o `428` (com corpo, `Problem`; sem corpo, `Unexpected`): o `ETag` guardado não serve, relê. */
private fun ApiError.isPreconditionFailure() =
    this is ApiError.PreconditionFailed ||
        (this is ApiError.Problem && status == PRECONDITION_REQUIRED) ||
        (this is ApiError.Unexpected && status == PRECONDITION_REQUIRED)

private fun Exception.asBlockError(): ApiError = this as? ApiError ?: ApiError.Network(this)
