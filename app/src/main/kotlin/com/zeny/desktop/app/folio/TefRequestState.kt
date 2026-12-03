package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefSale
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.facade.CardReceiptProblem
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.TefReceiptInput
import com.zeny.desktop.core.facade.problems
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.UUID

private const val FOLIO_CLOSED = "FOLIO_CLOSED"
private const val PAYMENT_INVALID = "PAYMENT_INVALID"

/**
 * O diálogo "Cartão TEF" da conta [folioId]: o valor, "Crédito" ou "Débito" (padrão crédito) e "Depósito (sinal)"
 * (padrão desligado), mais nada (ADR 0017). O pedido leva uma `Idempotency-Key` por intenção (o `FolioWrite`). Feito
 * o pedido ([requested]), o simulador do terminal da estação ([prompt]) espera "Aprovar" ou "Recusar" ([approve],
 * [decline]) e o [TefDesk.flow] passa a venda, reporta ao servidor e confirma ou desfaz no terminal; o [outcome] é o
 * fim, em pt-BR ([resultText]). A venda corre no [scope] de quem abriu o diálogo, não no do diálogo: fechar com o
 * reporte em voo não o cancela, e um `RECORDED` tardio ainda chama [onRecorded] (a conta é relida). Fechar antes da
 * escolha no simulador o cancela (nada é reportado). O front nunca muda o saldo por conta própria. O `toString()` não
 * leva terminal, bandeira nem final (ADR 0017).
 */
