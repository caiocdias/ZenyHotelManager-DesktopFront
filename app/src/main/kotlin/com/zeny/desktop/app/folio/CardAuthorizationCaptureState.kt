package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.ReceiptRequest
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
import java.math.BigDecimal

private const val FOLIO_CLOSED = "FOLIO_CLOSED"
private const val EXCEEDS_AUTHORIZED = "CARD_CAPTURE_EXCEEDS_AUTHORIZED"
private const val AWAITING_PAYMENT = "AWAITING_PAYMENT"
private const val RECORDED = "RECORDED"
private val MIN_CAPTURE = BigDecimal("0.01")
private val MAX_CAPTURE = BigDecimal("1000000.00")

/** As recusas definitivas da captura que releem a seção: a caução mudou ou o servidor não pode capturar agora. */
private val REREAD_CODES =
    setOf(
        EXCEEDS_AUTHORIZED,
        "CARD_AUTHORIZATION_EXPIRED",
        "CARD_AUTHORIZATION_NOT_ACTIVE",
        "CARD_CAPTURE_IN_PROGRESS",
        "CARD_RELEASE_IN_PROGRESS",
        "PAYMENT_CARD_PROVIDER_NOT_CONFIGURED",
        FOLIO_CLOSED,
    )

/**
 * O diálogo "Capturar" da [authorization] da conta [folioId]: só o campo do valor, preenchido com o valor da caução
 * (captura total; um valor menor é a parcial, e a sobra é do servidor); nenhum dado de cartão (ADR 0017). Valor fora da
 * regra do `Money` desabilita o envio, com o erro ao lado do campo ([amountError]); nada vai à rede. A captura leva uma
 * `Idempotency-Key` por intenção (o `FolioWrite`): a mesma `Intent` enquanto o resultado é desconhecido, com a entrada
 * travada; resposta definitiva gera outra. Depois do `201` ([requested], avisado em [onCaptured]), o diálogo mostra a
 * [situationText] (a situação de cartão do [CardText]) e relê o pedido de recebimento da captura a cada
 * [PIX_POLL_MILLIS], uma leitura por vez, até o pagamento ser registrado (avisado uma vez em [onRecorded]) ou o pedido
 * sair de `AWAITING_PAYMENT`. As recusas por código mostram a mensagem do catálogo (a do valor, ao lado do campo),
 * avisam [onRefused] (a seção é relida) e não acompanham pedido nenhum; `FOLIO_CLOSED` avisa também [onFolioClosed];
 * `CASHIER_SHIFT_REQUIRED` oferece o atalho do turno quando há [openShift]. O `toString()` não leva terminal, bandeira
 * nem final.
 */
