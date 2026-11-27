package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.DamageReport
import com.zeny.desktop.core.facade.DamageReview
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import java.math.BigDecimal

private const val MAX_REASON = 500
private val MAX_MONEY = BigDecimal("99999.99")
private val MIN_FINAL_AMOUNT = BigDecimal("0.01")
private const val UNKNOWN = "—"

/** O valor digitado já lido: o [value] dentro da faixa, ou o [error] do campo (que nunca repete o digitado). */
internal class TypedAmount(
    val value: Money?,
    val error: String?,
)

/**
 * O valor em BRL digitado como a M4 ([MoneyInput]: `1.234,56`, até 2 casas), de [min] a 99999,99. Vazio é nulo,
 * com o erro [whenEmpty] (nulo: o campo é opcional); fora do formato ou da faixa, o erro do campo.
 */
internal fun typedAmount(
    text: String,
    min: BigDecimal,
    whenEmpty: String?,
    outOfRange: String,
): TypedAmount =
    when (val parsed = MoneyInput.parse(text)) {
        InputResult.Empty -> {
            TypedAmount(null, whenEmpty)
        }

        is InputResult.Invalid -> {
            TypedAmount(null, parsed.message)
        }

        is InputResult.Valid -> {
            val amount = parsed.value.amount
            if (amount < min || amount > MAX_MONEY) TypedAmount(null, outOfRange) else TypedAmount(parsed.value, null)
        }
    }

/**
 * "Revisar": o valor final (de 0,01 a 99999,99), o código de lançamento entre os [codes] oferecidos (ativos, `CHARGE`
 * ou `PENALTY`) e "Retirar o vínculo" ([unlink], só com reserva vinculada, [canUnlink]). Sem retirar, a revisão leva
 * o `reservationId` atual do dano lido: só mudar o valor nunca apaga o vínculo. Abre com o valor e o código lidos.
 */
class DamageReviewForm internal constructor() {
    var amount by mutableStateOf("")

    var codes by mutableStateOf<List<RequestOption>>(emptyList())
        internal set

    var codeId by mutableStateOf<String?>(null)
        private set

    var unlink by mutableStateOf(false)

    var canUnlink by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)
        internal set

    /** A falha da leitura dos códigos. */
    var codesError by mutableStateOf<String?>(null)
        internal set

    var fieldError by mutableStateOf<String?>(null)
        internal set

    private var readCodeId: String? = null

    /** Escolhe o código [id] entre os oferecidos. */
    fun chooseCode(id: String) {
        if (codes.any { it.id == id }) codeId = id
    }

    internal fun reset(damage: DamageReport) {
        amount = (damage.finalAmount ?: damage.estimatedCost)?.let(MoneyInput::format).orEmpty()
        codes = emptyList()
        readCodeId = damage.transactionCodeId
        codeId = null
        unlink = false
        canUnlink = damage.reservationId != null
        loading = false
        codesError = null
        fieldError = null
    }

    /** Os códigos que a revisão oferece; o código lido fica escolhido se ainda for oferecido. */
    internal fun offer(options: List<RequestOption>) {
        codes = options
        codeId = readCodeId?.takeIf { id -> options.any { it.id == id } }
        loading = false
        codesError = if (options.isEmpty()) OccurrenceText.NO_CODES else null
    }

    /** A revisão com o vínculo atual [reservationId] (nulo só com "Retirar o vínculo"); senão, o erro do campo. */
    internal fun validated(reservationId: String?): DamageReview? {
        val typed =
            typedAmount(amount, MIN_FINAL_AMOUNT, OccurrenceText.NEEDS_FINAL_AMOUNT, OccurrenceText.FINAL_AMOUNT_RANGE)
        val code = codeId
        fieldError = typed.error ?: OccurrenceText.NEEDS_CODE.takeIf { code == null }
        val value = typed.value
        if (fieldError != null || value == null || code == null) return null
        return DamageReview(value, code, reservationId.takeUnless { unlink && canUnlink })
    }

    override fun toString(): String =
        "DamageReviewForm(codes=${codes.size}, codeId=$codeId, unlink=$unlink, loading=$loading, " +
            "error=${fieldError != null})"
}

