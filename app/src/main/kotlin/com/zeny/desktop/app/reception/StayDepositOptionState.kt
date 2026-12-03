package com.zeny.desktop.app.reception

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.folio.CardText
import com.zeny.desktop.app.folio.FolioText
import com.zeny.desktop.app.folio.ReceiptRequestSource
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.StayDepositInput
import com.zeny.desktop.core.facade.StayDepositMode
import com.zeny.desktop.core.facade.TefCardAuthorizationInput
import com.zeny.desktop.core.facade.problems
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val RECEIVE = "billing.payments.receive"
private const val TERMINAL_UNKNOWN = "CARD_TERMINAL_UNKNOWN"
private const val DEPOSIT = "deposit"
private const val DEPOSIT_AMOUNT = "deposit.amount"
private const val DEPOSIT_TERMINAL = "deposit.card.terminal"

/**
 * A opção "Caução no terminal" do check-in e do walk-in. Aparece ([available]) com `billing.payments.receive` e com
 * terminal Smart POS na lista do servidor ([load] a lê uma vez; falha conta como lista vazia) ou TEF na estação
 * ([tefAvailable]). O [modes] oferece só o que existe; com um só, ele já vem escolhido, e com um só terminal também.
 * O valor segue a regra do `MoneyInput` (0,01 a 1.000.000,00). [input] é nulo com a opção desligada ([enabled]) ou
 * com entrada inválida; [valid] é verdadeiro com a opção desligada. [applyRejection] leva as recusas de `deposit.…`
 * ao campo certo, com o texto do servidor no campo e o do catálogo no restante. Cada mudança chama [onChanged]
 * (outra intenção para o diálogo). O `toString()` não leva terminal nem valor (ADR 0017).
 */
