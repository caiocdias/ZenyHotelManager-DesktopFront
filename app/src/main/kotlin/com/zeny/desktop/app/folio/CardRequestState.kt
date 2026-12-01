package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.facade.CardReceiptInput
import com.zeny.desktop.core.facade.CardReceiptProblem
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.problems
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
private const val PAYMENT_INVALID = "PAYMENT_INVALID"
private const val TERMINAL_UNKNOWN = "CARD_TERMINAL_UNKNOWN"
private const val RECORDED = "RECORDED"
private const val UNALLOCATED = "UNALLOCATED"
private val FINAL_STATUSES = setOf(RECORDED, UNALLOCATED)
private val FINAL_CHARGES = setOf("FAILED", "EXPIRED")

/**
 * O diálogo "Cartão no terminal" da conta [folioId]: o valor, "Crédito" ou "Débito" (padrão crédito), o terminal
 * (entre os apelidos de [terminals], lista que o servidor mandou; com um só, já escolhido) e "Depósito (sinal)"
 * (padrão desligado). O valor e o terminal são conferidos antes da rede ([errors]). O pedido leva uma
 * `Idempotency-Key` por intenção (o `FolioWrite`): a mesma `Intent` enquanto o resultado é desconhecido, com as
 * entradas travadas; resposta definitiva gera outra. Feito o pedido ([requested]), o diálogo mostra a
 * [situationText] (a tabela do [CardText]) e acompanha o pedido por uma releitura a cada [PIX_POLL_MILLIS], uma por
 * vez, até `RECORDED`, `UNALLOCATED` ou a cobrança `FAILED` ou `EXPIRED`; a releitura que chega depois de fechar ou
 * de [askAgain] é descartada. Só o pedido `RECORDED` chama [onRecorded] (a conta é relida): o front nunca muda o
 * saldo por conta própria. [askAgain] só vale onde [canAskAgain] (nunca com a venda retida) e abre outra intenção,
 * com chave nova e as mesmas entradas. O `CARD_TERMINAL_UNKNOWN` relê a lista (avisada em [onTerminalsRead]) e não
 * repete sozinho. O `toString()` não leva terminal, bandeira, final nem adquirente (ADR 0017).
 */
