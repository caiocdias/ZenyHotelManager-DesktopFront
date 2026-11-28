package com.zeny.desktop.core.facade

import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.sdk.client.RatesApi
import com.zeny.desktop.sdk.model.ChildPriceRequest
import com.zeny.desktop.sdk.model.PriceValuesRequest
import com.zeny.desktop.sdk.model.RatePriceChangeResponse
import com.zeny.desktop.sdk.model.RatePriceRemovalRequest
import com.zeny.desktop.sdk.model.RatePriceUpdateRequest
import com.zeny.desktop.sdk.model.RatePricesResponse
import com.zeny.desktop.sdk.model.RestrictionChangeResponse
import com.zeny.desktop.sdk.model.RestrictionUpdateRequest
import com.zeny.desktop.sdk.model.RestrictionValuesDto
import com.zeny.desktop.sdk.model.RestrictionsResponse
import de.quati.kotlin.util.Option
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.uuid.Uuid

private const val MAX_ROOM_TYPES = 50
private const val MAX_DAYS = 366L

private fun money(amount: BigDecimal?): String? = amount?.setScale(2)?.toPlainString()

private val MAX_PRICE = BigDecimal("1000000.00")
private const val MAX_STAY_NIGHTS = 365
private const val MAX_ADVANCE = 730

/** O período de uma seleção em massa: datas (de `from` a `to`) ou uma temporada. */
sealed interface RatePeriod {
    data class Dates(
        val from: LocalDate,
        val to: LocalDate,
    ) : RatePeriod

    data class Season(
        val seasonId: String,
    ) : RatePeriod
}

/**
 * As linhas que uma gravação ou retirada em massa atinge: os tipos de UH do plano × o [period] × os [weekdays]. Lista
 * vazia de [weekdays] é "todos os dias", e só a tela a monta, por escolha explícita.
 */
data class RateSelectionInput(
    val roomTypeIds: List<String>,
    val period: RatePeriod,
    val weekdays: List<DayOfWeek>,
)

/** O preço de uma faixa de criança (de [minAge] a [maxAge]); [amount] `null` é a faixa sem preço (sai do pedido). */
data class ChildPriceInput(
    val minAge: Int,
    val maxAge: Int,
    val amount: BigDecimal?,
)

/** Os valores gravados em cada linha: um adulto, dois, adulto extra e uma entrada por faixa atual do hotel. */
data class PriceValuesInput(
    val oneAdult: BigDecimal,
    val twoAdults: BigDecimal?,
    val extraAdult: BigDecimal?,
    val children: List<ChildPriceInput>,
)

/** Os sete campos de uma restrição, como o contrato os nomeia (`set` e `clear`). */
enum class RestrictionField {
    CLOSED,
    CLOSED_TO_ARRIVAL,
    CLOSED_TO_DEPARTURE,
    MIN_STAY,
    MAX_STAY,
    MIN_ADVANCE_DAYS,
    MAX_ADVANCE_DAYS,
}

/** Os valores de uma restrição; `null` é o campo que não se define. */
data class RestrictionValues(
    val closed: Boolean? = null,
    val closedToArrival: Boolean? = null,
    val closedToDeparture: Boolean? = null,
    val minStay: Int? = null,
    val maxStay: Int? = null,
    val minAdvanceDays: Int? = null,
    val maxAdvanceDays: Int? = null,
) {
    internal fun isEmpty(): Boolean = this == RestrictionValues()

    internal fun fieldsSet(): Set<RestrictionField> =
        buildSet {
            if (closed != null) add(RestrictionField.CLOSED)
            if (closedToArrival != null) add(RestrictionField.CLOSED_TO_ARRIVAL)
            if (closedToDeparture != null) add(RestrictionField.CLOSED_TO_DEPARTURE)
            if (minStay != null) add(RestrictionField.MIN_STAY)
            if (maxStay != null) add(RestrictionField.MAX_STAY)
            if (minAdvanceDays != null) add(RestrictionField.MIN_ADVANCE_DAYS)
            if (maxAdvanceDays != null) add(RestrictionField.MAX_ADVANCE_DAYS)
        }
}

