package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefOperation
import com.zeny.desktop.app.tef.TefOperationKind
import com.zeny.desktop.app.tef.TefPrompt
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.TefCardAuthorizationInput
import com.zeny.desktop.core.facade.problems
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.UUID

private const val FOLIO_CLOSED = "FOLIO_CLOSED"

private fun outOfRange(value: Money) = TefCardAuthorizationInput(value).problems().isNotEmpty()

/**
 * A operação TEF de um diálogo da caução (pré-autorização, captura ou liberação): o simulador à espera de "Aprovar"
 * ou "Recusar", o reporte e o fim em pt-BR, como o "Cartão TEF" da E03. Corre no escopo de quem abriu o diálogo: fechar
 * com o reporte em voo não o cancela; fechar antes da escolha cancela a operação no simulador (nada é reportado). Ao
 * fim, qualquer que seja o resultado, chama [onFinished] uma vez, mesmo com o diálogo fechado. O NSU da pré-autorização
 * nunca passa por aqui: quem monta a operação o leva direto ao flow.
 */
class TefCautionRun internal constructor(
    private val desk: TefDesk,
    private val scope: CoroutineScope,
    private val kind: TefOperationKind,
    private val onFinished: () -> Unit,
    private val onNotice: (String) -> Unit,
) {
    private var operationId by mutableStateOf<String?>(null)
    private var retryRun: (suspend () -> TefSaleOutcome)? = null
    private var closed = false
    private var finishedReported = false
    private var recordedReported = false
    private var chosen = false
    private var running by mutableStateOf(false)
    private var finished by mutableStateOf<TefSaleOutcome?>(null)

    /** A operação à espera de "Aprovar" ou "Recusar" no simulador; `null` fora desse momento. */
    val prompt: TefPrompt?
        get() = desk.simulator.prompt?.takeIf { !closed && it.operationId == operationId }

    /** O que o diálogo mostra enquanto a operação corre sem o simulador na tela. */
    val progressText: String?
        get() =
            when {
                closed || !running || prompt != null -> null
                chosen -> CardAuthorizationText.reporting(kind)
                else -> CardText.TEF_WAITING
            }

    /** O fim da operação; `null` enquanto ela corre. */
    val outcome: TefSaleOutcome? get() = finished

    /** O texto do fim, em pt-BR; `null` enquanto a operação corre. */
    val resultText: String?
        get() =
            when (val done = finished) {
                null -> null
                is TefSaleOutcome.Recorded -> CardAuthorizationText.recorded(kind)
                is TefSaleOutcome.Declined -> done.text
                is TefSaleOutcome.Undone -> done.text
                is TefSaleOutcome.Held -> done.text
            }

    /** A bandeira e o final da operação registrada, só para a tela; `null` sem eles. */
    val cardLine: String?
        get() =
            (finished as? TefSaleOutcome.Recorded)?.let {
                listOfNotNull(it.brand, it.last4?.let { last4 -> "final $last4" }).joinToString(" ").ifEmpty { null }
            }

    /** "Repetir o reporte": só onde a operação ficou retida com o que repetir e nenhum reporte corre. */
    val canRetry: Boolean get() = !closed && !running && (finished as? TefSaleOutcome.Held)?.canRetry == true

    /** A operação já foi iniciada (o diálogo mostra o simulador e o resultado). */
    val started: Boolean get() = !closed && operationId != null

    /** Uma operação nova do [kind] com [amount] no terminal da estação; `null` sem terminal configurado. */
    internal fun newOperation(amount: Money): TefOperation? =
        desk.station.terminalId?.let { TefOperation(UUID.randomUUID().toString(), kind, amount, it) }

    /** Inicia [op]; [run] é a chamada ao flow e [retry] o "Repetir o reporte" dela. */
    internal fun begin(
        op: TefOperation,
        retry: suspend () -> TefSaleOutcome,
        run: suspend () -> TefSaleOutcome,
    ) {
        operationId = op.operationId
        retryRun = retry
        running = true
        scope.launch { finish(run) }
    }

    /** "Aprovar" no simulador; a segunda escolha da mesma operação é ignorada. */
    fun approve() = choose(true)

    /** "Recusar" no simulador. */
    fun decline() = choose(false)

    /** "Repetir o reporte": o flow repete o reporte da operação retida, com chave nova. */
    fun retryReport() {
        val retry = retryRun
        if (!canRetry || retry == null) return
        running = true
        scope.launch { finish(retry) }
    }

    /** O diálogo fechou: antes da escolha, cancela a operação; o reporte em voo segue. */
    internal fun close() {
        val id = operationId
        if (id != null && running && !chosen) desk.simulator.cancel(id)
        closed = true
    }

    private fun choose(approve: Boolean) {
        if (prompt == null) return
        chosen = true
        desk.simulator.choose(approve)
    }

    private suspend fun finish(run: suspend () -> TefSaleOutcome) {
        val result =
            try {
                run()
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                // Também a operação de tipo errado do flow: fica retida, sem repetir.
                TefSaleOutcome.Held(CardAuthorizationText.UNEXPECTED, canRetry = false)
            }
        running = false
        // O primeiro fim relê a seção; uma repetição que termina em `RECORDED` a relê de novo, uma vez.
        if (!finishedReported || (result is TefSaleOutcome.Recorded && !recordedReported)) {
            finishedReported = true
            recordedReported = recordedReported || result is TefSaleOutcome.Recorded
            onFinished()
        }
        if (!closed) {
            finished = result
        } else {
            when (result) {
                is TefSaleOutcome.Held -> onNotice(result.text)
                is TefSaleOutcome.Undone -> onNotice(result.text)
                else -> Unit
            }
        }
    }

    override fun toString(): String = "TefCautionRun(kind=$kind, running=$running)"
}

