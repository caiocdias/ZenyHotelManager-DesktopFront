package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefOperation
import com.zeny.desktop.app.tef.TefOperationKind
import com.zeny.desktop.app.tef.TefPrompt
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.PaymentProblem
import com.zeny.desktop.core.facade.ProviderRefundInput
import com.zeny.desktop.core.facade.ProviderRefundProblem
import com.zeny.desktop.core.facade.REFUND_SENDING_CLIENT_REPORT
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.facade.RefundRequestStatuses
import com.zeny.desktop.core.facade.problems
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.UUID

private const val FOLIO_CLOSED = "FOLIO_CLOSED"

/** As recusas do pedido de uma venda TEF que mandam ao reembolso manual (o TEF desligado no servidor). */
private val MANUAL_CODES = setOf("PAYMENT_TEF_NOT_ENABLED", "REFUND_REQUEST_NOT_INTEGRATED")
private const val TEF_MODE = "TEF"
private val CARD_MODES = setOf("SMART_POS", TEF_MODE)
private const val REASON_MAX = 200

/**
 * O diálogo "Devolver pelo provedor" do recebimento integrado [payment] da conta [folioId]: o valor (sugerido com
 * [suggested] ou, sem ele, o reembolsável do servidor; o "Reembolsável" mostrado é sempre o do recebimento; no cartão,
 * travado no reembolsável, porque o estorno é só total), o motivo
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
 *
 * Venda TEF (E14): o pedido volta com `CLIENT_REPORT` e o prazo ([deadline]); o estorno corre já no terminal da
 * estação ([tef]), pelo NSU da venda lido no pagamento, e o reporte leva o NSU do estorno (o `TefSaleFlow`). Ele corre
 * no [scope] de quem abriu o diálogo: fechar antes da escolha no simulador o cancela; o reporte em voo segue. A recusa
 * `PAYMENT_TEF_NOT_ENABLED` (ou `REFUND_REQUEST_NOT_INTEGRATED`) oferece o reembolso manual ([offersManualRefund],
 * que chama [onManualRefund]).
 */
