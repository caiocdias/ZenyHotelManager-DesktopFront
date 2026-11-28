package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.RateSelectionInput
import com.zeny.desktop.core.facade.RestrictionChangeInput
import com.zeny.desktop.core.facade.RestrictionField
import com.zeny.desktop.core.facade.RestrictionValues
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private val SELECTION_FIELDS =
    setOf(SELECTION_ROOM_TYPES, SELECTION_FROM, SELECTION_TO, SELECTION_SEASON, SELECTION_WEEKDAYS)
private val FIELD_NAMES = RestrictionField.entries.map { it.name }.toSet()
private val STAY_FIELDS = setOf(RestrictionField.MIN_STAY, RestrictionField.MAX_STAY)
private val BOOLEAN_FIELDS =
    setOf(RestrictionField.CLOSED, RestrictionField.CLOSED_TO_ARRIVAL, RestrictionField.CLOSED_TO_DEPARTURE)
private const val MAX_STAY_NIGHTS = 365
private val CAMEL_BOUNDARY = Regex("([a-z])([A-Z])")

/** O caminho do campo no erro do servidor (`set.minStay`) como a chave local (`MIN_STAY`). */
internal fun restrictionFieldKey(path: String): String =
    path
        .removePrefix("set.")
        .replace(CAMEL_BOUNDARY, "$1_$2")
        .uppercase()
        .takeIf { path.startsWith("set.") } ?: path

private const val MAX_ADVANCE_DAYS = 730

/** O que a gravação faz com um campo: mantém o que está gravado, define um valor ou retira. */
enum class FieldMode { KEEP, SET, CLEAR }

/**
 * A gravação de restrições em massa do plano [planId]: a [selection] (tipos de UH ou "Geral do plano" × período ou
 * temporada × dias) e, para cada um dos sete campos, "manter", "definir" (com o valor) ou "retirar". Cada campo tem um
 * só modo, então não vai em "definir" e "retirar" ao mesmo tempo. Os valores são recusados no campo, antes da rede e
 * sem repetir o digitado (estadia de 1 a 365, antecedência de 0 a 730, mínimo não maior que o máximo, ao menos um
 * campo a mudar). Um envio por vez; depois do sucesso, [onChanged] relê a grade. Escreve com
 * `rates.restrictions.manage`; não pede aprovação.
 */
