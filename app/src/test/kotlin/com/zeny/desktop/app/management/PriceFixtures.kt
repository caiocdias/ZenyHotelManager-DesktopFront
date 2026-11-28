package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.PriceValuesInput
import com.zeny.desktop.core.facade.RateSelectionInput
import com.zeny.desktop.core.facade.RestrictionChangeInput
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.ChildRatePriceResponse
import com.zeny.desktop.sdk.model.DailyRatePriceResponse
import com.zeny.desktop.sdk.model.EffectiveRestrictionResponse
import com.zeny.desktop.sdk.model.ObsoleteChildPriceResponse
import com.zeny.desktop.sdk.model.RatePriceChangeResponse
import com.zeny.desktop.sdk.model.RatePricesResponse
import com.zeny.desktop.sdk.model.RestrictionChangeResponse
import com.zeny.desktop.sdk.model.RestrictionDayResponse
import com.zeny.desktop.sdk.model.RestrictionValuesDto
import com.zeny.desktop.sdk.model.RestrictionsResponse
import com.zeny.desktop.sdk.model.RoomTypeRestrictionResponse
import com.zeny.desktop.sdk.model.UnpricedByDerivationResponse
import de.quati.kotlin.util.Option
import java.time.LocalDate
import kotlin.uuid.Uuid

internal val DEFAULT_BANDS = listOf(ChildAgeBand(0, 2, "Bebê"), ChildAgeBand(3, 11, "Criança"))

@Suppress("LongParameterList") // o preço diário lido, campo a campo
internal fun dailyPrice(
    date: String,
    roomTypeId: String = TYPE_A,
    oneAdult: String? = "250.00",
    twoAdults: String? = "300.00",
    extraAdult: String? = null,
    children: List<ChildRatePriceResponse> = emptyList(),
    unpriced: UnpricedByDerivationResponse? = null,
    obsolete: List<ObsoleteChildPriceResponse> = emptyList(),
) = DailyRatePriceResponse(
    children = children,
    date = date,
    extraAdult = Option.Some(extraAdult),
    obsoleteChildren = obsolete,
    oneAdult = Option.Some(oneAdult),
    roomTypeId = Uuid.parse(roomTypeId),
    twoAdults = Option.Some(twoAdults),
    unpricedByDerivation = Option.Some(unpriced),
)

internal fun pricesResponse(
    items: List<DailyRatePriceResponse>,
    derived: Boolean = false,
    plan: String = PLAN_1,
) = RatePricesResponse(
    derived = derived,
    from = "2026-12-01",
    items = items,
    pricedBy = Uuid.parse(plan),
    ratePlanId = Uuid.parse(plan),
    to = "2026-12-31",
)

internal fun restrictionValues(
    closed: Boolean? = null,
    minStay: Int? = null,
    maxStay: Int? = null,
) = RestrictionValuesDto(
    closed = Option.Some(closed),
    closedToArrival = Option.Some(null),
    closedToDeparture = Option.Some(null),
    maxAdvanceDays = Option.Some(null),
    maxStay = Option.Some(maxStay),
    minAdvanceDays = Option.Some(null),
    minStay = Option.Some(minStay),
)

/** Um dia com restrição lida: a geral, a do tipo e a efetiva (com os campos que vieram do tipo). */
@Suppress("LongParameterList") // o dia lido, campo a campo
internal fun restrictionDay(
    date: String,
    general: RestrictionValuesDto? = null,
    specific: RestrictionValuesDto? = null,
    roomTypeId: String = TYPE_A,
    effectiveClosed: Boolean = false,
    effectiveMinStay: Int? = null,
    effectiveMaxStay: Int? = null,
    fromRoomType: List<EffectiveRestrictionResponse.FromRoomTypeItem> = emptyList(),
) = RestrictionDayResponse(
    date = date,
    general = Option.Some(general),
    roomTypes =
        listOf(
            RoomTypeRestrictionResponse(
                effective =
                    EffectiveRestrictionResponse(
                        closed = effectiveClosed,
                        closedToArrival = false,
                        closedToDeparture = false,
                        fromRoomType = fromRoomType,
                        maxAdvanceDays = Option.Some(null),
                        maxStay = Option.Some(effectiveMaxStay),
                        minAdvanceDays = Option.Some(null),
                        minStay = Option.Some(effectiveMinStay),
                    ),
                roomTypeId = Uuid.parse(roomTypeId),
                specific = Option.Some(specific),
            ),
        ),
)