/**
 * O diálogo "Caução TEF" da conta [folioId]: só o valor (ADR 0017). O pedido leva uma `Idempotency-Key` por intenção
 * (o `FolioWrite`); feito o pedido, a pré-autorização corre no terminal da estação ([operation]) e o fim a reporta.
 * Recusa do pedido (`PAYMENT_TEF_NOT_ENABLED` e as demais) mostra o texto do catálogo e o terminal não é acionado.
 */
@Suppress("LongParameterList") // a porta, o TEF da estação e os avisos para o painel
class CardAuthorizationTefRequestState(
    private val source: CardAuthorizationSource,
    scope: CoroutineScope,
    private val folioId: String,
    desk: TefDesk,
    onFinished: () -> Unit,
    onFolioClosed: () -> Unit,
    onNotice: (String) -> Unit = {},
) : FolioWriteForm {
    private val flow = desk.flow
    private val write: FolioWrite =
        FolioWrite(scope, CardText.TEF_UNCONFIRMED, CardText.TEF_SERVER_UNCONFIRMED, null) { code ->
            if (code == FOLIO_CLOSED) onFolioClosed()
        }

    /** A operação TEF, depois do pedido. */
    val operation = TefCautionRun(desk, scope, TefOperationKind.PRE_AUTHORIZATION, onFinished, onNotice)
    private var closed = false
    private var amountText by mutableStateOf("")
    private var current by mutableStateOf<CardAuthorization?>(null)

    override val busy: Boolean get() = write.busy

    override val unconfirmed: Boolean get() = write.unconfirmed

    override val closeOnly: Boolean get() = write.closeOnly

    override val message: String? get() = write.message

    /** O pedido foi feito e o diálogo mostra a operação. */
    val requested: Boolean get() = !closed && current != null

    /** A entrada está travada (em voo, resultado desconhecido, fechado ou o pedido já feito). */
    val locked: Boolean get() = write.locked || requested

    override val canConfirm: Boolean get() = !requested && write.canSend

    override val closesOnEscape: Boolean get() = requested || write.closesOnEscape

    var amount: String
        get() = amountText
        set(value) {
            if (locked) return
            amountText = value
            write.edited()
        }

    override fun confirm() {
        if (!canConfirm) return
        val (value, op) = prepared() ?: return
        write.send({ WriteOutcome.Done(source.requestTef(folioId, TefCardAuthorizationInput(value), it)) }) {
            answered(it, op)
        }
    }

    /** O valor conferido e a operação do terminal da estação; `null` com o texto em [message]. */
    private fun prepared(): Pair<Money, TefOperation>? {
        val value = typedAmount() ?: return null
        val op = operation.newOperation(value)
        if (op == null) write.message = CardText.TEF_NO_TERMINAL
        return op?.let { value to it }
    }

    fun close() {
        closed = true
        current = null
        operation.close()
        write.close()
    }

    private fun typedAmount(): Money? {
        val parsed = MoneyInput.parse(amountText)
        write.message =
            when (parsed) {
                is InputResult.Invalid -> parsed.message
                is InputResult.Empty -> FolioText.AMOUNT_REQUIRED
                is InputResult.Valid -> CardText.AMOUNT_RANGE.takeIf { outOfRange(parsed.value) }
            }
        return (parsed as? InputResult.Valid)?.value?.takeIf { write.message == null }
    }

    private fun answered(
        response: CardAuthorization,
        op: TefOperation,
    ) {
        if (closed) return
        current = response
        operation.begin(op, { flow.retryAuthorizationReport(source, op.operationId) }) {
            flow.runPreAuthorization(source, folioId, response.id, op)
        }
    }

    override fun toString(): String =
        "CardAuthorizationTefRequestState(busy=$busy, unconfirmed=$unconfirmed, requested=$requested)"
}