@Suppress("TooManyFunctions") // o que o bloco da tela expõe: um por campo e por erro
class StayDepositOptionState(
    private val permissions: Set<String>,
    private val receipts: ReceiptRequestSource?,
    private val tefAvailable: Boolean,
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit,
) {
    private var loadStarted = false
    private var enabledValue by mutableStateOf(false)
    private var modeValue by mutableStateOf<StayDepositMode?>(null)
    private var terminalValue by mutableStateOf<String?>(null)
    private var amountText by mutableStateOf("")
    private var amountTouched by mutableStateOf(false)
    private var amountRefusal by mutableStateOf<String?>(null)

    /** Os apelidos dos terminais Smart POS que o servidor lista; vazia antes do [load] e se a leitura falha. */
    var terminals by mutableStateOf<List<String>>(emptyList())
        private set

    /** O erro de `deposit.card.terminal` ou de `CARD_TERMINAL_UNKNOWN`, ao lado do terminal. */
    var terminalError by mutableStateOf<String?>(null)
        private set

    /** O erro de `deposit`, `deposit.card`, `deposit.method` ou outro campo `deposit.…`, na opção inteira. */
    var depositError by mutableStateOf<String?>(null)
        private set

    private val hasPermission: Boolean get() = RECEIVE in permissions

    private val pending: Boolean get() = enabledValue || terminalError != null || depositError != null

    /**
     * A opção existe: permissão e (terminal Smart POS ou TEF na estação). Com a caixa marcada ou com um erro pendente
     * ela segue visível mesmo sem terminal (a recusa do terminal esvaziou a lista): o erro aparece e a caixa permite
     * desmarcar; o [valid] segue falso enquanto não houver modo, então nunca se envia sem a caução com a caixa marcada.
     */
    val available: Boolean
        get() =
            hasPermission &&
                (terminals.isNotEmpty() || tefAvailable || pending)

    /** Os modos que existem, na ordem Smart POS, TEF. */
    val modes: List<StayDepositMode>
        get() =
            buildList {
                if (hasPermission && terminals.isNotEmpty()) add(StayDepositMode.SMART_POS)
                if (hasPermission && tefAvailable) add(StayDepositMode.TEF)
            }

    /** A caixa "Caução no terminal". */
    var enabled: Boolean
        get() = enabledValue
        set(value) {
            if (enabledValue == value) return
            enabledValue = value
            if (!value) {
                terminalError = null
                depositError = null
            }
            changed()
        }

    /** O modo escolhido; com um só modo e sem escolha anterior, já escolhido. Modo fora de [modes] fica sem escolha. */
    var mode: StayDepositMode?
        get() = modeValue?.takeIf { it in modes } ?: modes.singleOrNull().takeIf { modeValue == null }
        set(value) {
            modeValue = value
            depositError = null
            changed()
        }

    /** O apelido do terminal escolhido; com um só terminal, já escolhido. */
    var terminal: String?
        get() = terminalValue?.takeIf { it in terminals } ?: terminals.singleOrNull()
        set(value) {
            terminalValue = value
            terminalError = null
            depositError = null
            changed()
        }

    /** O valor digitado (`MoneyField`, `1.234,56`). */
    var amount: String
        get() = amountText
        set(value) {
            amountText = value
            amountTouched = true
            amountRefusal = null
            depositError = null
            changed()
        }

    /** O erro do valor: a conferência do texto digitado ou a recusa do servidor. */
    val amountError: String? get() = amountRefusal ?: typedAmountError()

    /** Verdadeiro com a opção desligada; ligada, só com modo, terminal (no Smart POS) e valor conferidos. */
    val valid: Boolean get() = !enabledValue || input() != null

    /** A caução a enviar; `null` com a opção desligada ou com entrada inválida. */
    fun input(): StayDepositInput? {
        val chosen = mode.takeIf { enabledValue }
        val money =
            (MoneyInput.parse(amountText) as? InputResult.Valid)?.value?.takeIf {
                TefCardAuthorizationInput(it).problems().isEmpty()
            }
        return when {
            chosen == null || money == null -> null
            chosen == StayDepositMode.SMART_POS -> terminal?.let { StayDepositInput(money, chosen, it) }
            else -> StayDepositInput(money, chosen, null)
        }
    }

    /** Lê os terminais do servidor, uma vez e só com a permissão; a falha conta como lista vazia. */
    fun load() {
        if (loadStarted || !hasPermission) return
        loadStarted = true
        readTerminals(keepChoice = true)
    }

    /** Relê a lista (`CARD_TERMINAL_UNKNOWN`); a escolha antiga some e a falha mantém a lista. */
    fun rereadTerminals() {
        terminalValue = null
        readTerminals(keepChoice = false)
    }

    /**
     * Leva a recusa ao campo certo. `CARD_TERMINAL_UNKNOWN` e `deposit.card.terminal` vão ao terminal (o primeiro relê
     * a lista), `deposit.amount` ao valor e os demais campos `deposit…` à opção, com o texto do catálogo. Recusa sem
     * campo `deposit…` devolve `false` e não mexe nos erros.
     */
    fun applyRejection(problem: ApiError.Problem): Boolean {
        val fields = problem.fieldErrors.filter { it.field == DEPOSIT || it.field.startsWith("$DEPOSIT.") }
        val unknownTerminal = problem.code == TERMINAL_UNKNOWN
        if (unknownTerminal) {
            terminalError = problem.userMessage
            rereadTerminals()
        }
        for (field in fields) {
            when (field.field) {
                DEPOSIT_AMOUNT -> amountRefusal = field.message
                DEPOSIT_TERMINAL -> terminalError = field.message
                else -> depositError = problem.userMessage
            }
        }
        return unknownTerminal || fields.isNotEmpty()
    }

    private fun readTerminals(keepChoice: Boolean) {
        val source = receipts ?: return
        scope.launch {
            val read =
                try {
                    source.cardTerminals()
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    // Leitura que falha conta como lista vazia na abertura; na releitura, mantém a lista.
                    if (keepChoice) emptyList() else null
                }
            currentCoroutineContext().ensureActive()
            if (read == null) return@launch
            // O modo que valia (mesmo o único) fica lembrado: se sair de [modes], não troca sozinho para outro.
            if (!keepChoice) mode?.let { modeValue = it }
            terminals = read
            changed()
        }
    }

    private fun typedAmountError(): String? =
        when (val parsed = MoneyInput.parse(amountText)) {
            is InputResult.Invalid -> {
                parsed.message
            }

            is InputResult.Empty -> {
                FolioText.AMOUNT_REQUIRED.takeIf { amountTouched }
            }

            is InputResult.Valid -> {
                CardText.AMOUNT_RANGE.takeIf { TefCardAuthorizationInput(parsed.value).problems().isNotEmpty() }
            }
        }

    private fun changed() = onChanged()

    override fun toString(): String = "StayDepositOptionState(enabled=$enabledValue, available=$available)"
}
