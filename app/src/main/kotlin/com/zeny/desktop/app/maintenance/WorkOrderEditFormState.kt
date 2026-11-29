package com.zeny.desktop.app.maintenance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.FieldChange
import com.zeny.desktop.core.facade.WorkOrderCategory
import com.zeny.desktop.core.facade.WorkOrderEdit
import com.zeny.desktop.core.facade.WorkOrderLocation
import com.zeny.desktop.core.facade.WorkOrderPriority
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.WorkOrderResponse
import de.quati.kotlin.util.Option
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private const val MAX_DESCRIPTION = 2000
private const val MAX_THIRD_PARTY = 200
private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")

internal const val THIRD_PARTY_FIELD = "thirdParty"

/**
 * A edição da ordem aberta (só com `maintenance.workorders.manage`, em ordem de situação conhecida e não final, com
 * categoria e prioridade que esta versão entende): o formulário nasce com os valores lidos ([open]) e o que a tela não
 * muda vai com o valor lido ([FieldChange.Unchanged], ADR 0016), inclusive `null`; retirar o responsável, o terceiro ou
 * o prazo manda `null`. Os três custos são obrigatórios e passam pelo parser da E11 ([parseWorkOrderCost]). Cada
 * campo é conferido sem ir à rede. A escrita vai pela trava do [WorkOrderDetailState]: o sucesso fecha o formulário; o
 * `412` e os `409` relêem a ordem e **mantêm o que foi digitado**; a recusa do catálogo (por exemplo
 * `WORK_ORDER_LOCATION_LOCKED`) fica no aviso do detalhe. Descrição e terceiro ficam fora do `toString`.
 */
