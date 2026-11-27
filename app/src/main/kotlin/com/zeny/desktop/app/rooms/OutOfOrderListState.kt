package com.zeny.desktop.app.rooms

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.OutOfOrderFilter
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.OutOfOrderResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val OUT_OF_ORDER_READ = "rooms.outoforder.read"
private const val OUT_OF_SERVICE_MANAGE = "rooms.outofservice.manage"
private const val NOT_FOUND = "OUT_OF_ORDER_NOT_FOUND"

internal const val TO_BEFORE_FROM = "\"Até\" não pode ser antes de \"De\"."

/** A aprovação de superior de uma escrita de bloqueio: `null` é a aprovação cancelada. */
typealias ApproveBlock = suspend (ApprovableAction<OutOfOrderResponse>) -> ApiResponse<OutOfOrderResponse>?

/** A situação de um período no dia do hotel. */
private enum class BlockSituation { ACTIVE, SCHEDULED, RELEASED, ENDED }

/**
 * Um período como a lista o mostra: a UH pelo número ("UH" sem ele, nunca o id), o tipo, o período, o motivo, o
 * responsável, a situação, quem abriu, pelo nome, e as ações que a linha oferece. O motivo e o responsável (dado
 * pessoal) e o [period] lido ficam fora do [toString].
 */
data class BlockLine(
    val period: OutOfOrderResponse,
    val room: String,
    val kind: String,
    val dates: String,
    val reason: String,
    val responsible: String,
    val situation: String,
    val author: String,
    val canEdit: Boolean,
    val canRelease: Boolean,
) {
    override fun toString(): String = "BlockLine(periodId=${period.id}, situation=$situation)"
}

/**
 * A aba "Bloqueios", que existe com `rooms.outoforder.read` ([offered]). Lê em [open] (a aba aberta) e em [refresh]
 * ("Atualizar" e "Tentar de novo"), com os filtros [from], [to] e [kind]; na primeira leitura, "De" vira a data
 * operacional. A data inválida e o intervalo invertido ficam no campo, sem ir à rede. "Carregar mais" ([loadMore])
 * segue o filtro das linhas mostradas e não repete linhas; a resposta de uma leitura mais velha é descartada.
 *
 * "Editar" e "Liberar" só nas linhas em vigor ou agendadas: de OOO com a leitura (sem `rooms.outoforder.manage`, o
 * servidor pede a aprovação), de OOS só com `rooms.outofservice.manage`. A liberação pede a confirmação e vai pelo
 * [approve]; cancelada a aprovação, nada mais vai. Sem `Idempotency-Key`, o resultado desconhecido não se repete:
 * avisa e refaz a lista. Como as divergências: as mutações correm no escopo da UI, e [close] cancela o que voa.
 * [onMessagesCleared] é chamado quando a lista tira as mensagens ("Atualizar", filtro, aba aberta e liberação
 * concluída), para o aviso do formulário da área sair junto; [reload] refaz a lista mostrada (o fim do formulário).
 */
