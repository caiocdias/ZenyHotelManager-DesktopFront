package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationInput
import com.zeny.desktop.core.facade.CardReceiptProblem
import com.zeny.desktop.core.facade.problems
import com.zeny.desktop.core.http.Intent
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
private const val TERMINAL_UNKNOWN = "CARD_TERMINAL_UNKNOWN"
private const val VALIDATION_FAILED = "VALIDATION_FAILED"
private const val PENDING = "PENDING"

/**
 * O diálogo "Caução no terminal" da conta [folioId]: o valor e o terminal (entre os apelidos de [terminals], lista que
 * o servidor mandou; com um só, já escolhido); nenhum outro campo (ADR 0017). Valor fora da regra do `Money` e terminal
 * não escolhido desabilitam o envio, com o erro ao lado do campo ([errors]); nada vai à rede. O pedido leva uma
 * `Idempotency-Key` por intenção (o `FolioWrite`): a mesma `Intent` enquanto o resultado é desconhecido, com as
 * entradas travadas; resposta definitiva gera outra. Feito o pedido ([requested], avisado em [onCreated]), o diálogo
 * mostra a [situationText] e relê a caução a cada [PIX_POLL_MILLIS], uma por vez, até o `status` sair de `PENDING`
 * (`AUTHORIZED`, `DECLINED`, `EXPIRED` ou valor desconhecido); fica na tela até [close], que para a releitura e
 * descarta a que está em voo. `CARD_TERMINAL_UNKNOWN` relê a lista (por [receipts], avisada em [onTerminalsRead]) e
 * marca o terminal; `FOLIO_CLOSED` avisa [onFolioClosed]; as demais recusas mostram a mensagem do catálogo e mantêm
 * o diálogo. O `toString()` não leva terminal, bandeira nem final (ADR 0017).
 */