@Suppress("LongParameterList", "TooManyFunctions") // a porta, o TEF da estação, os avisos e o que a tela expõe
class TefRequestState(
    private val source: ReceiptRequestSource,
    private val scope: CoroutineScope,
    private val folioId: String,
    private val desk: TefDesk,
    openShift: (() -> Unit)?,
    private val onRecorded: () -> Unit,
    onFolioClosed: () -> Unit,
    private val onListChanged: () -> Unit = {},
    private val onNotice: (String) -> Unit = {},
) : FolioWriteForm {
    private val openShiftShortcut = openShift
    private val write: FolioWrite =
        FolioWrite(scope, CardText.TEF_UNCONFIRMED, CardText.TEF_SERVER_UNCONFIRMED, openShift) { code ->
            when (code) {
                FOLIO_CLOSED -> {
                    onFolioClosed()
                }

                PAYMENT_INVALID -> {
                    // O texto vai só ao lado do campo do valor, não também na mensagem do diálogo.
                    errors = mapOf(CardReceiptProblem.AMOUNT to write.message.orEmpty())
                    write.message = null
                }
            }
        }

    private var closed = false
    private var recordedReported = false
    private var chosen = false
    private var sale: TefSale? = null
    private var amountText by mutableStateOf("")
    private var depositValue by mutableStateOf(false)
    private var methodValue by mutableStateOf(CardMethod.CREDIT)
    private var current by mutableStateOf<ReceiptRequest?>(null)
    private var running by mutableStateOf(false)
    private var finished by mutableStateOf<TefSaleOutcome?>(null)

    override val busy: Boolean get() = write.busy

    override val unconfirmed: Boolean get() = write.unconfirmed

    override val closeOnly: Boolean get() = write.closeOnly

    override val message: String? get() = write.message

    /** O problema do último pedido recusado, com o texto ao lado do campo. */
    var errors by mutableStateOf<Map<CardReceiptProblem, String>>(emptyMap())
        private set

    /** O pedido foi feito e o diálogo mostra a venda. */
    val requested: Boolean get() = !closed && current != null

    /** As entradas estão travadas (em voo, resultado desconhecido, fechado ou o pedido já feito). */
    val locked: Boolean get() = write.locked || requested

    /** A venda corre no terminal ou o reporte está em voo; "Repetir o reporte" não vale nesse tempo. */
    val reporting: Boolean get() = running

    /** O fim da venda; `null` enquanto ela corre. */
    val outcome: TefSaleOutcome? get() = finished

    /** O servidor pediu um turno aberto e há o atalho "Abrir turno"; sem ele, só o texto aparece. */
    val offersOpenShift: Boolean get() = write.offersOpenShift

    override val canConfirm: Boolean get() = !requested && write.canSend

    override val closesOnEscape: Boolean get() = requested || write.closesOnEscape

    var amount: String
        get() = amountText
        set(value) = edit(CardReceiptProblem.AMOUNT) { amountText = value }

    var method: CardMethod
        get() = methodValue
        set(value) = edit(null) { methodValue = value }

    var deposit: Boolean
        get() = depositValue
        set(value) = edit(null) { depositValue = value }

    /** A venda à espera de "Aprovar" ou "Recusar" no simulador; `null` fora desse momento. */
    val prompt: TefSale?
        get() {
            val waiting = desk.simulator.prompt?.operationId
            return sale?.takeIf { requested && it.saleId == waiting }
        }

    /**
     * O que o diálogo mostra enquanto a venda corre sem o simulador na tela: "Aguardando o terminal…" antes da escolha
     * (a venda espera a vez, com outra no terminal) e "Registrando a venda na conta…" depois dela.
     */
    val progressText: String?
        get() =
            when {
                closed || !running || prompt != null -> null
                chosen -> CardText.TEF_REPORTING
                else -> CardText.TEF_WAITING
            }

    /** O texto do fim da venda, em pt-BR; `null` enquanto ela corre. */
    val resultText: String?
        get() =
            when (val done = finished) {
                null -> null
                is TefSaleOutcome.Recorded -> CardText.TEF_RECORDED
                is TefSaleOutcome.Declined -> done.text
                is TefSaleOutcome.Undone -> done.text
                is TefSaleOutcome.Held -> done.text
            }

    /** A bandeira e o final da venda registrada, só para a tela; `null` sem eles. */
    val cardLine: String?
        get() =
            (finished as? TefSaleOutcome.Recorded)?.let {
                listOfNotNull(it.brand, it.last4?.let { last4 -> "final $last4" }).joinToString(" ").ifEmpty { null }
            }

    /** "Repetir o reporte": só onde a venda ficou retida com o que repetir e nenhum reporte corre. */
    val canRetry: Boolean get() = !closed && !running && (finished as? TefSaleOutcome.Held)?.canRetry == true

    override fun confirm() {
        if (!canConfirm) return
        val input = typedInput() ?: return
        val terminal = desk.station.terminalId
        if (terminal == null) {
            write.message = CardText.TEF_NO_TERMINAL
        } else {
            write.send({ WriteOutcome.Done(source.requestTef(folioId, input, it)) }) { answered(it, input, terminal) }
        }
    }

    /** "Abrir turno": quem criou o diálogo o fecha e leva ao caixa. Sem o atalho, nada. */
    fun openShiftAndClose() {
        if (offersOpenShift) openShiftShortcut?.invoke()
    }

    /** "Aprovar" no simulador; a segunda escolha da mesma venda é ignorada. */
    fun approve() = choose(true)

    /** "Recusar" no simulador. */
    fun decline() = choose(false)

    /** "Repetir o reporte": o flow repete o reporte da venda retida, com chave nova. */
    fun retryReport() {
        val id = sale?.saleId
        if (!canRetry || id == null) return
        running = true
        scope.launch { finish { desk.flow.retryReport(source, id) } }
    }

    /**
     * Fecha o diálogo; antes da escolha, cancela a venda, esteja ela no simulador ou ainda à espera do terminal. O
     * reporte em voo segue (e confirma).
     */
    fun close() {
        val id = sale?.saleId
        if (id != null && running && !chosen) desk.simulator.cancel(id)
        closed = true
        current = null
        write.close()
    }

    private fun choose(approve: Boolean) {
        if (prompt == null) return
        chosen = true
        desk.simulator.choose(approve)
    }

    private fun edit(
        problem: CardReceiptProblem?,
        change: () -> Unit,
    ) {
        if (locked) return
        change()
        write.edited()
        if (problem != null) errors = errors - problem
    }

    /** A entrada conferida; `null` com o texto em [message] ou em [errors] (nada vai à rede). */
    private fun typedInput(): TefReceiptInput? {
        val amount = MoneyInput.parse(amountText)
        write.message =
            when (amount) {
                is InputResult.Invalid -> amount.message
                is InputResult.Empty -> FolioText.AMOUNT_REQUIRED
                is InputResult.Valid -> null
            }
        if (amount !is InputResult.Valid || write.message != null) return null
        val input = TefReceiptInput(amount.value, methodValue, depositValue)
        errors = input.problems().associateWith { CardText.AMOUNT_RANGE }
        return input.takeIf { errors.isEmpty() }
    }

    private fun answered(
        response: ReceiptRequest,
        input: TefReceiptInput,
        terminal: String,
    ) {
        if (closed) return
        errors = emptyMap()
        current = response
        onListChanged()
        val started = TefSale(UUID.randomUUID().toString(), input.amount, input.method, terminal)
        sale = started
        running = true
        // No escopo de quem abriu o diálogo: fechá-lo não cancela a venda em curso (o flow roda no dele).
        scope.launch { finish { desk.flow.run(source, folioId, response.id, started) } }
    }

    /** Espera o fim da venda e o mostra; um `RECORDED` relê a conta uma vez, mesmo com o diálogo já fechado. */
    private suspend fun finish(sale: suspend () -> TefSaleOutcome) {
        val result =
            try {
                sale()
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                TefSaleOutcome.Held(CardText.TEF_UNEXPECTED, canRetry = false)
            }
        if (result is TefSaleOutcome.Recorded && !recordedReported) {
            recordedReported = true
            onRecorded()
        }
        running = false
        if (!closed) {
            finished = result
        } else {
            // Com o diálogo fechado, o que pede atenção vai ao aviso da conta.
            when (result) {
                is TefSaleOutcome.Held -> onNotice(result.text)
                is TefSaleOutcome.Undone -> onNotice(result.text)
                else -> Unit
            }
        }
    }

    override fun toString(): String = "TefRequestState(busy=$busy, unconfirmed=$unconfirmed, requested=$requested)"
}