/**
 * O diálogo "Capturar" da [authorization] TEF: só o valor (ADR 0017), com o da caução. Lê o NSU da pré-autorização
 * (sem ele, nada é acionado), pede a captura ao servidor (`Idempotency-Key` por intenção) e passa o NSU ao terminal
 * com o pedido de recebimento devolvido. O NSU vive só entre a leitura e a chamada ao terminal.
 */
@Suppress("LongParameterList") // as portas, o TEF da estação e os avisos para o painel
class CardAuthorizationTefCaptureState(
    private val source: CardAuthorizationSource,
    private val receipts: ReceiptRequestSource,
    scope: CoroutineScope,
    private val folioId: String,
    private val authorization: CardAuthorization,
    desk: TefDesk,
    private val openShift: (() -> Unit)?,
    onFinished: () -> Unit,
    onFolioClosed: () -> Unit,
    onNotice: (String) -> Unit = {},
) : FolioWriteForm {
    private val flow = desk.flow
    private val write: FolioWrite =
        FolioWrite(scope, CardText.UNCONFIRMED, CardText.SERVER_UNCONFIRMED, openShift) { code ->
            if (code == FOLIO_CLOSED) onFolioClosed()
        }

    /** A operação TEF, depois do pedido de captura. */
    val operation = TefCautionRun(desk, scope, TefOperationKind.CAPTURE, onFinished, onNotice)
    private var closed = false
    private var amountText by mutableStateOf(MoneyInput.format(authorization.amount))
    private var current by mutableStateOf<ReceiptRequest?>(null)

    /** O id da caução que o diálogo captura. */
    val authorizationId: String get() = authorization.id

    override val busy: Boolean get() = write.busy

    override val unconfirmed: Boolean get() = write.unconfirmed

    override val closeOnly: Boolean get() = write.closeOnly

    override val message: String? get() = write.message

    /** A captura foi pedida ao servidor e o diálogo mostra a operação. */
    val requested: Boolean get() = !closed && current != null

    /** A entrada está travada (em voo, resultado desconhecido, fechado ou a captura já pedida). */
    val locked: Boolean get() = write.locked || requested

    /** O servidor pediu um turno aberto e há o atalho "Abrir turno". */
    val offersOpenShift: Boolean get() = write.offersOpenShift

    override val canConfirm: Boolean get() = !requested && write.canSend && typedAmount() != null

    override val closesOnEscape: Boolean get() = requested || write.closesOnEscape

    var amount: String
        get() = amountText
        set(value) {
            if (locked) return
            amountText = value
            write.edited()
        }

    /** O erro ao lado do campo do valor. */
    val amountError: String?
        get() =
            when (val parsed = MoneyInput.parse(amountText)) {
                is InputResult.Invalid -> parsed.message
                is InputResult.Empty -> FolioText.AMOUNT_REQUIRED
                is InputResult.Valid -> CardText.AMOUNT_RANGE.takeIf { outOfRange(parsed.value) }
            }

    override fun confirm() {
        if (!canConfirm) return
        val value = typedAmount() ?: return
        val op = operation.newOperation(value)
        if (op == null) {
            write.message = CardText.TEF_NO_TERMINAL
        } else {
            write.send({ requestCapture(value, it) }) { answered(it, op) }
        }
    }

    /** "Abrir turno": quem criou o diálogo o fecha e leva ao caixa. */
    fun openShiftAndClose() {
        if (offersOpenShift) openShift?.invoke()
    }

    fun close() {
        closed = true
        current = null
        operation.close()
        write.close()
    }

    private fun typedAmount(): Money? =
        (MoneyInput.parse(amountText) as? InputResult.Valid)?.value?.takeUnless(::outOfRange)

    /** Lê o NSU e, só com ele, pede a captura ao servidor; sem NSU nada é pedido nem acionado. */
    private suspend fun requestCapture(
        value: Money,
        intent: Intent,
    ): WriteOutcome<Captured> {
        val nsu = source.authorizationNsu(folioId, authorization.id)
        if (nsu.isNullOrBlank()) return WriteOutcome.Cancelled(CardAuthorizationText.NO_NSU)
        return WriteOutcome.Done(Captured(source.capture(folioId, authorization.id, value, intent), nsu))
    }

    private fun answered(
        captured: Captured,
        op: TefOperation,
    ) {
        if (closed) return
        current = captured.request
        operation.begin(op, { flow.retryReport(receipts, op.operationId) }) {
            flow.runCapture(receipts, folioId, captured.request.id, op, captured.nsu)
        }
    }

    /** O pedido de captura e o NSU lido: o NSU nunca aparece no `toString()`. */
    private class Captured(
        val request: ReceiptRequest,
        val nsu: String,
    ) {
        override fun toString(): String = "Captured"
    }

    override fun toString(): String =
        "CardAuthorizationTefCaptureState(busy=$busy, unconfirmed=$unconfirmed, requested=$requested)"
}