@Suppress("TooManyFunctions", "LongParameterList") // as ações da aba; a assinatura é a do plano
class OutOfOrderListState(
    private val source: RoomsSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val authors: AuthorNames,
    private val roomNumber: (String) -> String?,
    private val approve: ApproveBlock,
    private val onEdit: (OutOfOrderResponse) -> Unit = {},
    private val onMessagesCleared: () -> Unit = {},
) {
    val offered = OUT_OF_ORDER_READ in permissions
    private val canManageOutOfService = OUT_OF_SERVICE_MANAGE in permissions

    /** O texto digitado em "De" e "Até" (dd/mm/aaaa); em branco não filtra. */
    var from by mutableStateOf("")
    var to by mutableStateOf("")

    /** `null` é "Todos". */
    var kind by mutableStateOf<BlockKind?>(null)
        private set
    var fromError by mutableStateOf<String?>(null)
        private set
    var toError by mutableStateOf<String?>(null)
        private set

    var lines by mutableStateOf<List<BlockLine>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<ApiError?>(null)
        private set

    /** O texto do resultado da última liberação, já em pt-BR. */
    var message by mutableStateOf<String?>(null)
        private set

    /** O texto da confirmação da liberação pedida; `null` sem confirmação aberta. */
    var confirmation by mutableStateOf<String?>(null)
        private set
    var writing by mutableStateOf(false)
        private set

    private var nextCursor by mutableStateOf<String?>(null)
    private var loaded by mutableStateOf(false)
    private var started = false
    private var shownFilter: OutOfOrderFilter? = null
    private var today: BusinessDate? = null
    private var pendingRelease: OutOfOrderResponse? = null
    private var generation = 0
    private var closed = false

    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    /** A leitura chegou e não há bloqueio no filtro. */
    val empty: Boolean
        get() = loaded && !loading && error == null && lines.isEmpty()

    val hasMore: Boolean
        get() = nextCursor != null

    /** A aba foi aberta: lê com os filtros. */
    fun open() = refresh()

    /**
     * Lê a primeira página com os filtros digitados; o filtro recusado fica no campo, sem ir à rede. A mensagem da
     * última liberação sai ("Atualizar", a troca de filtro e a aba aberta de novo).
     */
    fun refresh() {
        if (!offered || closed) return
        message = null
        onMessagesCleared()
        load()
    }

    private fun load() {
        if (!started) {
            fetch(null, null)
            return
        }
        checkedFilter()?.let { fetch(it, null) }
    }

    fun selectKind(choice: BlockKind?) {
        kind = choice
        refresh()
    }

    fun loadMore() {
        val filter = shownFilter?.takeUnless { closed || loading } ?: return
        nextCursor?.let { fetch(filter, it) }
    }

    /** "Editar" da linha que o oferece. */
    fun edit(period: OutOfOrderResponse) {
        if (closed || lineOf(period)?.canEdit != true) return
        onEdit(period)
    }

    /** "Liberar" da linha que o oferece: abre a confirmação, sem enviar nada. */
    fun release(period: OutOfOrderResponse) {
        if (closed || writing || lineOf(period)?.canRelease != true) return
        pendingRelease = period
        confirmation =
            "Liberar o bloqueio da ${roomLabel(period.roomId.toString())}? " +
            "Se ele estiver em vigor, a UH volta a ${returnStatusLabel(period.returnStatus)}."
    }

    fun cancelRelease() {
        pendingRelease = null
        confirmation = null
    }

    fun confirmRelease() {
        val period = pendingRelease
        if (closed || writing || period == null) return
        cancelRelease()
        writing = true
        message = null
        ownScope.launch {
            try {
                val response = approve(source.releaseOutOfOrder(period.roomId.toString(), period.id.toString()))
                currentCoroutineContext().ensureActive()
                // Cancelada a aprovação, nada foi feito: a linha fica como estava.
                if (response != null) {
                    onMessagesCleared()
                    reload()
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e as? ApiError ?: ApiError.Network(e))
            } finally {
                writing = false
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "OutOfOrderListState(lines=${lines.size}, loading=$loading, writing=$writing)"

    private fun fail(failure: ApiError) {
        if (classifyWriteFailure(failure) != WriteFailure.DEFINITIVE) {
            message = UNCONFIRMED_CHANGE
            reload()
            return
        }
        message = failure.userMessage
        if ((failure as? ApiError.Problem)?.code == NOT_FOUND) reload()
    }

    /**
     * Refaz a primeira página com o filtro das linhas mostradas, qualquer que seja o texto dos campos agora (o fim do
     * formulário); sem linhas lidas ainda (a aba nunca aberta), não lê.
     */
    fun reload() {
        if (!offered || closed) return
        shownFilter?.let { fetch(it, null) }
    }

    private fun lineOf(period: OutOfOrderResponse) = lines.firstOrNull { it.period.id == period.id }

    /** O filtro dos campos, ou `null` com a recusa no campo. Na primeira leitura, "De" ainda é a data operacional. */
    private fun checkedFilter(): OutOfOrderFilter? {
        val start = DateInput.parse(from)
        val end = DateInput.parse(to)
        fromError = (start as? InputResult.Invalid)?.message
        toError = (end as? InputResult.Invalid)?.message
        val startDate = (start as? InputResult.Valid)?.value
        val endDate = (end as? InputResult.Valid)?.value
        if (startDate != null && endDate != null && endDate.value.isBefore(startDate.value)) toError = TO_BEFORE_FROM
        return if (fromError == null && toError == null) OutOfOrderFilter(startDate, endDate, kind) else null
    }

    /** Sem [filter], a primeira leitura: "De" vira a data operacional e o filtro sai dos campos. */
    private fun fetch(
        filter: OutOfOrderFilter?,
        cursor: String?,
    ) {
        val mine = ++generation
        loading = true
        if (cursor == null) error = null
        ownScope.launch {
            try {
                val day = if (cursor == null) source.businessDay().date else checkNotNull(today)
                if (mine != generation) return@launch
                if (!started) {
                    from = DateInput.format(day)
                    started = true
                }
                val applied = filter ?: checkedFilter()
                if (applied == null) {
                    loading = false
                    return@launch
                }
                val page = source.outOfOrderPage(applied, cursor)
                val shown = page.items.map { line(it, day) }
                if (mine != generation) return@launch
                show(applied, day, cursor, shown, page.nextCursor)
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

    private fun show(
        filter: OutOfOrderFilter,
        day: BusinessDate,
        cursor: String?,
        shown: List<BlockLine>,
        next: String?,
    ) {
        if (cursor == null) {
            lines = shown
        } else {
            val known = lines.map { it.period.id }.toSet()
            lines = lines + shown.filter { it.period.id !in known }
        }
        shownFilter = filter
        today = day
        nextCursor = next
        loaded = true
    }

    private suspend fun line(
        period: OutOfOrderResponse,
        day: BusinessDate,
    ): BlockLine {
        val starts = dateOf(period.startsOn)
        val ends = dateOf(period.endsOn)
        val released = (period.releasedOn as? Option.Some)?.value?.let(::dateOf)
        val situation =
            when {
                released != null -> BlockSituation.RELEASED
                ends.value.isBefore(day.value) -> BlockSituation.ENDED
                starts.value.isAfter(day.value) -> BlockSituation.SCHEDULED
                else -> BlockSituation.ACTIVE
            }
        val open = situation == BlockSituation.ACTIVE || situation == BlockSituation.SCHEDULED
        val allowed =
            when (period.kind) {
                OutOfOrderResponse.Kind.OUT_OF_ORDER -> true
                OutOfOrderResponse.Kind.OUT_OF_SERVICE -> canManageOutOfService
            }
        return BlockLine(
            period = period,
            room = roomLabel(period.roomId.toString()),
            kind = outOfOrderKindLabel(period.kind),
            dates = "${DateInput.format(starts)} a ${DateInput.format(ends)}",
            reason = period.reason,
            responsible = period.responsible,
            situation = situationText(situation, released),
            author = authors.authorOf((period.openedBy as? Option.Some)?.value?.toString()),
            canEdit = open && allowed,
            canRelease = open && allowed,
        )
    }

    private fun roomLabel(roomId: String): String = roomNumber(roomId)?.let { "UH $it" } ?: "UH"
}

private fun situationText(
    situation: BlockSituation,
    released: BusinessDate?,
): String =
    when (situation) {
        BlockSituation.ACTIVE -> "Em vigor"
        BlockSituation.SCHEDULED -> "Agendado"
        BlockSituation.RELEASED -> "Liberado em ${released?.let(DateInput::format).orEmpty()}"
        BlockSituation.ENDED -> "Encerrado"
    }

/** A data do contrato (aaaa-mm-dd); ilegível, o servidor quebrou o contrato, e a causa não leva o texto. */
internal fun dateOf(text: String): BusinessDate =
    try {
        BusinessDate.parse(text)
    } catch (e: IllegalArgumentException) {
        throw ApiError.IncompatibleResponse(e)
    }