/** A fonte falsa dos preços: as leituras e as gravações ficam registradas; a aprovação é simulável. */
internal class FakeRatePricingSource : RatePricingSource {
    data class UpdateCall(
        val planId: String,
        val selection: RateSelectionInput,
        val values: PriceValuesInput,
        val token: String?,
    )

    data class RemoveCall(
        val planId: String,
        val selection: RateSelectionInput,
        val token: String?,
    )

    var items: List<DailyRatePriceResponse> = emptyList()
    var derived = false
    var bands: List<ChildAgeBand> = DEFAULT_BANDS
    var bandsFailure: Exception? = null
    var needsApproval = false
    var failWith: Exception? = null
    var updateFailure: Exception? = null
    var derivedPlans: List<String> = emptyList()
    val reads = mutableListOf<Triple<String, LocalDate, String>>()
    val updates = mutableListOf<UpdateCall>()
    val removals = mutableListOf<RemoveCall>()
    var restrictionDays: List<RestrictionDayResponse> = emptyList()
    var restrictionReadFailure: Exception? = null
    var restrictionUpdateFailure: Exception? = null
    val restrictionReads = mutableListOf<Triple<String, LocalDate, String>>()
    val restrictionUpdates = mutableListOf<Triple<String, RateSelectionInput, RestrictionChangeInput>>()

    override suspend fun prices(
        ratePlanId: String,
        from: LocalDate,
        to: LocalDate,
        roomTypeId: String,
    ): RatePricesResponse {
        reads += Triple(ratePlanId, from, roomTypeId)
        failWith?.takeIf { reads.size > 1 }?.let { throw it }
        return pricesResponse(items.filter { it.roomTypeId.toString() == roomTypeId }, derived, ratePlanId)
    }

    override fun updatePrices(
        ratePlanId: String,
        selection: RateSelectionInput,
        values: PriceValuesInput,
    ) = action { token ->
        updates += UpdateCall(ratePlanId, selection, values, token)
        token
    }

    override fun removePrices(
        ratePlanId: String,
        selection: RateSelectionInput,
    ) = action { token ->
        removals += RemoveCall(ratePlanId, selection, token)
        token
    }

    override suspend fun childAgeBands(): List<ChildAgeBand> {
        bandsFailure?.let { throw it }
        return bands
    }

    private fun action(record: (String?) -> String?) =
        ApprovableAction<RatePriceChangeResponse> { token ->
            record(token)
            updateFailure?.let { throw it }
            if (needsApproval && token == null) {
                throw ApiError.ApprovalRequired("rates.price", "rates.prices.override", PLAN_1, null, null)
            }
            ApiResponse(
                RatePriceChangeResponse(
                    changed = 1,
                    created = 2,
                    derivedRatePlanIds = derivedPlans.map(Uuid::parse),
                    matchedDates = 3,
                    ratePlanId = Uuid.parse(PLAN_1),
                    removed = 4,
                ),
                null,
                200,
            )
        }

    override suspend fun restrictions(
        ratePlanId: String,
        from: LocalDate,
        to: LocalDate,
        roomTypeId: String,
    ): RestrictionsResponse {
        restrictionReads += Triple(ratePlanId, from, roomTypeId)
        restrictionReadFailure?.let { throw it }
        return RestrictionsResponse(
            from = from.toString(),
            items = restrictionDays,
            ratePlanId = Uuid.parse(ratePlanId),
            to = to.toString(),
        )
    }

    override suspend fun updateRestrictions(
        ratePlanId: String,
        selection: RateSelectionInput,
        change: RestrictionChangeInput,
    ): RestrictionChangeResponse {
        restrictionUpdates += Triple(ratePlanId, selection, change)
        restrictionUpdateFailure?.let { throw it }
        return RestrictionChangeResponse(
            changed = 1,
            created = 2,
            fields = emptyList(),
            general = selection.roomTypeIds.isEmpty(),
            matchedDates = 3,
            ratePlanId = Uuid.parse(ratePlanId),
            removed = 4,
            roomTypeIds = emptyList(),
        )
    }
}