@Suppress("TooManyFunctions") // um acessor por campo e o envio
class RestrictionBulkState(
    private val source: RatePricingSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val planId: String,
    val selection: RateSelectionState,
    private val onChanged: () -> Unit,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false

    val canManage = RATES_RESTRICTIONS_MANAGE in permissions

    private var modes by mutableStateOf<Map<RestrictionField, FieldMode>>(emptyMap())
    private var texts by mutableStateOf<Map<RestrictionField, String>>(emptyMap())
    private var flags by mutableStateOf<Map<RestrictionField, Boolean>>(emptyMap())

    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** As recusas dos campos de restrição, pelo nome do campo do contrato (`MIN_STAY`, ...). */
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** As recusas dos campos da seleção (tipos, datas, temporada, dias), pelo nome do contrato. */
    var selectionErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    fun modeOf(field: RestrictionField): FieldMode = modes[field] ?: FieldMode.KEEP

    fun setMode(
        field: RestrictionField,
        mode: FieldMode,
    ) {
        modes = modes + (field to mode)
    }

    fun textOf(field: RestrictionField): String = texts[field].orEmpty()

    fun setText(
        field: RestrictionField,
        text: String,
    ) {
        texts = texts + (field to text)
    }

    /** O valor de um campo booleano em "definir"; começa em "sim". */
    fun flagOf(field: RestrictionField): Boolean = flags[field] ?: true

    fun setFlag(
        field: RestrictionField,
        value: Boolean,
    ) {
        flags = flags + (field to value)
    }

    fun submit() {
        if (!canManage || closed || busy) return
        message = null
        val errors = mutableMapOf<String, String>()
        val selected = selection.checked(errors, allowGeneral = true)
        selectionErrors = errors.toMap()
        val change = checkedChange()
        if (selected != null && change != null) send(selected, change)
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "RestrictionBulkState(busy=$busy)"

    private fun send(
        selected: RateSelectionInput,
        change: RestrictionChangeInput,
    ) {
        busy = true
        ownScope.launch {
            try {
                val changed = source.updateRestrictions(planId, selected, change)
                currentCoroutineContext().ensureActive()
                message = RestrictionText.resultText(changed.created, changed.changed, changed.removed)
                onChanged()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                when (
                    val outcome =
                        saveFailureOf(
                            e.asApiError(),
                            SELECTION_FIELDS + FIELD_NAMES,
                            ::restrictionFieldKey,
                        )
                ) {
                    is SaveFailure.Stale -> {
                        message = outcome.message
                    }

                    is SaveFailure.Refused -> {
                        selectionErrors = outcome.fieldErrors.filterKeys { it in SELECTION_FIELDS }
                        fieldErrors = outcome.fieldErrors.filterKeys { it in FIELD_NAMES }
                        message = outcome.message
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    /** O que se muda, ou `null` com a recusa de cada campo em [fieldErrors] (ou em [message], se nada muda). */
    private fun checkedChange(): RestrictionChangeInput? {
        val errors = mutableMapOf<String, String>()
        val clear = RestrictionField.entries.filter { modeOf(it) == FieldMode.CLEAR }.toSet()
        val numbers =
            RestrictionField.entries
                .filter { modeOf(it) == FieldMode.SET && it !in BOOLEAN_FIELDS }
                .associateWith { numberOf(it, errors) }
        val set =
            RestrictionValues(
                closed = flagIfSet(RestrictionField.CLOSED),
                closedToArrival = flagIfSet(RestrictionField.CLOSED_TO_ARRIVAL),
                closedToDeparture = flagIfSet(RestrictionField.CLOSED_TO_DEPARTURE),
                minStay = numbers[RestrictionField.MIN_STAY],
                maxStay = numbers[RestrictionField.MAX_STAY],
                minAdvanceDays = numbers[RestrictionField.MIN_ADVANCE_DAYS],
                maxAdvanceDays = numbers[RestrictionField.MAX_ADVANCE_DAYS],
            )
        if (errors.isEmpty()) rangeErrors(set, errors)
        fieldErrors = errors
        val nothing = errors.isEmpty() && set == RestrictionValues() && clear.isEmpty()
        if (nothing) message = RestrictionText.NOTHING_TO_CHANGE
        return RestrictionChangeInput(set, clear).takeIf { errors.isEmpty() && !nothing }
    }

    private fun flagIfSet(field: RestrictionField): Boolean? = flagOf(field).takeIf { modeOf(field) == FieldMode.SET }

    private fun numberOf(
        field: RestrictionField,
        errors: MutableMap<String, String>,
    ): Int? {
        val range = if (field in STAY_FIELDS) 1..MAX_STAY_NIGHTS else 0..MAX_ADVANCE_DAYS
        val value = textOf(field).trim().takeIf { it.all(Char::isDigit) }?.toIntOrNull()
        if (value == null || value !in range) errors[field.name] = RestrictionText.invalidNumber(field)
        return value
    }

    private fun rangeErrors(
        set: RestrictionValues,
        errors: MutableMap<String, String>,
    ) {
        if (outOfOrder(set.minStay, set.maxStay)) errors[RestrictionField.MAX_STAY.name] = RestrictionText.RANGE_INVALID
        if (outOfOrder(set.minAdvanceDays, set.maxAdvanceDays)) {
            errors[RestrictionField.MAX_ADVANCE_DAYS.name] = RestrictionText.RANGE_INVALID
        }
    }

    private fun outOfOrder(
        min: Int?,
        max: Int?,
    ): Boolean = min != null && max != null && min > max
}