@Suppress("LongParameterList", "TooManyFunctions") // a porta, a lista, os avisos para o painel e o que a tela expõe
class CardRequestState(
    private val source: ReceiptRequestSource,
    scope: CoroutineScope,
    private val folioId: String,
    terminals: List<String>,
    private val openShift: (() -> Unit)?,
    private val onRecorded: () -> Unit,
    onFolioClosed: () -> Unit,
    private val onListChanged: () -> Unit = {},
    private val onTerminalsRead: (List<String>) -> Unit = {},
) : FolioWriteForm {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val write: FolioWrite =
        FolioWrite(scope, CardText.UNCONFIRMED, CardText.SERVER_UNCONFIRMED, openShift) { code ->
            when (code) {
                FOLIO_CLOSED -> {
                    onFolioClosed()
                }

                PAYMENT_INVALID -> {
                    // O texto vai só ao lado do campo do valor, não também na mensagem do diálogo.
                    errors = mapOf(CardReceiptProblem.AMOUNT to write.message.orEmpty())
                    write.message = null
                }

                TERMINAL_UNKNOWN -> {
                    write.message = CardText.TERMINAL_UNKNOWN
                    rereadTerminals()
                }
            }
        }

    private var closed = false
    private var generation = 0
    private var pollJob: Job? = null
    private var terminalsJob: Job? = null
    private var recordedReported = false
    private var amountText by mutableStateOf("")
    private var depositValue by mutableStateOf(false)
    private var methodValue by mutableStateOf(CardMethod.CREDIT)
    private var terminalValue by mutableStateOf(terminals.singleOrNull())
    private var current by mutableStateOf<ReceiptRequest?>(null)

    /** Os apelidos dos terminais que o servidor lista, na ordem dele. */
    var terminals by mutableStateOf(terminals)
        private set

    override val busy: Boolean get() = write.busy

    override val unconfirmed: Boolean get() = write.unconfirmed

    override val closeOnly: Boolean get() = write.closeOnly

    override val message: String? get() = write.message

    /** Os problemas do último pedido recusado, cada um com o texto ao lado do campo. */
    var errors by mutableStateOf<Map<CardReceiptProblem, String>>(emptyMap())
        private set

    /** O aviso da última releitura que falhou; some na primeira que dá certo. */
    var pollWarning by mutableStateOf<String?>(null)
        private set

    /** O pedido foi feito e o diálogo mostra a situação. */
    val requested: Boolean get() = !closed && current != null

    /** As entradas estão travadas (em voo, resultado desconhecido, fechado ou o pedido já feito). */
    val locked: Boolean get() = write.locked || requested

    /** O servidor pediu um turno aberto e há o atalho "Abrir turno"; sem ele, só o texto aparece. */
    val offersOpenShift: Boolean get() = write.offersOpenShift

    override val canConfirm: Boolean get() = !requested && write.canSend

    override val closesOnEscape: Boolean get() = requested || write.closesOnEscape

    /** O valor digitado (`MoneyField`, `1.234,56`). */
    var amount: String
        get() = amountText
        set(value) = edit(CardReceiptProblem.AMOUNT) { amountText = value }

    var method: CardMethod
        get() = methodValue
        set(value) = edit(null) { methodValue = value }

    /** O apelido do terminal escolhido; `null` enquanto não escolheu. */
    var terminal: String?
        get() = terminalValue
        set(value) = edit(CardReceiptProblem.TERMINAL) { terminalValue = value }

    var deposit: Boolean
        get() = depositValue
        set(value) = edit(null) { depositValue = value }

    /** O que fazer agora, em pt-BR (a tabela do [CardText]); `null` antes do pedido. */
    val situationText: String? get() = situation()?.text

    /** "Pedir de novo" só onde o saldo não mudou e nada ficou retido. */
    val canAskAgain: Boolean get() = situation()?.canAskAgain == true

    /** O rótulo da verificação da venda, quando o servidor a manda. */
    val verificationText: String?
        get() = shown()?.card?.verification?.let(CardText::verification)

    override fun confirm() {
        if (!canConfirm) return
        val input = typedInput() ?: return
        write.send({ WriteOutcome.Done(source.requestCard(folioId, input, it)) }) { answered(it) }
    }

    /** "Abrir turno": quem criou o diálogo o fecha e leva ao caixa. Sem o atalho, nada. */
    fun openShiftAndClose() {
        if (offersOpenShift) openShift?.invoke()
    }

    /** "Pedir de novo": fecha o pedido atual (a releitura dele para) e destrava as mesmas entradas, com chave nova. */
    fun askAgain() {
        if (!canAskAgain) return
        discardCurrent()
        errors = emptyMap()
        pollWarning = null
        recordedReported = false
        write.edited()
    }

    /** Fecha o diálogo: para a releitura, descarta a em voo e apaga o pedido do estado. */
    fun close() {
        closed = true
        current = null
        generation++
        write.close()
        jobs.cancel()
    }

    private fun shown() = current?.takeIf { requested }

    private fun situation(): CardSituation? = shown()?.let { CardText.situation(it, terminalValue) }

    private fun discardCurrent() {
        generation++
        pollJob?.cancel()
        pollJob = null
        current = null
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
    private fun typedInput(): CardReceiptInput? {
        val amount = MoneyInput.parse(amountText)
        write.message =
            when (amount) {
                is InputResult.Invalid -> amount.message
                is InputResult.Empty -> FolioText.AMOUNT_REQUIRED
                is InputResult.Valid -> null
            }
        if (amount !is InputResult.Valid || write.message != null) return null
        val input = CardReceiptInput(amount.value, methodValue, terminalValue.orEmpty(), depositValue)
        errors =
            input.problems().associateWith {
                when (it) {
                    CardReceiptProblem.AMOUNT -> CardText.AMOUNT_RANGE
                    CardReceiptProblem.TERMINAL -> CardText.TERMINAL_REQUIRED
                }
            }
        return input.takeIf { errors.isEmpty() }
    }

    private fun answered(response: ReceiptRequest) {
        if (closed) return
        errors = emptyMap()
        update(response)
        onListChanged()
        poll(response.id, generation)
    }

    private fun update(response: ReceiptRequest) {
        current = response
        if (response.status == RECORDED && !recordedReported) {
            recordedReported = true
            onRecorded()
        }
    }

    /** Relê a lista de terminais; a falha mantém a lista. A escolha antiga some: o usuário escolhe outra. */
    private fun rereadTerminals() {
        terminalValue = null
        // Uma leitura por vez: a anterior (que pode chegar depois) é cancelada e descartada.
        terminalsJob?.cancel()
        terminalsJob =
            ownScope.launch {
                val read =
                    try {
                        source.cardTerminals()
                    } catch (
                        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                    ) {
                        currentCoroutineContext().ensureActive()
                        null
                    }
                currentCoroutineContext().ensureActive()
                if (closed || read == null) return@launch
                terminals = read
                // Só preenche se o usuário não escolheu nada nesse meio tempo.
                if (terminalValue == null) terminalValue = read.singleOrNull()
                onTerminalsRead(read)
            }
    }

    /** Relê o pedido a cada intervalo, uma leitura por vez, até um estado final, o fechamento ou "Pedir de novo". */
    private fun poll(
        id: String,
        mine: Int,
    ) {
        pollJob =
            ownScope.launch {
                while (!finished()) {
                    delay(PIX_POLL_MILLIS)
                    val read =
                        try {
                            source.get(folioId, id)
                        } catch (
                            // A falha só avisa; a próxima releitura tenta de novo.
                            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                        ) {
                            currentCoroutineContext().ensureActive()
                            if (!closed && mine == generation) pollWarning = CardText.POLL_FAILED
                            null
                        }
                    currentCoroutineContext().ensureActive()
                    if (closed || mine != generation) return@launch
                    if (read != null) {
                        pollWarning = null
                        val becameUnallocated = read.status == UNALLOCATED && current?.status != UNALLOCATED
                        update(read)
                        // O pedido saiu da lista "aguardando": só a lista é relida, nunca a conta (o saldo não muda).
                        if (becameUnallocated) onListChanged()
                    }
                }
            }
    }

    private fun finished(): Boolean {
        val request = current ?: return true
        return request.status in FINAL_STATUSES || request.card?.chargeStatus in FINAL_CHARGES
    }

    override fun toString(): String = "CardRequestState(busy=$busy, unconfirmed=$unconfirmed, requested=$requested)"
}