/** O que a gravação em massa de restrições muda: os campos de [set] passam a valer e os de [clear] são retirados. */
data class RestrictionChangeInput(
    val set: RestrictionValues,
    val clear: Set<RestrictionField>,
)

/**
 * Os preços diários de um plano: a leitura de um período de um tipo de UH e a gravação e a retirada em massa. As
 * escritas podem pedir aprovação (`APPROVAL_REQUIRED` para tarifa publicada): a repetição leva o mesmo corpo e só
 * acrescenta o `X-Approval-Token`. Nenhuma tem `Idempotency-Key` nem `ETag`. Todo campo vai explícito (ADR 0014 e
 * ADR 0016): `weekdays`, `roomTypeIds` e `children` como lista, `from`/`to` e `seasonId` um com valor e o outro
 * `null`. Recusa local (id inválido, seleção vazia, período, valor) lança antes de ir à rede.
 */
class RatePricingFacade internal constructor(
    private val rates: RatesApi,
    private val executor: ApiExecutor,
) {
    suspend fun prices(
        ratePlanId: String,
        from: LocalDate,
        to: LocalDate,
        roomTypeId: String,
    ): RatePricesResponse {
        val plan = uuidOf(ratePlanId)
        val type = uuidOf(roomTypeId)
        return executor
            .execute { rates.listRatePlanPrices(plan, from.iso(), to.iso(), type, it.headers) }
            .value
    }

    fun updatePrices(
        ratePlanId: String,
        selection: RateSelectionInput,
        values: PriceValuesInput,
    ): ApprovableAction<RatePriceChangeResponse> {
        val plan = uuidOf(ratePlanId)
        val checked = checked(selection)
        val request =
            RatePriceUpdateRequest(
                from = Option.Some(checked.from),
                prices = pricesOf(values),
                roomTypeIds = checked.roomTypeIds,
                seasonId = Option.Some(checked.seasonId),
                to = Option.Some(checked.to),
                weekdays =
                    Option.Some(
                        selection.weekdays.map { RatePriceUpdateRequest.WeekdaysItem.fromSerial(it.name) },
                    ),
            )
        return executor.approvableWithoutKey { rates.updateRatePlanPrices(plan, it.approvalToken, request, it.headers) }
    }

    fun removePrices(
        ratePlanId: String,
        selection: RateSelectionInput,
    ): ApprovableAction<RatePriceChangeResponse> {
        val plan = uuidOf(ratePlanId)
        val checked = checked(selection)
        val request =
            RatePriceRemovalRequest(
                from = Option.Some(checked.from),
                roomTypeIds = checked.roomTypeIds,
                seasonId = Option.Some(checked.seasonId),
                to = Option.Some(checked.to),
                weekdays =
                    Option.Some(
                        selection.weekdays.map { RatePriceRemovalRequest.WeekdaysItem.fromSerial(it.name) },
                    ),
            )
        return executor.approvableWithoutKey { rates.removeRatePlanPrices(plan, it.approvalToken, request, it.headers) }
    }

    suspend fun restrictions(
        ratePlanId: String,
        from: LocalDate,
        to: LocalDate,
        roomTypeId: String,
    ): RestrictionsResponse {
        val plan = uuidOf(ratePlanId)
        val type = uuidOf(roomTypeId)
        return executor
            .execute { rates.listRatePlanRestrictions(plan, from.iso(), to.iso(), type, it.headers) }
            .value
    }

    /**
     * Grava as restrições em massa, sem aprovação. [RateSelectionInput.roomTypeIds] vazio é "Geral do plano" (só a tela
     * o monta, por escolha explícita). Todo campo de `set` vai explícito (o que não se define, `null`).
     */
    suspend fun updateRestrictions(
        ratePlanId: String,
        selection: RateSelectionInput,
        change: RestrictionChangeInput,
    ): RestrictionChangeResponse {
        val plan = uuidOf(ratePlanId)
        val checked = checked(selection, allowGeneral = true)
        val set = checked(change)
        val request =
            RestrictionUpdateRequest(
                clear =
                    Option.Some(
                        RestrictionField.entries
                            .filter { it in change.clear }
                            .map { RestrictionUpdateRequest.ClearItem.fromSerial(it.name) },
                    ),
                from = Option.Some(checked.from),
                roomTypeIds = Option.Some(checked.roomTypeIds),
                seasonId = Option.Some(checked.seasonId),
                set = Option.Some(set),
                to = Option.Some(checked.to),
                weekdays =
                    Option.Some(
                        selection.weekdays.map { RestrictionUpdateRequest.WeekdaysItem.fromSerial(it.name) },
                    ),
            )
        return executor.execute { rates.updateRatePlanRestrictions(plan, request, it.headers) }.value
    }

    private fun checked(change: RestrictionChangeInput): RestrictionValuesDto {
        val set = change.set
        val stays = listOfNotNull(set.minStay, set.maxStay)
        val advances = listOfNotNull(set.minAdvanceDays, set.maxAdvanceDays)
        val inRange =
            stays.all { it in 1..MAX_STAY_NIGHTS } &&
                advances.all { it in 0..MAX_ADVANCE } &&
                rangeOrdered(set.minStay, set.maxStay) &&
                rangeOrdered(set.minAdvanceDays, set.maxAdvanceDays)
        val nothingToChange = set.isEmpty() && change.clear.isEmpty()
        if (!inRange || nothingToChange || set.fieldsSet().any { it in change.clear }) {
            throw LocalValidationException("restrição fora das regras")
        }
        return RestrictionValuesDto(
            closed = Option.Some(set.closed),
            closedToArrival = Option.Some(set.closedToArrival),
            closedToDeparture = Option.Some(set.closedToDeparture),
            maxAdvanceDays = Option.Some(set.maxAdvanceDays),
            maxStay = Option.Some(set.maxStay),
            minAdvanceDays = Option.Some(set.minAdvanceDays),
            minStay = Option.Some(set.minStay),
        )
    }

    private fun rangeOrdered(
        min: Int?,
        max: Int?,
    ): Boolean = min == null || max == null || min <= max

    /** A seleção já no formato do contrato: um de `from`/`to` e `seasonId` com valor, o outro `null`. */
    private class Checked(
        val roomTypeIds: List<Uuid>,
        val from: String?,
        val to: String?,
        val seasonId: Uuid?,
    )

    private fun checked(
        selection: RateSelectionInput,
        allowGeneral: Boolean = false,
    ): Checked {
        if ((selection.roomTypeIds.isEmpty() && !allowGeneral) || selection.roomTypeIds.size > MAX_ROOM_TYPES) {
            throw LocalValidationException("tipos de UH fora das regras")
        }
        val types = selection.roomTypeIds.map(::uuidOf)
        return when (val period = selection.period) {
            is RatePeriod.Dates -> {
                val days = ChronoUnit.DAYS.between(period.from, period.to) + 1
                if (days < 1 || days > MAX_DAYS) throw LocalValidationException("período fora das regras")
                Checked(types, period.from.iso(), period.to.iso(), null)
            }

            is RatePeriod.Season -> {
                Checked(types, null, null, uuidOf(period.seasonId))
            }
        }
    }

    /**
     * Os valores no formato do contrato. Valor negativo, acima de 1.000.000,00 ou com mais de 2 casas é recusado
     * antes da rede. A faixa sem valor ([ChildPriceInput.amount] `null`) é omitida do `children`: o servidor exige
     * `amount` em cada faixa enviada e trata a omitida como "sem preço de criança".
     */
    private fun pricesOf(values: PriceValuesInput): PriceValuesRequest {
        val children = values.children.filter { it.amount != null }
        val amounts =
            listOfNotNull(values.oneAdult, values.twoAdults, values.extraAdult) + children.mapNotNull { it.amount }
        val refused = amounts.any { it.signum() < 0 || it > MAX_PRICE || it.stripTrailingZeros().scale() > 2 }
        if (refused) throw LocalValidationException("valor fora das regras")
        return PriceValuesRequest(
            children = children.map { ChildPriceRequest(money(it.amount), it.maxAge, it.minAge) },
            extraAdult = Option.Some(money(values.extraAdult)),
            oneAdult = money(values.oneAdult),
            twoAdults = Option.Some(money(values.twoAdults)),
        )
    }

    private fun LocalDate.iso(): String = format(DateTimeFormatter.ISO_LOCAL_DATE)

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")
}
