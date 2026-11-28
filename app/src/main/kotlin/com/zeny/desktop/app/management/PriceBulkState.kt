package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.ChildPriceInput
import com.zeny.desktop.core.facade.PriceValuesInput
import com.zeny.desktop.core.facade.RateSelectionInput
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import com.zeny.desktop.sdk.model.RatePriceChangeResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** Como a gravação e a retirada passam pela aprovação de superior: `null` é aprovação cancelada. */
typealias PriceApprove = suspend (ApprovableAction<RatePriceChangeResponse>) -> ApiResponse<RatePriceChangeResponse>?

private const val FIELD_ONE_ADULT = "oneAdult"
private const val FIELD_TWO_ADULTS = "twoAdults"
private const val FIELD_EXTRA_ADULT = "extraAdult"
private val MAX_PRICE = BigDecimal("1000000.00")
private val SELECTION_FIELDS =
    setOf(SELECTION_ROOM_TYPES, SELECTION_FROM, SELECTION_TO, SELECTION_SEASON, SELECTION_WEEKDAYS)

private val PRICE_FIELDS = setOf(FIELD_ONE_ADULT, FIELD_TWO_ADULTS, FIELD_EXTRA_ADULT)
private val CHILD_PATH = Regex("""^prices\.children\[(\d+)]""")

/** O nome do campo do preço da faixa de criança de posição [index]. */
internal fun childField(index: Int): String = "child-$index"

/**
 * A gravação e a retirada de preços em massa do plano [planId]: a [selection] (tipos de UH × período ou temporada ×
 * dias) e os valores (1 adulto obrigatório, 2 adultos e adulto extra opcionais e um campo por faixa de criança atual
 * do hotel, lidas na abertura). Sem as faixas lidas, a gravação é recusada antes da rede (gravar sem elas apagaria os
 * preços de criança); as faixas vazias são avisadas. Os valores são recusados no campo, antes da rede e sem repetir o
 * digitado. Gravar e retirar passam por [approve] (`APPROVAL_REQUIRED` abre o diálogo e a repetição leva o mesmo corpo;
 * `null` é aprovação cancelada, que não envia nada e mantém o formulário). Um envio por vez; a retirada pede
 * confirmação. Depois do sucesso, [onChanged] relê a grade. Escreve com `rates.prices.manage`.
 */
