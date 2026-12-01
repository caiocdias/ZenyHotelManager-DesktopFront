package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.facade.RefundRequestStatuses
import com.zeny.desktop.core.types.toApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private val REREAD_REFUSALS = setOf("FOLIO_CLOSED", "CASHIER_SHIFT_REQUIRED", "REFUND_REQUEST_NOT_UNALLOCATED")

/**
 * Um pedido de devolução na tabela, na ordem do servidor. [status] e [method] são os rótulos em pt-BR; [failure] é a
 * recusa em pt-BR (nunca o código). O `toString()` mostra só os ids e a situação.
 */
data class RefundRequestRow(
    val id: String,
    val paymentId: String,
    val amount: String,
    val method: String,
    val status: String,
    val failure: String?,
    val canAllocate: Boolean,
) {
    override fun toString(): String = "RefundRequestRow(id=$id, paymentId=$paymentId, status=$status)"
}

/**
 * A seção "Pedidos de devolução" da conta [folioId]: lê todos os pedidos pela porta e os mostra com a situação; só um
 * `UNALLOCATED`, com `billing.payments.refund`, tem "Alocar" ([allocate]). Uma `Idempotency-Key` por pedido (o
 * `FolioWrite`), a mesma no reenvio depois de erro de rede, e um duplo clique manda uma requisição só. A recusa
 * definitiva mostra o texto do catálogo e relê a lista; o sucesso relê a lista e a conta.
 *
 * A conta só é relida ([onFolioChanged]) quando um pedido passa a `RECORDED` (visto numa leitura depois da primeira,
 * ou pela alocação); `AWAITING_REFUND` e `UNALLOCATED` nunca mexem nela, e o saldo vem do servidor. A leitura que
 * falha só avisa ([error]); a leitura superada por outra é descartada.
 */
@Suppress("LongParameterList") // a porta, as permissões e os ganchos do painel
class RefundRequestsState(
    private val source: RefundRequestSource,
    scope: CoroutineScope,
    private val folioId: String,
    private val canAllocateAny: Boolean,
    private val openShiftShortcut: (() -> Unit)?,
    private val onFolioChanged: () -> Unit,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val writes = mutableMapOf<String, FolioWrite>()
    private val seen = mutableMapOf<String, String>()
    private var firstReadDone = false
    private var closed = false
    private var quietNextRead = false
    private var generation = 0
    private var activeId by mutableStateOf<String?>(null)

    var rows by mutableStateOf<List<RefundRequestRow>>(emptyList())
        private set

    /** A primeira leitura terminou (bem ou mal). */
    var loaded by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    /** O resultado da última alocação (a recusa em pt-BR, ou a de rede a repetir). */
    val message: String? get() = activeId?.let { writes[it]?.message }

    /** O servidor pediu um turno aberto e há o atalho "Abrir turno". */
    val offersOpenShift: Boolean get() = activeId?.let { writes[it]?.offersOpenShift } == true

    /** A alocação deste pedido está em voo. */
    fun allocating(row: RefundRequestRow): Boolean = writes[row.id]?.busy == true

    /** Lê todos os pedidos; a leitura anterior em voo é descartada. */
    fun reload() {
        if (closed) return
        // Uma alocação com a resposta guardada só se resolve relendo: descarta as que não estão em voo.
        writes.entries.filter { !it.value.busy && it.value.closeOnly }.forEach {
            it.value.close()
            writes.remove(it.key)
            if (activeId == it.key) activeId = null
        }
        val mine = ++generation
        ownScope.launch {
            try {
                val requests = source.list(folioId)
                currentCoroutineContext().ensureActive()
                if (mine != generation) return@launch
                rows = requests.map(::rowOf)
                error = null
                noteStatuses(requests)
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) error = RefundRequestText.LIST_FAILED
            } finally {
                if (mine == generation) loaded = true
            }
        }
    }

    /**
     * A próxima leitura que terminar não avisa a conta do que mostrar: quem chama já vai reler a conta e a lista (o
     * diálogo "Devolver pelo provedor" que viu o pedido `RECORDED`).
     */
    fun skipNextFolioNotice() {
        quietNextRead = true
    }

    fun openShift() {
        if (offersOpenShift) openShiftShortcut?.invoke()
    }

    /** Aloca [row] (um `UNALLOCATED` com a permissão); sem isso, ou com a alocação em voo, nada. */
    fun allocate(row: RefundRequestRow) {
        if (closed || !row.canAllocate || !canAllocateAny) return
        val write =
            writes.getOrPut(row.id) {
                FolioWrite(
                    ownScope,
                    RefundRequestText.ALLOCATE_UNCONFIRMED,
                    RefundRequestText.ALLOCATE_SERVER_UNCONFIRMED,
                    openShiftShortcut,
                ) {
                    if (it in REREAD_REFUSALS) reload()
                }
            }
        if (!write.canSend) return
        activeId = row.id
        write.send({ WriteOutcome.Done(source.allocate(folioId, row.id, it)) }) {
            writes.remove(row.id)?.close()
            activeId = null
            seen[row.id] = RefundRequestStatuses.RECORDED
            reload()
            onFolioChanged()
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
        writes.values.forEach { it.close() }
    }

    /** Relê a conta só quando um pedido passou a `RECORDED` desde a leitura anterior (a primeira só anota). */
    private fun noteStatuses(requests: List<RefundRequest>) {
        val becameRecorded =
            requests.any { it.status == RefundRequestStatuses.RECORDED && seen[it.id] != it.status }
        val wasRead = firstReadDone
        firstReadDone = true
        requests.forEach { seen[it.id] = it.status }
        val quiet = quietNextRead
        quietNextRead = false
        if (wasRead && becameRecorded && !quiet) onFolioChanged()
    }

    private fun rowOf(request: RefundRequest): RefundRequestRow {
        val failed = request.status == RefundRequestStatuses.FAILED
        return RefundRequestRow(
            id = request.id,
            paymentId = request.paymentId,
            amount = FolioText.money(request.amount.toApi()),
            method = FolioText.paymentMethod(request.method),
            status = RefundRequestText.status(request.status),
            failure =
                RefundRequestText.failure(request.failureCode)
                    ?: RefundRequestText.GENERIC_FAILURE.takeIf { failed },
            canAllocate = canAllocateAny && request.status == RefundRequestStatuses.UNALLOCATED,
        )
    }

    override fun toString(): String = "RefundRequestsState(rows=${rows.size})"
}