@Suppress("LongParameterList", "TooManyFunctions") // as portas, os avisos para o painel e o que a tela expõe
class CardAuthorizationCaptureState(
    private val source: CardAuthorizationSource,
    private val receipts: ReceiptRequestSource,
    scope: CoroutineScope,
    private val folioId: String,
    private val authorization: CardAuthorization,
    private val openShift: (() -> Unit)?,
    private val onCaptured: () -> Unit,
    private val onRecorded: () -> Unit,
    private val onRefused: () -> Unit,
    onFolioClosed: () -> Unit,
) : FolioWriteForm {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val write: FolioWrite =
        FolioWrite(scope, CardText.UNCONFIRMED, CardText.SERVER_UNCONFIRMED, openShift) { code ->
            if (code == EXCEEDS_AUTHORIZED) {
                // O texto vai só ao lado do campo do valor, não também na mensagem do diálogo.
                refusedAmount = write.message
                write.message = null
            }
            if (code == FOLIO_CLOSED) onFolioClosed()
            if (code in REREAD_CODES) onRefused()
        }

    private var closed = false
    private var recordedReported = false
    private var amountText by mutableStateOf(MoneyInput.format(authorization.amount))
    private var amountTouched by mutableStateOf(false)
    private var refusedAmount by mutableStateOf<String?>(null)
    private var current by mutableStateOf<ReceiptRequest?>(null)

    /** O id da caução que o diálogo captura. */
    val authorizationId: String get() = authorization.id

    /** O aviso da última releitura que falhou; some na primeira que dá certo. */
    var pollWarning by mutableStateOf<String?>(null)
        private set

    override val busy: Boolean get() = write.busy

    override val unconfirmed: Boolean get() = write.unconfirmed

    override val closeOnly: Boolean get() = write.closeOnly

    override val message: String? get() = write.message

    /** A captura foi pedida e o diálogo mostra a situação do pedido de recebimento. */
    val requested: Boolean get() = !closed && current != null

    /** A entrada está travada (em voo, resultado desconhecido, fechado ou a captura já pedida). */
    val locked: Boolean get() = write.locked || requested

    /** O servidor pediu um turno aberto e há o atalho "Abrir turno"; sem ele, só o texto aparece. */
    val offersOpenShift: Boolean get() = write.offersOpenShift

    override val canConfirm: Boolean get() = !requested && write.canSend && typedAmount() != null

    override val closesOnEscape: Boolean get() = requested || write.closesOnEscape

    /** O valor digitado (`MoneyField`, `1.234,56`); começa com o valor da caução. */
    var amount: String
        get() = amountText
        set(value) {
            if (locked) return
            amountText = value
            amountTouched = true
            refusedAmount = null
            write.edited()
        }

    /** O erro ao lado do campo: a conferência do valor digitado ou a recusa do servidor. */
    val amountError: String?
        get() =
            refusedAmount
                ?: when (val parsed = MoneyInput.parse(amountText)) {
                    is InputResult.Invalid -> parsed.message
                    is InputResult.Empty -> FolioText.AMOUNT_REQUIRED.takeIf { amountTouched }
                    is InputResult.Valid -> CardText.AMOUNT_RANGE.takeUnless { inRange(parsed.value) }
                }

    /** O que se passa com a captura, em pt-BR; `null` antes do pedido. */
    val situationText: String?
        get() = current?.takeIf { requested }?.let { CardText.situation(it, authorization.terminal).text }

    override fun confirm() {
        if (!canConfirm) return
        val amount = typedAmount() ?: return
        write.send({ WriteOutcome.Done(source.capture(folioId, authorization.id, amount, it)) }) { answered(it) }
    }

    /** "Abrir turno": quem criou o diálogo o fecha e leva ao caixa. Sem o atalho, nada. */
    fun openShiftAndClose() {
        if (offersOpenShift) openShift?.invoke()
    }

    /** Fecha o diálogo: para a releitura, descarta a em voo e apaga o pedido do estado. */
    fun close() {
        closed = true
        current = null
        write.close()
        jobs.cancel()
    }

    private fun inRange(value: Money) = value.amount >= MIN_CAPTURE && value.amount <= MAX_CAPTURE

    private fun typedAmount(): Money? = (MoneyInput.parse(amountText) as? InputResult.Valid)?.value?.takeIf(::inRange)

    private fun answered(response: ReceiptRequest) {
        if (closed) return
        refusedAmount = null
        update(response)
        onCaptured()
        poll(response.id)
    }

    private fun update(response: ReceiptRequest) {
        current = response
        if (response.status == RECORDED && !recordedReported) {
            recordedReported = true
            onRecorded()
        }
    }

    /** Relê o pedido a cada intervalo, uma leitura por vez, até sair de `AWAITING_PAYMENT` ou o fechamento. */
    private fun poll(id: String) {
        ownScope.launch {
            while (current?.status == AWAITING_PAYMENT) {
                delay(PIX_POLL_MILLIS)
                val read =
                    try {
                        receipts.get(folioId, id)
                    } catch (
                        // A falha só avisa; a próxima releitura tenta de novo.
                        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                    ) {
                        currentCoroutineContext().ensureActive()
                        if (!closed) pollWarning = CardText.POLL_FAILED
                        null
                    }
                currentCoroutineContext().ensureActive()
                if (closed) return@launch
                if (read != null) {
                    pollWarning = null
                    update(read)
                }
            }
        }
    }

    override fun toString(): String =
        "CardAuthorizationCaptureState(busy=$busy, unconfirmed=$unconfirmed, requested=$requested)"
}