/**
 * "Cobrar": a conta entre as abertas da reserva vinculada ([folios], pelo número e pelo titular, como a M4) e, com ela
 * escolhida, a confirmação ([summary]): o valor final, o código, a conta e o aviso de que o lançamento vai à conta
 * escolhida. O rótulo do código se resolve quando os códigos chegam ([resolveCode]); sem ele ou sem o valor final
 * (códigos ainda não lidos, leitura falha, código desativado depois da revisão), a cobrança não fica [ready] e o
 * painel pede para atualizar ([hint]).
 */
class DamageChargeForm internal constructor() {
    var folios by mutableStateOf<List<RequestOption>>(emptyList())
        internal set

    var folioId by mutableStateOf<String?>(null)
        private set

    var loading by mutableStateOf(false)
        internal set

    /** A falha da leitura das contas, ou a falta de conta aberta. */
    var error by mutableStateOf<String?>(null)
        internal set

    /** Os códigos de lançamento ainda estão sendo lidos. */
    var codesLoading by mutableStateOf(false)
        internal set

    private var finalAmount by mutableStateOf<Money?>(null)
    private var codeId: String? = null
    private var codeLabel by mutableStateOf<String?>(null)

    /** O valor final e o rótulo do código conhecidos: a confirmação está completa. */
    val ready: Boolean
        get() = finalAmount != null && codeLabel != null

    /** "Atualize antes de cobrar." quando a confirmação não pode ficar completa (fora da leitura dos códigos). */
    val hint: String?
        get() = OccurrenceText.REFRESH_BEFORE_CHARGE.takeIf { !ready && !codesLoading }

    /** A confirmação da conta escolhida; vazia sem ela. */
    val summary: List<String>
        get() {
            val folio = folios.firstOrNull { it.id == folioId } ?: return emptyList()
            return listOf(
                "${OccurrenceText.FINAL_AMOUNT}: ${finalAmount?.let(::moneyText) ?: UNKNOWN}",
                "${OccurrenceText.TRANSACTION_CODE}: ${codeLabel ?: UNKNOWN}",
                "${OccurrenceText.FOLIO}: ${folio.label}",
                OccurrenceText.CHARGE_WARNING,
            )
        }

    fun chooseFolio(id: String) {
        if (folios.any { it.id == id }) folioId = id
    }

    internal fun reset(
        damage: DamageReport,
        labelOf: (String) -> String?,
    ) {
        finalAmount = damage.finalAmount
        codeId = damage.transactionCodeId
        resolveCode(labelOf)
        folios = emptyList()
        folioId = null
        loading = true
        error = null
    }

    /** O rótulo do código lido do dano, pelos códigos conhecidos agora. */
    internal fun resolveCode(labelOf: (String) -> String?) {
        codeLabel = codeId?.let(labelOf)
    }

    internal fun offer(options: List<RequestOption>) {
        folios = options
        loading = false
        error = if (options.isEmpty()) OccurrenceText.NO_OPEN_FOLIOS else null
    }

    override fun toString(): String =
        "DamageChargeForm(folios=${folios.size}, folioId=$folioId, loading=$loading, ready=$ready)"
}

/** "Dispensar": o motivo (obrigatório, até 500), com os avisos do texto livre. */
class DamageWaiveForm internal constructor() {
    var reason by mutableStateOf("")

    var fieldError by mutableStateOf<String?>(null)
        internal set

    val warnings: List<String> = listOf(OccurrenceText.GUEST_DATA_WARNING, OccurrenceText.RECORDED_WARNING)

    internal fun reset() {
        reason = ""
        fieldError = null
    }

    /** O motivo aparado, ou o erro do campo. */
    internal fun validated(): String? {
        val text = reason.trim()
        fieldError =
            when {
                text.isEmpty() -> OccurrenceText.NEEDS_REASON
                text.length > MAX_REASON -> OccurrenceText.REASON_TOO_LONG
                else -> null
            }
        return text.takeIf { fieldError == null }
    }

    override fun toString(): String = "DamageWaiveForm(error=${fieldError != null})"
}
