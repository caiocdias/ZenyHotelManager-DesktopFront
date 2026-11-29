package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.BlockAllocationInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoomBlockChangeInput
import com.zeny.desktop.core.facade.RoomBlockInput
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import com.zeny.desktop.sdk.model.BlockAllocationResponse
import com.zeny.desktop.sdk.model.RatePlanResponse
import com.zeny.desktop.sdk.model.RoomBlockResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate

private const val FIELD_NAME = "name"
private const val FIELD_HOLDER = "holder"
private const val FIELD_PLAN = "ratePlanId"
private const val FIELD_CUTOFF = "cutoffDate"
private const val FIELD_LINES = "lines"
private const val MAX_NAME_LENGTH = 200
private val QUANTITY_RANGE = 1..50
private val LINE_FIELD = Regex("""^allocations\[(\d+)]\.(\w+)$""")
private const val ROOM_TYPE_NOT_IN_PLAN = "ROOM_TYPE_NOT_IN_PLAN"

/** Uma linha de unidades do formulário: o tipo de UH, o período, a quantidade por noite e a tarifa do grupo. */
class UnitLine(
    typeId: String = "",
    fromText: String = "",
    toText: String = "",
    quantityText: String = "",
    rateText: String = "",
    private val locked: () -> Boolean = { false },
) {
    private var typeValue by mutableStateOf(typeId)
    private var fromValue by mutableStateOf(fromText)
    private var toValue by mutableStateOf(toText)
    private var quantityValue by mutableStateOf(quantityText)
    private var rateValue by mutableStateOf(rateText)

    /** As entradas viram no-op enquanto o formulário está travado (resultado desconhecido ou só fechar). */
    var typeId: String
        get() = typeValue
        set(value) {
            if (!locked()) typeValue = value
        }
    var fromText: String
        get() = fromValue
        set(value) {
            if (!locked()) fromValue = value
        }
    var toText: String
        get() = toValue
        set(value) {
            if (!locked()) toValue = value
        }
    var quantityText: String
        get() = quantityValue
        set(value) {
            if (!locked()) quantityValue = value
        }
    var rateText: String
        get() = rateValue
        set(value) {
            if (!locked()) rateValue = value
        }
}

/**
 * O formulário do bloqueio de grupo: novo (sem [editing]) ou alteração de um bloqueio lido com o seu `ETag`. No novo, o
 * titular é um hóspede **ou** uma empresa (escolher um limpa o outro), o plano tarifário ativo define os tipos de UH
 * oferecidos ([offeredTypes]) e há ao menos uma linha de unidades. Na alteração só o nome, a data de corte e as
 * unidades das noites a partir da data operacional ([operationalDate]) vão; as anteriores nunca aparecem nem vão, e
 * o que a tela não mudou vai com o valor lido (ADR 0016), com as noites seguidas do mesmo tipo, quantidade e tarifa
 * juntas num período.
 *
 * As entradas inválidas são recusadas no campo, antes da rede. A criação leva uma `Idempotency-Key` por intenção: a
 * mesma [Intent] vale enquanto o resultado é desconhecido e as entradas não mudam; resposta definitiva ou entrada
 * nova gera outra. Uma escrita por vez. O `412` relê o bloqueio e refaz o formulário com o que o servidor tem.
 */
