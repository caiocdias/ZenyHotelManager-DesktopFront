package com.zeny.desktop.core.facade

import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.sdk.client.RatesApi
import com.zeny.desktop.sdk.model.ChildPriceRequest
import com.zeny.desktop.sdk.model.PriceValuesRequest
import com.zeny.desktop.sdk.model.RatePriceChangeResponse
import com.zeny.desktop.sdk.model.RatePriceRemovalRequest
import com.zeny.desktop.sdk.model.RatePriceUpdateRequest
import com.zeny.desktop.sdk.model.RatePricesResponse
import de.quati.kotlin.util.Option
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.uuid.Uuid

private const val MAX_ROOM_TYPES = 50
private const val MAX_DAYS = 366L
private val MAX_PRICE = BigDecimal("1000000.00")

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

/** O preço de uma faixa de criança (de [minAge] a [maxAge]); [amount] `null` é a faixa sem preço. */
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

    /** A seleção já no formato do contrato: um de `from`/`to` e `seasonId` com valor, o outro `null`. */
    private class Checked(
        val roomTypeIds: List<Uuid>,
        val from: String?,
        val to: String?,
        val seasonId: Uuid?,
    )

    private fun checked(selection: RateSelectionInput): Checked {
        if (selection.roomTypeIds.isEmpty() || selection.roomTypeIds.size > MAX_ROOM_TYPES) {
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

    private fun pricesOf(values: PriceValuesInput): PriceValuesRequest {
        val amounts =
            listOfNotNull(values.oneAdult, values.twoAdults, values.extraAdult) +
                values.children.mapNotNull { it.amount }
        if (amounts.any { it.signum() < 0 || it > MAX_PRICE }) throw LocalValidationException("valor fora das regras")
        return PriceValuesRequest(
            children = values.children.map { ChildPriceRequest(it.amount?.toPlainString(), it.maxAge, it.minAge) },
            extraAdult = Option.Some(values.extraAdult?.toPlainString()),
            oneAdult = values.oneAdult.toPlainString(),
            twoAdults = Option.Some(values.twoAdults?.toPlainString()),
        )
    }

    private fun LocalDate.iso(): String = format(DateTimeFormatter.ISO_LOCAL_DATE)

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")
}