/**
 * A confirmação "Liberar a caução de R$ X no terminal TEF?" da [authorization] TEF: sem campo. Lê o NSU da
 * pré-autorização (sem ele, nada é acionado) e passa o NSU ao terminal com o valor pré-autorizado.
 */
@Suppress("LongParameterList") // a porta, o TEF da estação e os avisos para o painel
class CardAuthorizationTefReleaseState(
    private val source: CardAuthorizationSource,
    private val scope: CoroutineScope,
    private val folioId: String,
    private val authorization: CardAuthorization,
    desk: TefDesk,
    private val stillActionable: suspend (CardAuthorization) -> Boolean,
    private val onFinished: () -> Unit,
    onNotice: (String) -> Unit = {},
) : FolioWriteForm {
    private val flow = desk.flow

    /** A operação TEF, depois da confirmação. */
    val operation = TefCautionRun(desk, scope, TefOperationKind.RELEASE, onFinished, onNotice)
    private var closed = false
    private var reading by mutableStateOf(false)
    private var warning by mutableStateOf<String?>(null)

    /** O id da caução que o diálogo libera. */
    val authorizationId: String get() = authorization.id

    /** "Liberar a caução de R$ X no terminal TEF?" */
    val text: String = "Liberar a caução de ${MoneyInput.format(authorization.amount)} no terminal TEF?"

    override val busy: Boolean get() = reading

    override val unconfirmed: Boolean get() = false

    override val closeOnly: Boolean get() = false

    override val message: String? get() = warning

    /** A liberação foi confirmada e o diálogo mostra a operação. */
    val requested: Boolean get() = !closed && operation.started

    override val canConfirm: Boolean get() = !closed && !reading && !operation.started

    override val closesOnEscape: Boolean get() = !reading

    override fun confirm() {
        if (!canConfirm) return
        val op = operation.newOperation(authorization.amount)
        if (op == null) {
            warning = CardText.TEF_NO_TERMINAL
            return
        }
        reading = true
        warning = null
        scope.launch { release(op, readNsu()) }
    }

    /** O NSU lido ou o texto de por que não se segue; só se segue com a caução ainda liberável no servidor. */
    private class NsuRead(
        val nsu: String?,
        val failure: String?,
    ) {
        override fun toString(): String = "NsuRead(failure=$failure)"
    }

    private suspend fun readNsu(): NsuRead =
        try {
            if (stillActionable(source.get(folioId, authorization.id))) {
                val nsu = source.authorizationNsu(folioId, authorization.id)
                if (nsu.isNullOrBlank()) NsuRead(null, CardAuthorizationText.NO_NSU) else NsuRead(nsu, null)
            } else {
                onFinished()
                NsuRead(null, CardAuthorizationText.CHANGED)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiError) {
            NsuRead(null, e.userMessage)
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            NsuRead(null, CardAuthorizationText.NO_NSU)
        }

    private fun release(
        op: TefOperation,
        read: NsuRead,
    ) {
        reading = false
        if (closed) return
        val nsu = read.nsu
        if (nsu == null) {
            warning = read.failure
        } else {
            operation.begin(op, { flow.retryAuthorizationReport(source, op.operationId) }) {
                flow.runRelease(source, folioId, authorization.id, op, nsu)
            }
        }
    }

    fun close() {
        closed = true
        operation.close()
    }

    override fun toString(): String = "CardAuthorizationTefReleaseState(busy=$busy, requested=$requested)"
}
