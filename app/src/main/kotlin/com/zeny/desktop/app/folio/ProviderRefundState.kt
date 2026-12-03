package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.PaymentProblem
import com.zeny.desktop.core.facade.ProviderRefundInput
import com.zeny.desktop.core.facade.ProviderRefundProblem
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.facade.RefundRequestStatuses
import com.zeny.desktop.core.facade.problems
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val FOLIO_CLOSED = "FOLIO_CLOSED"
private const val REASON_MAX = 200

/**
 * O diálogo "Devolver pelo provedor" do pagamento Pix [payment] da conta [folioId]: o valor (sugerido com [suggested]
 * ou, sem ele, o reembolsável do servidor; o "Reembolsável" mostrado é sempre o do recebimento), o motivo
 * (obrigatório, até 200 caracteres) e a situação do pedido depois de feito. As regras de formato são as de
 * `ProviderRefundInput.problems()`; com problema, nada vai à rede.
 *
 * O pedido passa pelo [approve] (o coordenador da sessão): a aprovação cancelada deixa "Aprovação cancelada. A
 * devolução não foi pedida." e destrava com a mesma intenção. A `Idempotency-Key` é por intenção (o `FolioWrite`):
 * a mesma enquanto o resultado é desconhecido, com as entradas travadas; resposta definitiva gera outra. A repetição
 * aprovada que falha por rede fica desconhecida e nunca é reenviada sozinha.
 *
 * Feito o pedido ([requested]), as entradas travam e a situação é relida a cada [PIX_POLL_MILLIS] só com o diálogo
 * aberto e o pedido em `AWAITING_REFUND`, uma leitura por vez; a leitura que chega depois de [close] é descartada.
 * Só `RECORDED` e `FAILED` chamam [onChanged] (a conta é relida: o saldo vem do servidor); `UNALLOCATED` e o pedido
 * novo só chamam [onListChanged]. O `FOLIO_CLOSED` chama [onFolioClosed]. O `toString()` não mostra o digitado.
 */