@Suppress("LongParameterList", "TooManyFunctions") // as portas, a lista, os avisos para o painel e o que a tela expõe
class CardAuthorizationRequestState(
    private val source: CardAuthorizationSource,
    private val receipts: ReceiptRequestSource,
    scope: CoroutineScope,
    private val folioId: String,
    terminals: List<String>,
    private val onCreated: () -> Unit,
    onFolioClosed: () -> Unit,
    private val onTerminalsRead: (List<String>) -> Unit = {},
) : FolioWriteForm {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val write: FolioWrite =
        FolioWrite(scope, CardText.UNCONFIRMED, CardText.SERVER_UNCONFIRMED, null) { code ->
            when (code) {
                FOLIO_CLOSED -> {
                    onFolioClosed()
                }

                VALIDATION_FAILED -> {
                    fieldRefusals()
                }

                TERMINAL_UNKNOWN -> {
                    // O texto vai só ao lado do campo do terminal, não também na mensagem do diálogo.
                    refusedErrors = mapOf(CardReceiptProblem.TERMINAL to write.message.orEmpty())
                    write.message = null
                    rereadTerminals()
                }
            }
        }

    private var closed = false
    private var generation = 0
    private var pollJob: Job? = null
    private var terminalsJob: Job? = null
    private var amountText by mutableStateOf("")
    private var amountTouched by mutableStateOf(false)
    private var terminalValue by mutableStateOf(terminals.singleOrNull())
    private var current by mutableStateOf<CardAuthorization?>(null)
    private var refusedErrors by mutableStateOf<Map<CardReceiptProblem, String>>(emptyMap())
    private var refusedFields: List<FieldError> = emptyList()

    /** Os apelidos dos terminais que o servidor lista, na ordem dele. */
    var terminals by mutableStateOf(terminals)
        private set

    /** O aviso da última releitura que falhou; some na primeira que dá certo. */
    var pollWarning by mutableStateOf<String?>(null)
        private set

    override val busy: Boolean get() = write.busy

    override val unconfirmed: Boolean get() = write.unconfirmed

    override val closeOnly: Boolean get() = write.closeOnly

    override val message: String? get() = write.message

    /** A caução foi pedida e o diálogo mostra a situação. */
    val requested: Boolean get() = !closed && current != null

    /** As entradas estão travadas (em voo, resultado desconhecido, fechado ou o pedido já feito). */
    val locked: Boolean get() = write.locked || requested

    override val canConfirm: Boolean get() = !requested && write.canSend && typedInput() != null

    override val closesOnEscape: Boolean get() = requested || write.closesOnEscape

    /** O valor digitado (`MoneyField`, `1.234,56`). */
    var amount: String
        get() = amountText
        set(value) {
            if (locked) return
            amountText = value
            amountTouched = true
            edited(CardReceiptProblem.AMOUNT)
        }

    /** O apelido do terminal escolhido; `null` enquanto não escolheu. */
    var terminal: String?
        get() = terminalValue
        set(value) {
            if (locked) return
            terminalValue = value
            edited(CardReceiptProblem.TERMINAL)
        }

    /** O que está errado, com o texto ao lado do campo: a conferência do valor digitado e a recusa do servidor. */
    val errors: Map<CardReceiptProblem, String>
        get() = refusedErrors + listOfNotNull(amountError()?.let { CardReceiptProblem.AMOUNT to it })

    /** O texto da situação da caução, em pt-BR; `null` antes do pedido. */
    val situationText: String? get() = shown()?.let(CardAuthorizationText::situation)

    /** O que fazer e o que se passa com o terminal (a tabela do [CardAuthorizationText]). */
    val guidance: List<String> get() = shown()?.let(CardAuthorizationText::guidance).orEmpty()

    override fun confirm() {
        if (!canConfirm) return
        val input = typedInput() ?: return
        write.send({ WriteOutcome.Done(requestKeepingFields(input, it)) }) { answered(it) }
    }

    /** Fecha o diálogo: para a releitura, descarta a em voo e apaga a caução do estado. */
    fun close() {
        closed = true
        current = null
        generation++
        write.close()
        jobs.cancel()
    }

    private fun shown() = current?.takeIf { requested }

    private fun edited(problem: CardReceiptProblem) {
        write.edited()
        refusedErrors = refusedErrors - problem
    }

    private fun amountError(): String? =
        when (val parsed = MoneyInput.parse(amountText)) {
            is InputResult.Invalid -> {
                parsed.message
            }

            is InputResult.Empty -> {
                FolioText.AMOUNT_REQUIRED.takeIf { amountTouched }
            }

            is InputResult.Valid -> {
                CardAuthorizationInput(parsed.value, terminalValue.orEmpty())
                    .problems()
                    .takeIf { CardReceiptProblem.AMOUNT in it }
                    ?.let { CardText.AMOUNT_RANGE }
            }
        }

    /** A entrada conferida (valor dentro da regra e terminal escolhido); `null` se algo falta ou está errado. */
    private fun typedInput(): CardAuthorizationInput? {
        val amount = (MoneyInput.parse(amountText) as? InputResult.Valid)?.value ?: return null
        val input = CardAuthorizationInput(amount, terminalValue.orEmpty())
        return input.takeIf { it.problems().isEmpty() }
    }

    /** O pedido; a recusa `VALIDATION_FAILED` guarda os campos que o servidor apontou, para o [fieldRefusals]. */
    private suspend fun requestKeepingFields(
        input: CardAuthorizationInput,
        intent: Intent,
    ): CardAuthorization =
        try {
            source.requestSmartPos(folioId, input, intent)
        } catch (e: ApiError.Problem) {
            refusedFields = if (e.code == VALIDATION_FAILED) e.fieldErrors else emptyList()
            throw e
        }

    /** Leva o texto do servidor ao campo do valor ou do terminal; campo que a tela não tem fica na mensagem. */
    private fun fieldRefusals() {
        val mapped =
            refusedFields.mapNotNull { field ->
                val problem =
                    when {
                        field.field == "amount" -> CardReceiptProblem.AMOUNT
                        field.field.contains("terminal") -> CardReceiptProblem.TERMINAL
                        else -> null
                    }
                problem?.let { it to field.message }
            }
        if (mapped.isEmpty()) return
        refusedErrors = mapped.toMap()
        write.message = null
    }

    private fun answered(response: CardAuthorization) {
        if (closed) return
        refusedErrors = emptyMap()
        current = response
        onCreated()
        poll(response.id, generation)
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
                        receipts.cardTerminals()
                    } catch (
                        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                    ) {
                        currentCoroutineContext().ensureActive()
                        null
                    }
                currentCoroutineContext().ensureActive()
                if (closed || read == null) return@launch
                terminals = read
                if (terminalValue == null) terminalValue = read.singleOrNull()
                onTerminalsRead(read)
            }
    }

    /** Relê a caução a cada intervalo, uma leitura por vez, até o `status` sair de `PENDING` ou o fechamento. */
    private fun poll(
        id: String,
        mine: Int,
    ) {
        pollJob =
            ownScope.launch {
                while (current?.status == PENDING) {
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
                        current = read
                    }
                }
            }
    }

    override fun toString(): String =
        "CardAuthorizationRequestState(busy=$busy, unconfirmed=$unconfirmed, requested=$requested)"
}