@Suppress("TooManyFunctions", "LongParameterList") // campos, linhas, validação e escrita do mesmo formulário
class RoomBlockFormState(
    private val source: GroupsSource,
    scope: CoroutineScope,
    plans: List<RatePlanResponse>,
    private val roomTypes: List<RoomTypeResponse>,
    private val operationalDate: LocalDate,
    editing: RegistryVersion<RoomBlockResponse>? = null,
    private val onSaved: (RoomBlockResponse) -> Unit = {},
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false
    private var pending: Pair<RoomBlockInput, Intent>? = null
    private val editedId: String? = editing?.value?.id?.toString()
    private var etag: String? = editing?.etag

    /** Os planos tarifários ativos, para a escolha. */
    val plans: List<RatePlanResponse> = plans.filter { it.active }

    /** Está alterando um bloqueio (e não criando). */
    val isEdit: Boolean = editing != null

    /** O último resultado da criação é desconhecido: as entradas ficam travadas até uma resposta definitiva. */
    var unconfirmed by mutableStateOf(false)
        private set

    /** A falha ficou guardada no servidor sob a chave: repetir não adianta, só fechar e conferir a lista. */
    var closeOnly by mutableStateOf(false)
        private set

    private val canSubmit: Boolean get() = !closed && !busy && done == null

    /** As entradas e as escolhas estão liberadas. */
    val editable: Boolean get() = !locked

    private val locked: Boolean get() = closed || busy || unconfirmed || closeOnly || done != null

    var name: String
        get() = nameValue
        set(value) {
            if (!locked) nameValue = value
        }
    private var nameValue by mutableStateOf("")
    var holderGuestId by mutableStateOf<String?>(null)
        private set
    var holderCompanyId by mutableStateOf<String?>(null)
        private set

    /** O nome do titular escolhido, para a tela; o servidor não devolve o nome do titular do bloqueio. */
    var holderLabel by mutableStateOf<String?>(null)
        private set
    var planId by mutableStateOf("")
        private set
    var cutoffText: String
        get() = cutoffValue
        set(value) {
            if (!locked) cutoffValue = value
        }
    private var cutoffValue by mutableStateOf("")
    var lines by mutableStateOf<List<UnitLine>>(emptyList())
        private set
    var errors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** O bloqueio gravado; com ele o formulário fecha. */
    var done by mutableStateOf<RoomBlockResponse?>(null)
        private set

    /** Os tipos de UH do plano escolhido (e só eles), na ordem do cadastro. */
    val offeredTypes: List<RoomTypeResponse>
        get() {
            val plan = plans.firstOrNull { it.id.toString() == planId }
            // Alterar sem ler os planos oferece os tipos ativos; o servidor confere o plano (`ROOM_TYPE_NOT_IN_PLAN`).
            if (plan == null && isEdit) return roomTypes.filter { it.active }
            val allowed = plan?.roomTypeIds.orEmpty().map { it.toString() }
            return roomTypes.filter { it.active && it.id.toString() in allowed }
        }

    init {
        if (editing != null) fill(editing.value) else lines = listOf(UnitLine(locked = { locked }))
    }

    fun chooseGuest(
        id: String,
        label: String,
    ) {
        if (locked) return
        holderGuestId = id
        holderCompanyId = null
        holderLabel = label
    }

    fun chooseCompany(
        id: String,
        label: String,
    ) {
        if (locked) return
        holderCompanyId = id
        holderGuestId = null
        holderLabel = label
    }

    fun clearHolder() {
        if (locked) return
        holderGuestId = null
        holderCompanyId = null
        holderLabel = null
    }

    /** Escolhe o plano; as linhas com tipo que ele não tem perdem o tipo. */
    fun choosePlan(id: String) {
        if (isEdit || locked) return
        planId = id.takeIf { value -> plans.any { it.id.toString() == value } }.orEmpty()
        val allowed = offeredTypes.map { it.id.toString() }
        lines.filter { it.typeId !in allowed }.forEach { it.typeId = "" }
    }

    fun addLine() {
        if (locked) return
        lines = lines + UnitLine(locked = { locked })
    }

    fun removeLine(index: Int) {
        if (!locked && index in lines.indices) lines = lines.filterIndexed { i, _ -> i != index }
    }

    /** Valida e grava; entrada inválida é recusada no campo, sem rede, e uma escrita por vez. */
    fun submit() {
        if (closeOnly || !canSubmit) return
        notice = null
        val found = mutableMapOf<String, String>()
        val allocations = allocationsOf(found)
        val cutoff = cutoffOf(found)
        val typedName = name.trim()
        if (typedName.isEmpty() || typedName.length > MAX_NAME_LENGTH) found[FIELD_NAME] = GroupsText.NAME_INVALID
        if (!isEdit) checkCreateOnly(found, allocations)
        errors = found
        if (found.isNotEmpty() || cutoff == null) return
        busy = true
        ownScope.launch { write(typedName, cutoff, allocations) }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "RoomBlockFormState(edit=$isEdit, busy=$busy)"

    private fun checkCreateOnly(
        found: MutableMap<String, String>,
        allocations: List<BlockAllocationInput>,
    ) {
        if (holderGuestId == null && holderCompanyId == null) found[FIELD_HOLDER] = GroupsText.HOLDER_REQUIRED
        if (planId.isEmpty()) found[FIELD_PLAN] = GroupsText.PLAN_REQUIRED
        if (lines.isEmpty() || (allocations.isEmpty() && found.keys.none { it.startsWith("line.") })) {
            found[FIELD_LINES] = GroupsText.LINES_REQUIRED
        }
    }

    private suspend fun write(
        typedName: String,
        cutoff: LocalDate,
        allocations: List<BlockAllocationInput>,
    ) {
        try {
            val saved =
                if (isEdit) {
                    val changed = RoomBlockChangeInput(typedName, cutoff, allocations)
                    source
                        .changeBlock(
                            checkNotNull(editedId),
                            changed,
                            checkNotNull(etag),
                        ).also { etag = it.etag }
                        .value
                } else {
                    val input =
                        RoomBlockInput(typedName, holderGuestId, holderCompanyId, planId, cutoff, allocations)
                    val current = pending?.takeIf { it.first == input } ?: (input to Intent())
                    pending = current
                    source.createBlock(input, current.second)
                }
            currentCoroutineContext().ensureActive()
            pending = null
            unconfirmed = false
            done = saved
            onSaved(saved)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            refuse(e.asApiError())
        } finally {
            busy = false
        }
    }

    private suspend fun refuse(error: ApiError) {
        if (error is ApiError.PreconditionFailed) {
            reread()
            return
        }
        when (classifyWriteFailure(error)) {
            WriteFailure.UNKNOWN -> {
                notice = GroupsText.UNCONFIRMED
                unconfirmed = !isEdit
            }

            WriteFailure.UNKNOWN_STORED -> {
                notice = GroupsText.UNCONFIRMED_STORED
                unconfirmed = !isEdit
                closeOnly = !isEdit
            }

            WriteFailure.DEFINITIVE -> {
                pending = null
                unconfirmed = false
                showRefusal(error)
            }
        }
    }

    private fun showRefusal(error: ApiError) {
        val lineOfType =
            (error as? ApiError.Problem)
                ?.takeIf { it.code == ROOM_TYPE_NOT_IN_PLAN }
                ?.fieldErrors
                ?.firstNotNullOfOrNull {
                    LINE_FIELD
                        .matchEntire(it.field)
                        ?.groupValues
                        ?.get(1)
                        ?.toInt()
                }
        if (lineOfType != null && lineOfType in lines.indices) {
            errors = errors + ("line.$lineOfType.roomTypeId" to error.userMessage)
            return
        }
        val keys = setOf(FIELD_NAME, FIELD_HOLDER, FIELD_PLAN, FIELD_CUTOFF) + lineKeys()
        when (val failure = saveFailureOf(error, keys, ::fieldKeyOf)) {
            is SaveFailure.Refused -> {
                errors = errors + failure.fieldErrors
                notice = failure.message
            }

            is SaveFailure.Stale -> {
                notice = failure.message
            }
        }
    }

    /** O `412`: relê o bloqueio e refaz o formulário com o que o servidor tem. */
    private suspend fun reread() {
        val id = editedId ?: return
        try {
            val fresh = source.block(id)
            currentCoroutineContext().ensureActive()
            etag = fresh.etag
            fill(fresh.value)
            errors = emptyMap()
            notice = GroupsText.STALE
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            notice = e.asApiError().userMessage
        }
    }

    private fun fill(block: RoomBlockResponse) {
        nameValue = block.name
        planId = block.ratePlanId.toString()
        cutoffValue = formatDate(LocalDate.parse(block.cutoffDate))
        lines = linesOf(block.allocations)
    }

    /** As noites a partir da data operacional, as seguidas de mesmo tipo, quantidade e tarifa juntas num período. */
    private fun linesOf(allocations: List<BlockAllocationResponse>): List<UnitLine> {
        val order = roomTypes.map { it.id.toString() }
        val nights =
            allocations
                .filter { !LocalDate.parse(it.date).isBefore(operationalDate) }
                .sortedWith(
                    compareBy<BlockAllocationResponse>({ order.indexOf(it.roomTypeId.toString()) }, { it.date }),
                )
        val runs = mutableListOf<MutableList<BlockAllocationResponse>>()
        nights.forEach { night ->
            val last = runs.lastOrNull()?.last()
            val continues =
                last != null &&
                    last.roomTypeId == night.roomTypeId &&
                    last.quantity == night.quantity &&
                    BigDecimal(last.rate).compareTo(BigDecimal(night.rate)) == 0 &&
                    LocalDate.parse(last.date).plusDays(1) == LocalDate.parse(night.date)
            if (continues) runs.last() += night else runs += mutableListOf(night)
        }
        return runs.map {
            UnitLine(
                it.first().roomTypeId.toString(),
                formatDate(LocalDate.parse(it.first().date)),
                formatDate(LocalDate.parse(it.last().date)),
                it.first().quantity.toString(),
                moneyText(it.first().rate),
                locked = { locked },
            )
        }
    }

    private fun allocationsOf(found: MutableMap<String, String>): List<BlockAllocationInput> {
        val allowed = offeredTypes.map { it.id.toString() }
        return lines.mapIndexedNotNull { index, line ->
            val key = "line.$index"
            // Na alteração o tipo vem do bloqueio lido; o plano é conferido pelo servidor (`ROOM_TYPE_NOT_IN_PLAN`).
            if (line.typeId.isEmpty() || (!isEdit && line.typeId !in allowed)) {
                found["$key.roomTypeId"] = GroupsText.ROOM_TYPE_REQUIRED
            }
            val from = dateOf(line.fromText, "$key.from", found)
            val to = dateOf(line.toText, "$key.to", found)
            if (from != null && to != null && to.isBefore(from)) found["$key.to"] = GroupsText.PERIOD_ORDER
            val quantity =
                wholeOrNull(line.quantityText)?.takeIf { it in QUANTITY_RANGE }
                    ?: null.also { found["$key.quantity"] = GroupsText.QUANTITY_INVALID }
            val rate =
                (MoneyInput.parse(line.rateText) as? InputResult.Valid)
                    ?.value
                    ?.amount
                    ?.takeIf { it.signum() >= 0 }
                    ?: null.also { found["$key.rate"] = GroupsText.RATE_INVALID }
            if (found.keys.any { it.startsWith("$key.") } || from == null || to == null) {
                null
            } else {
                BlockAllocationInput(line.typeId, from, to, checkNotNull(quantity), checkNotNull(rate))
            }
        }
    }

    private fun cutoffOf(found: MutableMap<String, String>): LocalDate? = dateOf(cutoffText, FIELD_CUTOFF, found)

    private fun dateOf(
        text: String,
        key: String,
        found: MutableMap<String, String>,
    ): LocalDate? =
        when (val parsed = DateInput.parse(text)) {
            is InputResult.Valid -> {
                parsed.value.value
            }

            else -> {
                found[key] = GroupsText.INVALID_DATE
                null
            }
        }

    private fun lineKeys(): Set<String> = lines.indices.flatMap { i -> LINE_ATTRIBUTES.map { "line.$i.$it" } }.toSet()

    private fun fieldKeyOf(field: String): String {
        val line = LINE_FIELD.matchEntire(field)
        return when {
            line != null -> "line.${line.groupValues[1]}.${line.groupValues[2]}"
            field == "holderGuestId" || field == "holderCompanyId" -> FIELD_HOLDER
            else -> field
        }
    }

    private fun formatDate(date: LocalDate): String = DateInput.format(BusinessDate(date))
}

private val LINE_ATTRIBUTES = listOf("roomTypeId", "from", "to", "quantity", "rate")