@Suppress("LongParameterList", "TooManyFunctions") // a porta, a conta, o pagamento, a aprovação e os avisos
class ProviderRefundState(
    private val source: RefundRequestSource,
    scope: CoroutineScope,
    private val folioId: String,
    val payment: PaymentRow,
    private val approve: suspend (ApprovableAction<RefundRequest>) -> ApiResponse<RefundRequest>?,
    private val openShift: (() -> Unit)?,
    private val onChanged: () -> Unit,
    onFolioClosed: () -> Unit,
    private val onListChanged: () -> Unit = {},
    suggested: Money? = null,
    private val onRequest: (RefundRequest) -> Unit = {},
) : FolioWriteForm {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val write =
        FolioWrite(
            scope,
            RefundRequestText.REQUEST_UNCONFIRMED,
            RefundRequestText.REQUEST_SERVER_UNCONFIRMED,
            openShift,
        ) { code -> if (code == FOLIO_CLOSED) onFolioClosed() }

    private var amountText by mutableStateOf((suggested ?: payment.refundable)?.let(MoneyInput::format).orEmpty())
    private var reasonText by mutableStateOf("")
    private var current by mutableStateOf<RefundRequest?>(null)
    private var closed = false
    private var generation = 0
    private var changedReported = false

    override val busy: Boolean get() = write.busy

    override val unconfirmed: Boolean get() = write.unconfirmed

    override val closeOnly: Boolean get() = write.closeOnly

    override val message: String? get() = write.message

    /** Os problemas de formato do último envio recusado, cada um com o texto ao lado do campo. */
    var errors by mutableStateOf<Map<ProviderRefundProblem, String>>(emptyMap())
        private set

    /** O aviso da releitura que falhou; some na primeira que dá certo. */
    var pollWarning by mutableStateOf<String?>(null)
        private set

    /** O pedido foi feito e o diálogo mostra a situação. */
    val requested: Boolean get() = !closed && current != null

    /** As entradas estão travadas (em voo, resultado desconhecido, fechado ou o pedido já feito). */
    val locked: Boolean get() = write.locked || requested

    val offersOpenShift: Boolean get() = write.offersOpenShift

    override val canConfirm: Boolean get() = write.canSend && !requested

    override val closesOnEscape: Boolean get() = write.closesOnEscape

    /** "Reembolsável: <valor>", como o servidor o devolveu; nulo sem o reembolsável na linha. */
    val refundable: String? = payment.refundable?.let(MoneyInput::format)?.let(FolioText::refundable)

    /** O valor digitado (`MoneyField`, `1.234,56`). */
    var amount: String
        get() = amountText
        set(value) = edit(ProviderRefundProblem.AMOUNT, amountText, value) { amountText = it }

    /** O motivo, até 200 caracteres; o excesso é recusado. */
    var reason: String
        get() = reasonText
        set(value) {
            if (value.length <= REASON_MAX) edit(ProviderRefundProblem.REASON, reasonText, value) { reasonText = it }
        }

    /** A situação do pedido, em pt-BR; nula antes do pedido e depois de fechar. */
    val statusText: String? get() = current?.takeIf { requested }?.let { RefundRequestText.status(it.status) }

    /** O que a situação quer dizer, em pt-BR (a recusa do provedor vem sem o código). */
    val result: String?
        get() {
            val request = current?.takeIf { requested } ?: return null
            return when (request.status) {
                RefundRequestStatuses.AWAITING_REFUND -> {
                    RefundRequestText.AWAITING_RESULT
                }

                RefundRequestStatuses.UNALLOCATED -> {
                    RefundRequestText.UNALLOCATED_RESULT
                }

                RefundRequestStatuses.RECORDED -> {
                    RefundRequestText.RECORDED_RESULT
                }

                RefundRequestStatuses.FAILED -> {
                    RefundRequestText.failure(request.failureCode)
                        ?: RefundRequestText.GENERIC_FAILURE
                }

                else -> {
                    null
                }
            }
        }

    override fun confirm() {
        if (!canConfirm) return
        val input = typedInput() ?: return
        write.send({ requestWith(input, it) }) { answered(it) }
    }

    /** "Abrir turno": quem criou o diálogo o fecha e leva ao caixa. Sem o atalho, nada. */
    fun openShiftAndClose() {
        if (offersOpenShift) openShift?.invoke()
    }

    /** Fecha o diálogo: para a releitura e descarta a em voo. */
    fun close() {
        closed = true
        current = null
        write.close()
        jobs.cancel()
    }

    private fun edit(
        problem: ProviderRefundProblem,
        current: String,
        value: String,
        change: (String) -> Unit,
    ) {
        if (locked || value == current) return
        change(value)
        write.edited()
        errors = errors - problem
    }

    /** A entrada conferida; `null` com o texto em [message] ou em [errors] (nada vai à rede). */
    private fun typedInput(): ProviderRefundInput? {
        val amount = MoneyInput.parse(amountText)
        write.message =
            when (amount) {
                is InputResult.Invalid -> amount.message
                is InputResult.Empty -> FolioText.AMOUNT_REQUIRED
                is InputResult.Valid -> null
            }
        if (amount !is InputResult.Valid) return null
        val input = ProviderRefundInput(amount.value, reasonText.trim())
        errors =
            input.problems().associateWith {
                when (it) {
                    ProviderRefundProblem.AMOUNT -> FolioText.problem(PaymentProblem.AMOUNT)
                    ProviderRefundProblem.REASON -> FolioText.problem(PaymentProblem.REASON)
                }
            }
        return input.takeIf { errors.isEmpty() }
    }

    /** Aprovação cancelada: o servidor respondeu `APPROVAL_REQUIRED` na mesma chave, então nada foi pedido. */
    private suspend fun requestWith(
        input: ProviderRefundInput,
        intent: Intent,
    ): WriteOutcome<RefundRequest> =
        approve(source.request(folioId, payment.id, input, intent))
            ?.let { WriteOutcome.Done(it.value) }
            ?: WriteOutcome.Cancelled(RefundRequestText.APPROVAL_CANCELLED)

    private fun answered(response: RefundRequest) {
        if (closed) return
        errors = emptyMap()
        generation++
        update(response)
        onListChanged()
        if (response.status == RefundRequestStatuses.AWAITING_REFUND) poll(generation, response.id)
    }

    private fun update(response: RefundRequest) {
        current = response
        onRequest(response)
        val settled =
            response.status == RefundRequestStatuses.RECORDED || response.status == RefundRequestStatuses.FAILED
        // Só o pedido que chega RECORDED ou FAILED muda o que a conta mostra (o saldo e o reembolsável).
        if (settled && !changedReported) {
            changedReported = true
            onChanged()
        }
    }

    /** Relê o pedido a cada intervalo, uma leitura por vez, enquanto aguarda o provedor e o diálogo está aberto. */
    private fun poll(
        mine: Int,
        id: String,
    ) {
        ownScope.launch {
            while (current?.status == RefundRequestStatuses.AWAITING_REFUND) {
                delay(PIX_POLL_MILLIS)
                val read =
                    try {
                        source.get(folioId, id)
                    } catch (
                        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                    ) {
                        currentCoroutineContext().ensureActive()
                        if (!closed && mine == generation) pollWarning = RefundRequestText.POLL_FAILED
                        null
                    }
                currentCoroutineContext().ensureActive()
                if (closed || mine != generation) return@launch
                if (read != null) {
                    pollWarning = null
                    val becameUnallocated = read.status == RefundRequestStatuses.UNALLOCATED
                    update(read)
                    if (becameUnallocated) onListChanged()
                }
            }
        }
    }

    override fun toString(): String =
        "ProviderRefundState(busy=$busy, unconfirmed=$unconfirmed, closeOnly=$closeOnly, requested=$requested)"
}
