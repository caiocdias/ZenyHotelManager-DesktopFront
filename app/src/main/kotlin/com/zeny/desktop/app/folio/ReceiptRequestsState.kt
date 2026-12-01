package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val UNALLOCATED = "UNALLOCATED"
private const val FOLIO_CLOSED = "FOLIO_CLOSED"
private val REREAD_REFUSALS = setOf("RECEIPT_REQUEST_NOT_UNALLOCATED", "RECEIPT_REQUEST_NOT_FOUND")

/**
 * Um pedido de recebimento na tabela, na ordem do servidor; o [id] serve à alocação e nunca aparece. [status] e
 * [method] e [charge] são os rótulos (o código desconhecido vira "Outro (VALOR)"); [statusCode] é o valor do servidor.
 * [terminal] é o apelido do terminal do cartão. O copia e cola e o terminal não vão ao `toString()`: a lista nunca
 * mostra o primeiro e o segundo só aparece na tela.
 */
data class ReceiptRequestRow(
    val id: String,
    val amount: String,
    val deposit: Boolean,
    val statusCode: String,
    val status: String,
    val method: String,
    val terminal: String?,
    val charge: String?,
    val requestedAt: String,
    val confirmedAt: String?,
) {
    override fun toString(): String = "ReceiptRequestRow(status=$statusCode, amount=$amount, deposit=$deposit)"
}

/**
 * A seção "Pedidos de recebimento" (Pix e cartão) da conta [folioId], criada pelo `FolioState` com
 * `billing.folios.read` e a porta dos pedidos.
 * Lê a página do [filter] (trocar de filtro limpa as linhas e o cursor e relê) e "Carregar mais" ([loadMore]) usa o
 * cursor do filtro atual; a leitura superada por outra é descartada. A falha da leitura só diz isso ([error]).
 *
 * "Alocar" ([allocate]) só vale num pedido `UNALLOCATED` e com [canAllocate] (`billing.payments.receive`); uma
 * `Idempotency-Key` por pedido (o `FolioWrite`), a mesma no reenvio depois de erro de rede, e um duplo clique manda
 * uma requisição só. O sucesso relê a lista e chama [onFolioChanged] (a conta); `FOLIO_CLOSED` troca o texto pelo que
 * leva a "Reabrir conta" ([showsReopenPath], quando [reopenOffered]) e relê a conta; `RECEIPT_REQUEST_NOT_UNALLOCATED`
 * e `RECEIPT_REQUEST_NOT_FOUND` relêem a lista; `CASHIER_SHIFT_REQUIRED` oferece o "Abrir turno" ([offersOpenShift]).
 * O saldo não é daqui: a lista nunca o altera.
 */
