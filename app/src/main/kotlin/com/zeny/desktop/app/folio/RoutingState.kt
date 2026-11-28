package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.management.FinanceText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.RoutingRuleResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val ROUTING_MANAGE = "billing.routing.manage"

/** Uma regra na lista: a conta de destino pelo número, o critério, o período e a situação (nenhum id à tela). */
data class RoutingRow(
    val id: String,
    val target: String,
    val criterion: String,
    val period: String,
    val status: String,
    val active: Boolean,
)

/**
 * O diálogo "Roteamento" da conta [folioId] (de uma reserva, [reservationId]): as regras em que ela é a origem, todas
 * as páginas, ativas e inativas. Criar ([startCreate]) e alterar ([startEdit]) abrem o [form]; [toggle] desativa a
 * regra ativa ou reativa a desativada. Tudo isso só com `billing.routing.manage` e a conta aberta ([sourceOpen]); sem
 * isso, a lista é só de leitura. O sucesso fecha o formulário e relê a lista; a falha mostra o texto do catálogo e a
 * lista fica; o `FOLIO_CLOSED` do formulário chama [onFolioClosed] para o painel reler a conta. Depois de [close],
 * nenhuma resposta muda o estado.
 */
@Suppress("LongParameterList") // a porta, o escopo, a conta, a reserva, as permissões e os dois ganchos do painel
class RoutingState(
    private val source: RoutingSource,
    scope: CoroutineScope,
    private val folioId: String,
    private val reservationId: String,
    private val permissions: Set<String>,
    private val sourceOpen: () -> Boolean,
    private val onFolioClosed: () -> Unit = {},
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false
    private var generation = 0

    var rows by mutableStateOf<List<RoutingRow>>(emptyList())
        private set

    var loading by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    var notice by mutableStateOf<String?>(null)
        private set

    var busy by mutableStateOf(false)
        private set

    var form by mutableStateOf<RoutingFormState?>(null)
        private set

    /** Criar, alterar, desativar e reativar: com `billing.routing.manage` e a conta de origem aberta. */
    val canManage: Boolean get() = !closed && ROUTING_MANAGE in permissions && sourceOpen()

    /** Por que a lista é só de leitura; nulo quando se pode alterar. */
    val readOnlyHint: String?
        get() =
            when {
                ROUTING_MANAGE !in permissions -> RoutingText.READ_ONLY
                !sourceOpen() -> RoutingText.FOLIO_CLOSED_READ_ONLY
                else -> null
            }

    fun start() = reload()

    /** Relê as regras e os números das contas da reserva; a leitura anterior em voo é descartada. */
    fun reload() {
        if (closed) return
        val mine = ++generation
        loading = true
        error = null
        ownScope.launch {
            try {
                val rules = source.rules(folioId)
                val numbers = numbers()
                currentCoroutineContext().ensureActive()
                if (mine == generation) rows = rules.map { rowOf(it, numbers) }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) error = apiErrorOf(e).userMessage
            } finally {
                if (mine == generation) loading = false
            }
        }
    }

    private val idle: Boolean get() = canManage && form == null && !busy

    fun startCreate() {
        if (!idle) return
        notice = null
        form = newForm(null)
    }

    fun startEdit(ruleId: String) {
        if (!idle || rows.none { it.id == ruleId }) return
        notice = null
        form = newForm(ruleId)
    }

    /** "Voltar" do formulário; com o envio em curso, nada. */
    fun dismissForm() {
        val current = form ?: return
        if (current.busy) return
        val reread = current.unconfirmed
        current.close()
        form = null
        if (reread) reload()
    }

    /** Desativa a regra ativa ou reativa a desativada; um envio só em voo. */
    fun toggle(ruleId: String) {
        val row = rows.firstOrNull { it.id == ruleId }
        if (!idle || row == null) return
        busy = true
        notice = null
        error = null
        ownScope.launch {
            try {
                if (row.active) source.deactivateRule(ruleId) else source.reactivateRule(ruleId)
                currentCoroutineContext().ensureActive()
                notice = if (row.active) RoutingText.DEACTIVATED else RoutingText.REACTIVATED
                reload()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                error = apiErrorOf(e).userMessage
                reload()
            } finally {
                busy = false
            }
        }
    }

    fun close() {
        closed = true
        form?.close()
        jobs.cancel()
    }

    private fun newForm(ruleId: String?): RoutingFormState =
        RoutingFormState(
            source,
            ownScope,
            folioId,
            reservationId,
            permissions,
            ruleId,
            onSaved = { saved(ruleId) },
            onFolioClosed = onFolioClosed,
        ).also { it.start() }

    private fun saved(ruleId: String?) {
        form?.close()
        form = null
        notice = if (ruleId == null) RoutingText.CREATED else RoutingText.SAVED
        reload()
    }

    /** Os números das contas da reserva, para mostrar o destino; sem a leitura, a regra mostra o texto genérico. */
    private suspend fun numbers(): Map<String, String> =
        try {
            source.reservationFolios(reservationId).associate { it.id.toString() to it.number }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            emptyMap()
        }

    override fun toString(): String = "RoutingState(rows=${rows.size}, loading=$loading)"
}

private fun rowOf(
    rule: RoutingRuleResponse,
    numbers: Map<String, String>,
) = RoutingRow(
    id = rule.id.toString(),
    target = numbers[rule.targetFolioId.toString()] ?: RoutingText.TARGET_UNKNOWN,
    criterion = criterionText(rule),
    period = RoutingText.period(rule.startsOn, (rule.endsOn as? Option.Some)?.value),
    status = RoutingText.status(rule.active),
    active = rule.active,
)

private fun criterionText(rule: RoutingRuleResponse): String {
    val group = (rule.revenueGroup as? Option.Some)?.value
    return when {
        group != null -> FinanceText.revenueGroup(group.value)
        else -> RoutingText.codes(rule.transactionCodeIds.size)
    }
}

private fun apiErrorOf(e: Throwable): ApiError = e as? ApiError ?: ApiError.Network(e)