@Suppress("TooManyFunctions") // os controles do formulário e um passo por campo conferido
class WorkOrderEditFormState internal constructor(
    private val detail: WorkOrderDetailState,
    private val source: MaintenanceSource,
    private val labels: WorkOrderLabels,
) {
    private var original: WorkOrderResponse? = null

    /** O fuso do hotel fixado ao abrir: o que chega depois não desloca o prazo mostrado. */
    private var zone: ZoneId? by mutableStateOf(null)
    private var originalDue: Pair<String, String> = "" to ""

    var visible by mutableStateOf(false)
        private set
    var roomId by mutableStateOf<String?>(null)
        private set
    var areaId by mutableStateOf<String?>(null)
        private set
    var assigneeId by mutableStateOf<String?>(null)
        private set
    var category by mutableStateOf<WorkOrderCategory?>(null)
    var priority by mutableStateOf<WorkOrderPriority?>(null)
    var description by mutableStateOf("")
    var thirdPartyName by mutableStateOf("")
    var dueDate by mutableStateOf("")
    var dueTime by mutableStateOf("")
    var laborCost by mutableStateOf("")
    var partsCost by mutableStateOf("")
    var thirdPartyCost by mutableStateOf("")
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    private var costErrors by mutableStateOf<Map<CostField, String>>(emptyMap())

    /** O prazo só se edita com o fuso do hotel lido; sem ele, os campos mostram o prazo lido em UTC, desabilitados. */
    val dueEditable: Boolean get() = zone != null

    /** "Editar" aparece: quem gere, com a ordem lida, situação viva e categoria e prioridade conhecidas. */
    val offered: Boolean
        get() {
            val read = detail.version?.order ?: return false
            return detail.canManage && !detail.writing && actionsFor(read.status).isNotEmpty() &&
                categoryOf(read.category) != null && priorityOf(read.priority) != null
        }

    val canSubmit: Boolean get() = visible && !detail.writing && detail.version != null

    fun costError(field: CostField): String? = costErrors[field]

    /** Abre com os valores lidos da ordem aberta. */
    fun open() {
        val read = detail.version?.order
        if (!offered || read == null) return
        original = read
        zone = labels.zone
        roomId = read.roomIdText()
        areaId = read.areaIdText()
        assigneeId = read.assigneeIdText()
        category = categoryOf(read.category)
        priority = priorityOf(read.priority)
        description = read.description
        thirdPartyName = read.thirdPartyName.textOrNull().orEmpty()
        laborCost = costText(read.laborCost)
        partsCost = costText(read.partsCost)
        thirdPartyCost = costText(read.thirdPartyCost)
        originalDue = dueTexts(read.dueAt.textOrNull(), zone ?: ZoneOffset.UTC)
        dueDate = originalDue.first
        dueTime = originalDue.second
        fieldErrors = emptyMap()
        costErrors = emptyMap()
        visible = true
    }

    /** A UH [id]; a área escolhida sai. */
    fun chooseRoom(id: String) {
        roomId = id
        areaId = null
    }

    /** A área [id]; a UH escolhida sai. */
    fun chooseArea(id: String) {
        areaId = id
        roomId = null
    }

    /** O responsável; `null` o retira. */
    fun chooseAssignee(id: String?) {
        assigneeId = id
    }

    fun cancel() {
        if (!detail.writing) visible = false
    }

    /** Confere os campos e manda a edição pela trava do detalhe. */
    fun submit() {
        if (!canSubmit) return
        val edit = checked() ?: return
        detail.send({ source.update(it, edit) }) { visible = false }
    }

    override fun toString(): String = "WorkOrderEditFormState(visible=$visible)"

    private fun checked(): WorkOrderEdit? {
        val read = original ?: return null
        val text = description.trim()
        val errors = mutableMapOf<String, String>()
        when {
            text.isEmpty() -> errors[DESCRIPTION_FIELD] = MaintenanceText.DESCRIPTION_REQUIRED
            text.length > MAX_DESCRIPTION -> errors[DESCRIPTION_FIELD] = MaintenanceText.DESCRIPTION_TOO_LONG
        }
        if (thirdPartyName.trim().length > MAX_THIRD_PARTY) {
            errors[THIRD_PARTY_FIELD] = MaintenanceText.THIRD_PARTY_TOO_LONG
        }
        val due = dueChange(errors)
        fieldErrors = errors
        val costs = checkedCosts()
        val kinds = category?.let { kind -> priority?.let { level -> kind to level } }
        return if (errors.isEmpty() && costs != null && kinds != null) {
            WorkOrderEdit(
                location = locationChange(read),
                category = kinds.first,
                priority = kinds.second,
                description = text,
                assigneeEmployeeId = assigneeChange(read),
                thirdPartyName = thirdPartyChange(read),
                dueAt = due,
                laborCost = costs.first,
                partsCost = costs.second,
                thirdPartyCost = costs.third,
            )
        } else {
            null
        }
    }

    /** Os três custos pelo parser da E11, ou `null` com as recusas nos campos. */
    private fun checkedCosts(): Triple<Money, Money, Money>? {
        val parsed =
            mapOf(
                CostField.LABOR to parseWorkOrderCost(laborCost),
                CostField.PARTS to parseWorkOrderCost(partsCost),
                CostField.THIRD_PARTY to parseWorkOrderCost(thirdPartyCost),
            )
        costErrors =
            parsed
                .mapNotNull { (field, result) ->
                    (result as? InputResult.Invalid)?.let { field to it.message }
                }.toMap()

        fun cost(field: CostField): Money? = (parsed.getValue(field) as? InputResult.Valid)?.value
        val labor = cost(CostField.LABOR)
        val parts = cost(CostField.PARTS)
        val third = cost(CostField.THIRD_PARTY)
        return if (labor != null && parts != null && third != null) Triple(labor, parts, third) else null
    }

    private fun assigneeChange(read: WorkOrderResponse): FieldChange<String> =
        if (assigneeId == read.assigneeIdText()) FieldChange.Unchanged else FieldChange.Set(assigneeId)

    private fun thirdPartyChange(read: WorkOrderResponse): FieldChange<String> {
        val typed = thirdPartyName.trim()
        return if (typed == read.thirdPartyName.textOrNull().orEmpty()) {
            FieldChange.Unchanged
        } else {
            FieldChange.Set(typed.ifEmpty { null })
        }
    }

    private fun locationChange(read: WorkOrderResponse): FieldChange<WorkOrderLocation> {
        val room = roomId
        val area = areaId
        return when {
            room != null && room != read.roomIdText() -> FieldChange.Set(WorkOrderLocation.Room(room))
            area != null && area != read.areaIdText() -> FieldChange.Set(WorkOrderLocation.Area(area))
            else -> FieldChange.Unchanged
        }
    }

    /** O prazo: igual ao mostrado ao abrir é o lido; os dois campos vazios retiram; outro vira o instante. */
    private fun dueChange(errors: MutableMap<String, String>): FieldChange<Instant> {
        val shown = dueDate.trim() to dueTime.trim()
        return when {
            !dueEditable || shown == originalDue -> {
                FieldChange.Unchanged
            }

            shown == "" to "" -> {
                FieldChange.Set(null)
            }

            else -> {
                dueInstant(dueDate, dueTime, zone, errors)?.let { FieldChange.Set(it) }
                    ?: FieldChange.Unchanged
            }
        }
    }
}

private fun categoryOf(value: String): WorkOrderCategory? = WorkOrderCategory.entries.firstOrNull { it.name == value }

private fun priorityOf(value: String): WorkOrderPriority? = WorkOrderPriority.entries.firstOrNull { it.name == value }

private fun Option<String?>.textOrNull(): String? = (this as? Option.Some)?.value?.takeIf { it.isNotBlank() }

/** O prazo lido como data e hora do hotel para os campos; sem prazo, sem o fuso ou ilegível, vazios (o lido segue). */
private fun dueTexts(
    due: String?,
    zone: ZoneId?,
): Pair<String, String> {
    val local =
        try {
            if (due == null || zone == null) null else Instant.parse(due).atZone(zone)
        } catch (_: java.time.format.DateTimeParseException) {
            null
        }
    return if (local == null) {
        "" to ""
    } else {
        DateInput.format(BusinessDate(local.toLocalDate())) to TIME_FORMAT.format(LocalTime.from(local))
    }
}