@Suppress("LongParameterList", "TooManyFunctions") // fonte, escopo, plano, seleção, aprovação e o formulário
class PriceBulkState(
    private val source: RatePricingSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val planId: String,
    val selection: RateSelectionState,
    private val approve: PriceApprove,
    private val onChanged: () -> Unit,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false
    private var sentBandIndexes: List<Int> = emptyList()
    private var pendingRemoval: RateSelectionInput? = null

    val canManage = RATES_PRICES_MANAGE in permissions

    var oneAdultText by mutableStateOf("")
    var twoAdultsText by mutableStateOf("")
    var extraAdultText by mutableStateOf("")

    var childTexts by mutableStateOf<Map<Int, String>>(emptyMap())
        private set

    /** As faixas de criança atuais do hotel; `null` enquanto não lidas ou se a leitura falhou. */
    var bands by mutableStateOf<List<ChildAgeBand>?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** As recusas dos campos da seleção (tipos, datas, temporada, dias), pelo nome do contrato. */
    var selectionErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** Está pedindo a confirmação de retirar os preços. */
    var removeAsked by mutableStateOf(false)
        private set

    /** As faixas ainda estão sendo lidas: gravar espera. */
    var bandsLoading by mutableStateOf(true)
        private set

    init {
        ownScope.launch { readBands() }
    }

    /** Aviso de que as datas passam a ter só as faixas preenchidas; `null` se o hotel não tem faixas lidas. */
    val childWarning: String?
        get() = RateRegistryText.BULK_CHILD_WARNING.takeIf { bands.orEmpty().isNotEmpty() }

    /** Os rótulos das faixas atuais ainda sem preço digitado. */
    val emptyBandLabels: List<String>
        get() = bands.orEmpty().filterIndexed { index, _ -> childTexts[index].orEmpty().isBlank() }.map { it.label }

    private val canSend: Boolean get() = canManage && !closed && !busy && !bandsLoading

    fun setChildText(
        index: Int,
        text: String,
    ) {
        childTexts = childTexts + (index to text)
    }

    fun submit() {
        if (!canSend) return
        removeAsked = false
        message = null
        val read = bands
        if (read == null) {
            message = RateRegistryText.BULK_CHILD_BANDS_UNREAD
        } else {
            val errors = mutableMapOf<String, String>()
            val selected = selection.checked(errors)
            selectionErrors = errors.toMap()
            val prices = checkedValues(read)
            if (selected != null && prices != null) send { source.updatePrices(planId, selected, prices) }
        }
    }

    fun askRemove() {
        if (!canSend) return
        message = null
        val errors = mutableMapOf<String, String>()
        val selected = selection.checked(errors)
        selectionErrors = errors.toMap()
        fieldErrors = emptyMap()
        if (selected == null) return
        pendingRemoval = selected
        removeAsked = true
    }

    fun cancelRemove() {
        removeAsked = false
        pendingRemoval = null
    }

    fun confirmRemove() {
        val selected = pendingRemoval
        removeAsked = false
        pendingRemoval = null
        if (selected == null || !canSend) return
        send { source.removePrices(planId, selected) }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "PriceBulkState(busy=$busy)"

    private suspend fun readBands() {
        try {
            bands = source.childAgeBands()
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            bands = null
        } finally {
            bandsLoading = false
        }
    }

    private fun send(action: () -> ApprovableAction<RatePriceChangeResponse>) {
        busy = true
        message = null
        ownScope.launch {
            try {
                val response = approve(action())
                currentCoroutineContext().ensureActive()
                if (response != null) {
                    val changed = response.value
                    message =
                        bulkResultText(
                            changed.created,
                            changed.changed,
                            changed.removed,
                            changed.derivedRatePlanIds.size,
                        )
                    onChanged()
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asApiError())
            } finally {
                busy = false
            }
        }
    }

    /** O caminho do campo no erro do servidor (`prices.oneAdult`, `prices.children[0]...`) como a chave local. */
    private fun priceFieldKey(path: String): String {
        val band =
            CHILD_PATH
                .find(path)
                ?.groupValues
                ?.get(1)
                ?.toInt()
                ?.let { sentBandIndexes.getOrNull(it) }
        return when {
            band != null -> childField(band)
            path.startsWith("prices.") -> path.removePrefix("prices.")
            else -> path
        }
    }

    private fun fail(failure: ApiError) {
        when (
            val outcome =
                saveFailureOf(
                    failure,
                    SELECTION_FIELDS + PRICE_FIELDS + sentBandIndexes.map(::childField),
                    ::priceFieldKey,
                )
        ) {
            is SaveFailure.Stale -> {
                message = outcome.message
            }

            is SaveFailure.Refused -> {
                selectionErrors = outcome.fieldErrors.filterKeys { it in SELECTION_FIELDS }
                fieldErrors = outcome.fieldErrors.filterKeys { it !in SELECTION_FIELDS }
                message = outcome.message
            }
        }
    }

    /** Os valores digitados, ou `null` com a recusa de cada campo em [fieldErrors]. */
    private fun checkedValues(read: List<ChildAgeBand>): PriceValuesInput? {
        val errors = mutableMapOf<String, String>()
        val one = money(oneAdultText, FIELD_ONE_ADULT, errors, required = true)
        val two = money(twoAdultsText, FIELD_TWO_ADULTS, errors, required = false)
        val extra = money(extraAdultText, FIELD_EXTRA_ADULT, errors, required = false)
        // Só as faixas com valor vão: o servidor exige `amount` em cada faixa enviada e a omitida fica sem preço.
        val filled = mutableListOf<Int>()
        val children =
            read.mapIndexedNotNull { index, band ->
                money(childTexts[index].orEmpty(), childField(index), errors, required = false)
                    ?.also {
                        filled += index
                    }?.let { ChildPriceInput(band.minAge, band.maxAge, it) }
            }
        sentBandIndexes = filled
        fieldErrors = errors
        if (errors.isNotEmpty() || one == null) return null
        return PriceValuesInput(one, two, extra, children)
    }

    private fun money(
        text: String,
        field: String,
        errors: MutableMap<String, String>,
        required: Boolean,
    ): BigDecimal? {
        val parsed = MoneyInput.parse(text)
        val amount = (parsed as? InputResult.Valid)?.value?.amount
        return when {
            parsed is InputResult.Empty -> {
                if (required) errors[field] = RateRegistryText.BULK_PRICE_REQUIRED
                null
            }

            amount == null || amount.signum() < 0 || amount > MAX_PRICE -> {
                errors[field] = RateRegistryText.BULK_PRICE_INVALID
                null
            }

            else -> {
                amount
            }
        }
    }
}
