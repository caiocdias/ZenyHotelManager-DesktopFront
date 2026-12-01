package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestInput
import com.zeny.desktop.core.facade.ReceiptRequestProblem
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
import java.time.ZoneId

/** O intervalo da releitura do pedido com o diálogo aberto: o pin não publica evento de tempo real da cobrança. */
internal const val PIX_POLL_MILLIS = 5_000L

private const val DEFAULT_EXPIRY = "30"
private const val FOLIO_CLOSED = "FOLIO_CLOSED"
private const val PAYMENT_INVALID = "PAYMENT_INVALID"
private const val PENDING = "PENDING"
private const val SUCCEEDED = "SUCCEEDED"
private const val AWAITING = "AWAITING_PAYMENT"
private const val RECORDED = "RECORDED"
private const val UNALLOCATED = "UNALLOCATED"
private val FINAL_STATUSES = setOf("RECORDED", "UNALLOCATED")
private val FINAL_CHARGES = setOf("FAILED", "EXPIRED")

/**
 * O diálogo "Pedir Pix" da conta [folioId]: o valor, "Depósito (sinal)" (padrão desligado) e a "Validade (minutos)"
 * (padrão 30, de 1 a 10080; vai sempre explícita). O valor e a validade são conferidos antes da rede ([errors]). O
 * pedido leva uma `Idempotency-Key` por intenção (o `FolioWrite`): a mesma `Intent` enquanto o resultado é
 * desconhecido, com as entradas travadas; resposta definitiva gera outra. Feito o pedido ([requested]), o diálogo
 * passa a mostrar o resultado e não pede de novo.
 *
 * O [copyAndPaste] só existe com a cobrança `PENDING` e não segurada (`held`); [copy] o entrega a quem o escreve na
 * área de transferência, só no clique, com o aviso [copyNotice]. Ele nunca vai a log, `toString` nem disco, e
 * [close] o apaga do estado. A situação é acompanhada por uma releitura a cada [PIX_POLL_MILLIS], uma por vez, que
 * para ao fechar, com o pedido `RECORDED` ou `UNALLOCATED` ou com a cobrança `FAILED` ou `EXPIRED` (a `SUCCEEDED`
 * com o pedido ainda aguardando continua: o servidor registra depois); a que chega depois de fechar é descartada. Só
 * o pedido `RECORDED` chama [onRecorded] (a conta é relida): o front nunca muda o saldo por conta própria. O
 * `FOLIO_CLOSED` chama [onFolioClosed]. O [onListChanged] relê só a lista "Pedidos de recebimento" (com o pedido
 * criado e com o que chega a `UNALLOCATED`). O [readZone] é o fuso do hotel para a validade (`null`: a data UTC) e
 * não lança.
 */
