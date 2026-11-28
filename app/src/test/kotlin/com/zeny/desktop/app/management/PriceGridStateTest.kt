package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.AgeRangeResponse
import com.zeny.desktop.sdk.model.ChildRatePriceResponse
import com.zeny.desktop.sdk.model.ObsoleteChildPriceResponse
import com.zeny.desktop.sdk.model.RatePlanDerivationDto
import com.zeny.desktop.sdk.model.UnpricedByDerivationResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class)
class PriceGridStateTest {
    private val manage = setOf(RATES_PLANS_READ, RATES_PRICES_MANAGE, ROOMS_REGISTRY_READ)

    private fun TestScope.state(
        pricing: FakeRatePricingSource,
        registry: FakeRateRegistrySource = FakeRateRegistrySource(),
        permissions: Set<String> = manage,
    ) = PriceGridState(registry, pricing, backgroundScope, permissions, { it.run(null) }) { LocalDate.of(2026, 12, 10) }
        .also {
            runCurrent()
            it.choosePlan(PLAN_1)
            runCurrent()
        }

    @Test
    fun gridShowsBrlValuesAndMarksUnpricedAndObsoleteBands() =
        runTest {
            val pricing =
                FakeRatePricingSource().apply {
                    items =
                        listOf(
                            dailyPrice(
                                "2026-12-01",
                                oneAdult = "1234.50",
                                twoAdults = "300.00",
                                children = listOf(ChildRatePriceResponse("50.00", "Bebê", 2, 0)),
                                obsolete = listOf(ObsoleteChildPriceResponse("10.00", 5, 0)),
                            ),
                            dailyPrice(
                                "2026-12-02",
                                oneAdult = null,
                                twoAdults = null,
                                unpriced =
                                    UnpricedByDerivationResponse(
                                        children = listOf(AgeRangeResponse(2, 0)),
                                        extraAdult = false,
                                        oneAdult = true,
                                        twoAdults = true,
                                    ),
                            ),
                        )
                }
            val state = state(pricing)
            assertEquals(YearMonth.of(2026, 12), state.month)
            assertEquals(PLAN_1, pricing.reads.last().first)
            assertEquals(LocalDate.of(2026, 12, 1), pricing.reads.last().second)
            assertEquals(31, state.days.size)

            val first = state.days[0]
            assertEquals("R$ 1.234,50", first.oneAdult)
            assertEquals("R$ 300,00", first.twoAdults)
            assertNull(first.extraAdult)
            assertEquals(listOf("Bebê" to "R$ 50,00"), first.children.map { it.label to it.amount })
            assertEquals(listOf("0 a 5 anos: R$ 10,00"), first.obsolete)
            assertFalse(first.noPrice)

            val derived = state.days[1]
            assertNull(derived.oneAdult)
            assertEquals(
                listOf(RateRegistryText.ONE_ADULT, RateRegistryText.TWO_ADULTS, "0 a 2 anos"),
                derived.unpricedByDerivation,
            )
            assertFalse(derived.noPrice)

            assertTrue(state.days[2].noPrice, "a data sem preço é marcada")
        }

    @Test
    fun pagingByMonthAndRoomTypeReadsOneMonthOfOneType() =
        runTest {
            val pricing = FakeRatePricingSource()
            val state = state(pricing)
            state.nextMonth()
            runCurrent()
            assertEquals(LocalDate.of(2027, 1, 1), pricing.reads.last().second)
            assertEquals(31, state.days.size)
            state.previousMonth()
            state.previousMonth()
            runCurrent()
            assertEquals(LocalDate.of(2026, 11, 1), pricing.reads.last().second)
            assertEquals(30, state.days.size)
        }

    @Test
    fun readFailureShowsTheCatalogMessage() =
        runTest {
            val pricing = FakeRatePricingSource()
            val state = state(pricing)
            val failure = ApiError.Network(IllegalStateException("x"))
            pricing.failWith = failure
            state.nextMonth()
            runCurrent()
            assertEquals(failure.userMessage, state.message)
        }

    @Test
    fun afterBulkUpdateTheMonthIsReadAgainFromTheServer() =
        runTest {
            val pricing = FakeRatePricingSource()
            val state = state(pricing)
            val before = pricing.reads.size
            state.openBulk()
            val bulk = assertNotNull(state.bulk)
            assertEquals(setOf(TYPE_A), bulk.selection.selectedRoomTypes, "o tipo da grade já vem marcado")
            bulk.selection.fromText = "01/12/2026"
            bulk.selection.toText = "31/12/2026"
            bulk.oneAdultText = "100"
            runCurrent()
            bulk.submit()
            runCurrent()
            assertEquals(1, pricing.updates.size)
            assertEquals(before + 1, pricing.reads.size)
            assertEquals(LocalDate.of(2026, 12, 1), pricing.reads.last().second)
            assertNotNull(state.bulk, "o formulário continua aberto com o resultado")
            state.closeBulk()
            assertNull(state.bulk)
        }

    @Test
    fun derivedPlanShowsNoticeAndNoWriteActions() =
        runTest {
            val registry =
                FakeRateRegistrySource().apply {
                    plans[1] =
                        ratePlanResponse(
                            PLAN_2,
                            "PROMO",
                            "Promocional",
                            derivation =
                                RatePlanDerivationDto(
                                    basePlanId = Uuid.parse(PLAN_1),
                                    percent = Option.Some("-10"),
                                    type = RatePlanDerivationDto.Type.PERCENT,
                                ),
                        )
                }
            val state = state(FakeRatePricingSource(), registry)
            state.choosePlan(PLAN_2)
            runCurrent()
            assertTrue(state.derived)
            assertEquals(RateRegistryText.PRICES_DERIVED, state.notice)
            assertFalse(state.canWrite)
            state.openBulk()
            assertNull(state.bulk)
        }

    @Test
    fun serverSayingDerivedAlsoMakesTheGridReadOnly() =
        runTest {
            val state = state(FakeRatePricingSource().apply { derived = true })
            assertTrue(state.derived)
            assertFalse(state.canWrite)
        }

    @Test
    fun withoutPricesManageTheGridIsReadOnly() =
        runTest {
            val state = state(FakeRatePricingSource(), permissions = setOf(RATES_PLANS_READ))
            assertFalse(state.canWrite)
            assertNull(state.notice)
            state.openBulk()
            assertNull(state.bulk)
        }

    @Test
    fun withoutRoomsRegistryReadThePlansStillLoadAndRoomTypesAreNotRead() =
        runTest {
            val registry = FakeRateRegistrySource()
            val state =
                state(FakeRatePricingSource(), registry, setOf(RATES_PLANS_READ, RATES_PRICES_MANAGE))
            assertEquals(2, state.plans.size)
            assertEquals(0, registry.roomTypeReads)
            assertEquals(RateRegistryText.NO_ROOM_TYPES_PERMISSION, state.message)
        }

    @Test
    fun withRoomsRegistryReadTheRoomTypesAreReadAndNamed() =
        runTest {
            val registry = FakeRateRegistrySource()
            val state = state(FakeRatePricingSource(), registry)
            assertEquals(1, registry.roomTypeReads)
            assertEquals(listOf("Standard"), state.roomTypes.map { it.name })
        }
}