@Suppress("LongParameterList", "TooManyFunctions") // a porta, a conta, o pagamento, a aprovação e os avisos
class ProviderRefundState(
    private val source: RefundRequestSource,
    private val scope: CoroutineScope,
    private val folioId: String,
    val payment: PaymentRow,
    private val approve: suspend (ApprovableAction<RefundRequest>) -> ApiResponse<RefundRequest>?,
    private val openShift: (() -> Unit)?,
    private val onChanged: () -> Unit,
    onFolioClosed: () -> Unit,
    private val onListChanged: () -> Unit = {},
    suggested: Money? = null,
    private val onRequest: (RefundRequest) -> Unit = {},
    private val tef: TefDesk? = null,
    private val readZone: suspend () -> ZoneId? = { null },
    private val onManualRefund: (() -> Unit)? = null,
) : FolioWriteForm {
    private val card = payment.cardMode in CARD_MODES

    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val write =
        FolioWrite(
            scope,
            RefundRequestText.REQUEST_UNCONFIRMED,
            RefundRequestText.REQUEST_SERVER_UNCONFIRMED,
            openShift,
        ) { code ->
            if (code == FOLIO_CLOSED) onFolioClosed()
            if (code in MANUAL_CODES && payment.cardMode == TEF_MODE) tefNotEnabled = onManualRefund != null
        }

    private var amountText by mutableStateOf(
        (if (card) payment.refundable else suggested ?: payment.refundable)?.let(MoneyInput::format).orEmpty(),
    )
    private var tefNotEnabled by mutableStateOf(false)
    private var zone by mutableStateOf<ZoneId?>(null)
    private var operation: TefOperation? = null
    private var chosen = false
    private var running by mutableStateOf(false)
    private var tefOutcome by mutableStateOf<TefSaleOutcome?>(null)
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

    /** O valor do cartão é o reembolsável, sem edição: o estorno de cartão é só total. */
    val amountLocked: Boolean get() = card || locked

    /** O valor digitado (`MoneyField`, `1.234,56`); no cartão, fixo. */
    var amount: String
        get() = amountText
        set(value) {
            if (!card) edit(ProviderRefundProblem.AMOUNT, amountText, value) { amountText = it }
        }

    /** A devolução da venda TEF foi recusada com o TEF desligado no servidor e há o atalho do manual. */
    val offersManualRefund: Boolean get() = tefNotEnabled && !closed

    /** "Reembolsar manualmente": quem criou o diálogo troca pelo "Reembolsar". */
    fun manualRefund() {
        if (offersManualRefund) onManualRefund?.invoke()
    }

    /** "Prazo do estorno no terminal: <data e hora>" do pedido `CLIENT_REPORT` à espera; nulo fora dele. */
    val deadline: String?
        get() {
            val request = current?.takeIf { requested && it.status == RefundRequestStatuses.AWAITING_REFUND }
            val expires = request?.provider?.takeIf { it.sending == REFUND_SENDING_CLIENT_REPORT }?.expiresAt
            return expires?.let { RefundRequestText.deadline(FolioText.expiresAt(it, zone)) }
        }

    /** O estorno à espera de "Aprovar" ou "Recusar" no simulador; `null` fora desse momento. */
    val tefPrompt: TefPrompt?
        get() = tef?.simulator?.prompt?.takeIf { requested && it.operationId == operation?.operationId }

    /** O estorno corre no terminal ou o reporte está em voo. */
    val tefRunning: Boolean get() = running

    /** O fim do estorno no terminal, em pt-BR; `null` enquanto ele corre ou sem estorno TEF. */
    val tefResult: String?
        get() =
            when (val done = tefOutcome) {
                null -> null
                is TefSaleOutcome.Recorded -> done.text
                is TefSaleOutcome.Declined -> done.text
                is TefSaleOutcome.Undone -> done.text
                is TefSaleOutcome.Held -> done.text
            }

    /** "Repetir o reporte": só onde o estorno ficou retido com o que repetir e nenhum reporte corre. */
    val canRetryReport: Boolean
        get() = !closed && !running && (tefOutcome as? TefSaleOutcome.Held)?.canRetry == true

    /** "Aprovar" no simulador. */
    fun approveOnTerminal() = choose(true)

    /** "Recusar" no simulador. */
    fun declineOnTerminal() = choose(false)

    /** "Repetir o reporte": o flow repete o reporte do estorno retido, com chave nova. */
    fun retryReport() {
        val desk = tef
        val id = operation?.operationId
        if (!canRetryReport || desk == null || id == null) return
        running = true
        scope.launch { finishTef { desk.flow.retryRefundReport(source, id) } }
    }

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
                    if (request.provider?.sending == REFUND_SENDING_CLIENT_REPORT) {
                        RefundRequestText.CLIENT_REPORT_RESULT
                    } else {
                        RefundRequestText.AWAITING_RESULT
                    }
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

    /** Fecha o diálogo: para a releitura e descarta a em voo; antes da escolha no simulador, cancela o estorno. */
    fun close() {
        val id = operation?.operationId
        if (id != null && running && !chosen) tef?.simulator?.cancel(id)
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
        if (response.provider?.sending == REFUND_SENDING_CLIENT_REPORT) {
            ownScope.launch { zone = readZone() }
            startTefRefund(response)
        }
    }

    /** O estorno no terminal da estação, pelo NSU da venda; sem TEF, terminal ou NSU, só o texto (o prazo vence). */
    private fun startTefRefund(response: RefundRequest) {
        if (response.status != RefundRequestStatuses.AWAITING_REFUND) return
        val desk = tef
        // O NSU só identifica a venda no terminal dela: o estorno vai só ao terminal da venda (ADR 0019, item 1).
        val terminal = desk?.station?.terminalId?.takeIf { it.equals(payment.saleTerminal, ignoreCase = true) }
        val saleNsu = payment.saleNsu
        if (desk == null || terminal == null || saleNsu == null) {
            tefOutcome = TefSaleOutcome.Held(RefundRequestText.TEF_UNAVAILABLE, canRetry = false)
            return
        }
        val op = TefOperation(UUID.randomUUID().toString(), TefOperationKind.REFUND, response.amount, terminal)
        operation = op
        running = true
        // No escopo de quem abriu o diálogo: fechá-lo não cancela o reporte em voo (o flow roda no dele).
        scope.launch { finishTef { desk.flow.runRefund(source, folioId, response.id, op, saleNsu) } }
    }

    private fun choose(approve: Boolean) {
        if (tefPrompt == null) return
        chosen = true
        tef?.simulator?.choose(approve)
    }

    /** Espera o fim do estorno; o `RECORDED` e a recusa releem o pedido (e a conta), mesmo com o diálogo fechado. */
    private suspend fun finishTef(run: suspend () -> TefSaleOutcome) {
        val result =
            try {
                run()
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                TefSaleOutcome.Held(RefundRequestText.TEF_UNEXPECTED, canRetry = false)
            }
        running = false
        if (!closed) tefOutcome = result
        if (result is TefSaleOutcome.Recorded || result is TefSaleOutcome.Declined) rereadAfterTef()
    }

    /** Relê o pedido depois do reporte; com o diálogo fechado, só relê a conta (uma vez). */
    private suspend fun rereadAfterTef() {
        val id = current?.id
        if (closed || id == null) {
            if (!changedReported) {
                changedReported = true
                onChanged()
            }
            return
        }
        val read =
            try {
                source.get(folioId, id)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                null
            }
        if (read != null && !closed) update(read)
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