@Suppress("LongParameterList", "TooManyFunctions") // a porta, o fuso e os avisos do painel; ler, filtrar e alocar
class ReceiptRequestsState(
    private val source: ReceiptRequestSource,
    scope: CoroutineScope,
    private val folioId: String,
    private val canAllocateAny: Boolean,
    private val openShiftShortcut: (() -> Unit)?,
    private val readZone: suspend () -> ZoneId?,
    private val reopenOffered: () -> Boolean,
    private val onFolioChanged: () -> Unit,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val writes = mutableMapOf<String, FolioWrite>()
    private var closed = false
    private var generation = 0
    private var zone: ZoneId? = null
    private var cursor by mutableStateOf<String?>(null)
    private var currentFilter by mutableStateOf<ReceiptRequestStatus?>(null)
    private var activeId by mutableStateOf<String?>(null)
    private var folioClosedRefused by mutableStateOf(false)

    var rows by mutableStateOf<List<ReceiptRequestRow>>(emptyList())
        private set

    /** A primeira leitura do filtro atual terminou (bem ou mal). */
    var loaded by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    /** O filtro por situação (`null`: todas); trocar limpa as linhas e o cursor e relê. */
    var filter: ReceiptRequestStatus?
        get() = currentFilter
        set(value) {
            if (closed || value == currentFilter) return
            currentFilter = value
            reload()
        }

    /** Há mais páginas no filtro atual. */
    val hasMore: Boolean get() = cursor != null

    /** O resultado da última alocação (a recusa em pt-BR, ou a de rede a repetir). */
    val allocateMessage: String? get() = activeId?.let { writes[it]?.message }

    /** O servidor pediu um turno aberto e há o atalho "Abrir turno". */
    val offersOpenShift: Boolean get() = activeId?.let { writes[it]?.offersOpenShift } == true

    /** A conta encerrada recusou a alocação e a tela oferece "Reabrir conta": o caminho fica visível. */
    val showsReopenPath: Boolean get() = folioClosedRefused && reopenOffered()

    /** "Alocar" na linha: um pedido `UNALLOCATED`, com a permissão de receber. */
    fun canAllocate(row: ReceiptRequestRow): Boolean = !closed && canAllocateAny && row.statusCode == UNALLOCATED

    /** A alocação deste pedido está em voo. */
    fun allocating(row: ReceiptRequestRow): Boolean = writes[row.id]?.busy == true

    /** Lê a primeira página do filtro atual; a leitura anterior em voo é descartada. */
    fun reload() {
        if (closed) return
        // Uma alocação com a resposta guardada (`closeOnly`) só se resolve relendo: descarta as que não estão em voo.
        writes.entries.filter { !it.value.busy }.forEach {
            it.value.close()
            writes.remove(it.key)
            if (activeId == it.key) activeId = null
        }
        val mine = ++generation
        rows = emptyList()
        cursor = null
        loaded = false
        error = null
        read(mine, null)
    }

    /** "Carregar mais": a página seguinte do filtro atual, com o cursor dele. */
    fun loadMore() {
        val next = cursor ?: return
        if (closed || loading) return
        read(generation, next)
    }

    fun openShift() {
        if (offersOpenShift) openShiftShortcut?.invoke()
    }

    /** Aloca [row] (um `UNALLOCATED` com a permissão); sem isso, ou com a alocação em voo, nada. */
    fun allocate(row: ReceiptRequestRow) {
        if (!canAllocate(row)) return
        val write =
            writes.getOrPut(row.id) {
                FolioWrite(
                    ownScope,
                    PixText.ALLOCATE_UNCONFIRMED,
                    PixText.ALLOCATE_SERVER_UNCONFIRMED,
                    openShiftShortcut,
                ) {
                    refused(row.id, it)
                }
            }
        if (!write.canSend) return
        activeId = row.id
        folioClosedRefused = false
        write.send({ WriteOutcome.Done(source.allocate(folioId, row.id, it)) }) {
            writes.remove(row.id)
            activeId = null
            reload()
            onFolioChanged()
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
        writes.values.forEach { it.close() }
    }

    private fun refused(
        id: String,
        code: String,
    ) {
        when (code) {
            FOLIO_CLOSED -> {
                folioClosedRefused = true
                writes[id]?.message = PixText.ALLOCATE_FOLIO_CLOSED
                onFolioChanged()
            }

            in REREAD_REFUSALS -> {
                reload()
            }
        }
    }

    private fun read(
        mine: Int,
        after: String?,
    ) {
        loading = true
        ownScope.launch {
            try {
                if (zone == null) zone = readZone()
                val page = source.page(folioId, currentFilter, after)
                currentCoroutineContext().ensureActive()
                if (mine != generation) return@launch
                rows = rows + page.items.map(::rowOf)
                cursor = page.nextCursor
                error = null
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) error = PixText.LIST_FAILED
            } finally {
                if (mine == generation) {
                    loading = false
                    loaded = true
                }
            }
        }
    }

    private fun rowOf(request: ReceiptRequest) =
        ReceiptRequestRow(
            id = request.id,
            amount = FolioText.money(request.amount.toApi()),
            deposit = request.deposit,
            statusCode = request.status,
            status = PixText.requestStatus(request.status),
            method = PixText.method(request.method),
            terminal = request.card?.terminalId?.takeIf { it.isNotBlank() },
            charge = chargeOf(request),
            requestedAt = FolioText.expiresAt(request.requestedAt, zone),
            confirmedAt = request.confirmedAt?.let { FolioText.expiresAt(it, zone) },
        )

    private fun chargeOf(request: ReceiptRequest): String? {
        val code = request.pix?.chargeStatus ?: request.card?.chargeStatus
        return if (code == null) null else PixText.chargeStatus(code)
    }

    override fun toString(): String = "ReceiptRequestsState(rows=${rows.size}, loading=$loading)"
}