@Suppress("LongParameterList", "TooManyFunctions") // a porta, a conta, o fuso e os dois avisos para o painel
class PixRequestState(
    private val source: ReceiptRequestSource,
    scope: CoroutineScope,
    private val folioId: String,
    private val openShift: (() -> Unit)?,
    private val readZone: suspend () -> ZoneId?,
    private val onRecorded: () -> Unit,
    onFolioClosed: () -> Unit,
    private val onListChanged: () -> Unit = {},
) : FolioWriteForm {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val write: FolioWrite =
        FolioWrite(scope, PixText.UNCONFIRMED, PixText.SERVER_UNCONFIRMED, openShift) { code ->
            when (code) {
                FOLIO_CLOSED -> {
                    onFolioClosed()
                }

                PAYMENT_INVALID -> {
                    // O texto vai só ao lado do campo do valor, não também na mensagem do diálogo.
                    errors = mapOf(ReceiptRequestProblem.AMOUNT to write.message.orEmpty())
                    write.message = null
                }
            }
        }

    private var closed = false
    private var confirming by mutableStateOf(false)
    private var recordedReported = false
    private var amountText by mutableStateOf("")
    private var depositValue by mutableStateOf(false)
    private var expiryText by mutableStateOf(DEFAULT_EXPIRY)
    private var current by mutableStateOf<ReceiptRequest?>(null)
    private var zone by mutableStateOf<ZoneId?>(null)

    override val busy: Boolean get() = write.busy || confirming

    override val unconfirmed: Boolean get() = write.unconfirmed

    override val closeOnly: Boolean get() = write.closeOnly

    override val message: String? get() = write.message

    /** Os problemas do último pedido recusado, cada um com o texto ao lado do campo. */
    var errors by mutableStateOf<Map<ReceiptRequestProblem, String>>(emptyMap())
        private set

    /** O aviso do último envio da releitura que falhou; some na primeira que dá certo. */
    var pollWarning by mutableStateOf<String?>(null)
        private set

    /** O aviso de que o copia e cola foi para a área de transferência. */
    var copyNotice by mutableStateOf<String?>(null)
        private set

    /** O pedido foi feito e o diálogo mostra o resultado. */
    val requested: Boolean get() = !closed && current != null

    /** As entradas estão travadas (em voo, resultado desconhecido, fechado ou o pedido já feito). */
    val locked: Boolean get() = write.locked || requested || confirming

    /** O servidor pediu um turno aberto e há o atalho "Abrir turno"; sem ele, só o texto aparece. */
    val offersOpenShift: Boolean get() = write.offersOpenShift

    override val canConfirm: Boolean get() = !requested && !confirming && write.canSend

    override val closesOnEscape: Boolean get() = requested || write.closesOnEscape

    /** O valor digitado (`MoneyField`, `1.234,56`). */
    var amount: String
        get() = amountText
        set(value) = edit(ReceiptRequestProblem.AMOUNT) { amountText = value }

    var deposit: Boolean
        get() = depositValue
        set(value) = edit(null) { depositValue = value }

    /** A validade em minutos, como o texto digitado. */
    var expiresInMinutes: String
        get() = expiryText
        set(value) = edit(ReceiptRequestProblem.EXPIRY) { expiryText = value }

    /** O copia e cola: só com a cobrança `PENDING` e não segurada; `null` em qualquer outro caso e depois de fechar. */
    val copyAndPaste: String?
        get() = shownPix()?.takeIf { !it.held && it.chargeStatus == PENDING }?.copyAndPaste

    /** A validade da cobrança em `dd/MM/aaaa HH:mm` no fuso do hotel. */
    val expiresAtText: String? get() = shownPix()?.let { FolioText.expiresAt(it.expiresAt, zone) }

    /** A situação do pedido, em pt-BR. */
    val statusText: String? get() = current?.takeIf { requested }?.let { PixText.requestStatus(it.status) }

    /** A situação da cobrança, em pt-BR. */
    val chargeText: String? get() = shownPix()?.let { PixText.chargeStatus(it.chargeStatus) }

    /** A situação do envio da cobrança ao provedor, em pt-BR. */
    val sendText: String? get() = shownPix()?.let { PixText.sendStatus(it.requestStatus) }

    /** O que a tela explica: pagamento em conferência, confirmado e ainda a registrar, ou copia e cola que não veio. */
    val warning: String?
        get() {
            val pix = shownPix() ?: return null
            return when {
                pix.held -> {
                    PixText.HELD
                }

                pix.chargeStatus == SUCCEEDED && current?.status == AWAITING -> {
                    PixText.CONFIRMED
                }

                pix.copyAndPaste == null && pix.requestStatus == PENDING && pix.chargeStatus == PENDING -> {
                    PixText.PENDING_COPY_AND_PASTE
                }

                else -> {
                    null
                }
            }
        }

    init {
        ownScope.launch { zone = readZone() }
    }

    override fun confirm() {
        if (!canConfirm) return
        val input = typedInput() ?: return
        // Uma repetição com a mesma chave devolve a resposta guardada, que pode já estar velha.
        val replayed = write.unconfirmed
        write.send({ WriteOutcome.Done(source.request(folioId, input, it)) }) { answered(it, replayed) }
    }

    /** "Copiar": entrega o copia e cola a [write] (a área de transferência), só quando ele aparece. */
    fun copy(write: (String) -> Unit) {
        val text = copyAndPaste ?: return
        write(text)
        copyNotice = PixText.COPIED
    }

    /** "Abrir turno": quem criou o diálogo o fecha e leva ao caixa. Sem o atalho, nada. */
    fun openShiftAndClose() {
        if (offersOpenShift) openShift?.invoke()
    }

    /** Fecha o diálogo: para a releitura, descarta a em voo e apaga do estado o pedido, com o copia e cola. */
    fun close() {
        closed = true
        current = null
        copyNotice = null
        write.close()
        jobs.cancel()
    }

    private fun shownPix() = current?.takeIf { requested }?.pix

    private fun edit(
        problem: ReceiptRequestProblem?,
        change: () -> Unit,
    ) {
        if (locked) return
        change()
        write.edited()
        if (problem != null) errors = errors - problem
    }

    /** A entrada conferida; `null` com o texto em [message] ou em [errors] (nada vai à rede). */
    private fun typedInput(): ReceiptRequestInput? {
        val amount = MoneyInput.parse(amountText)
        write.message =
            when (amount) {
                is InputResult.Invalid -> amount.message
                is InputResult.Empty -> FolioText.AMOUNT_REQUIRED
                is InputResult.Valid -> null
            }
        val minutes = expiryText.trim().toIntOrNull()
        if (amount !is InputResult.Valid || write.message != null) return null
        val input = ReceiptRequestInput(amount.value, depositValue, minutes ?: 0)
        errors =
            input.problems().associateWith {
                when (it) {
                    ReceiptRequestProblem.AMOUNT -> PixText.AMOUNT_RANGE
                    ReceiptRequestProblem.EXPIRY -> PixText.EXPIRY_RANGE
                }
            }
        return input.takeIf { errors.isEmpty() }
    }

    private fun answered(
        response: ReceiptRequest,
        replayed: Boolean,
    ) {
        if (closed) return
        errors = emptyMap()
        if (replayed) {
            confirmReplay(response)
        } else {
            show(response)
        }
    }

    /** A resposta guardada só aparece depois de uma leitura; sem ela, vai sem o copia e cola (a releitura o traz). */
    private fun confirmReplay(stored: ReceiptRequest) {
        confirming = true
        ownScope.launch {
            val fresh =
                try {
                    source.get(folioId, stored.id)
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    null
                }
            currentCoroutineContext().ensureActive()
            confirming = false
            if (closed) return@launch
            show(fresh ?: stored.copy(pix = stored.pix?.copy(copyAndPaste = null)))
        }
    }

    private fun show(response: ReceiptRequest) {
        update(response)
        onListChanged()
        poll(response.id)
    }

    private fun update(response: ReceiptRequest) {
        current = response
        if (response.status == RECORDED && !recordedReported) {
            recordedReported = true
            onRecorded()
        }
    }

    /** Relê o pedido a cada intervalo, uma leitura por vez, até um estado final ou o fechamento. */
    private fun poll(id: String) {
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
                        if (!closed) pollWarning = PixText.POLL_FAILED
                        null
                    }
                currentCoroutineContext().ensureActive()
                if (closed) return@launch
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
        return request.status in FINAL_STATUSES || request.pix?.chargeStatus in FINAL_CHARGES
    }

    override fun toString(): String = "PixRequestState(busy=$busy, unconfirmed=$unconfirmed, requested=$requested)"
}
