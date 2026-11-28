package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.RestrictionField
import com.zeny.desktop.sdk.model.EffectiveRestrictionResponse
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

@OptIn(ExperimentalCoroutinesApi::class)
class RestrictionGridStateTest {
    private val manage = setOf(RATES_PLANS_READ, RATES_RESTRICTIONS_MANAGE, ROOMS_REGISTRY_READ)

    private fun TestScope.state(
        pricing: FakeRatePricingSource,
        permissions: Set<String> = manage,
        registry: FakeRateRegistrySource = FakeRateRegistrySource(),
    ) = RestrictionGridState(registry, pricing, backgroundScope, permissions) {
        LocalDate.of(2026, 12, 10)
    }.also {
        runCurrent()
        it.choosePlan(PLAN_1)
        runCurrent()
    }

    @Test
    fun monthShowsGeneralTypeAndEffectiveWithInheritedFieldsMarked() =
        runTest {
            val pricing =
                FakeRatePricingSource().apply {
                    restrictionDays =
                        listOf(
                            restrictionDay(
                                "2026-12-24",
                                general = restrictionValues(closed = true, minStay = 3),
                                specific = restrictionValues(minStay = 2),
                                effectiveClosed = true,
                                effectiveMinStay = 2,
                                fromRoomType = listOf(EffectiveRestrictionResponse.FromRoomTypeItem.MIN_STAY),
                            ),
                        )
                }
            val state = state(pricing)
            assertEquals(YearMonth.of(2026, 12), state.month)
            assertEquals(Triple(PLAN_1, LocalDate.of(2026, 12, 1), TYPE_A), pricing.restrictionReads.last())

            val day = state.days.single()
            assertEquals(LocalDate.of(2026, 12, 24), day.date)
            assertEquals(listOf(RestrictionField.CLOSED, RestrictionField.MIN_STAY), day.general.map { it.field })
            assertEquals(listOf(RestrictionField.MIN_STAY), day.specific.map { it.field })
            val effective = day.effective.associateBy { it.field }
            assertEquals(setOf(RestrictionField.CLOSED, RestrictionField.MIN_STAY), effective.keys)
            assertTrue(effective.getValue(RestrictionField.CLOSED).inherited, "veio da geral do plano")
            assertFalse(effective.getValue(RestrictionField.MIN_STAY).inherited, "veio do tipo")
            assertEquals(
                RestrictionText.cellText(RestrictionField.MIN_STAY, 2),
                effective.getValue(RestrictionField.MIN_STAY).text,
            )
        }

    @Test
    fun pagingReadsTheMonthOfTheChosenType() =
        runTest {
            val pricing = FakeRatePricingSource()
            val state = state(pricing)
            state.nextMonth()
            runCurrent()
            assertEquals(Triple(PLAN_1, LocalDate.of(2027, 1, 1), TYPE_A), pricing.restrictionReads.last())
            state.previousMonth()
            state.previousMonth()
            runCurrent()
            assertEquals(LocalDate.of(2026, 11, 1), pricing.restrictionReads.last().second)
            assertTrue(state.days.isEmpty())
        }

    @Test
    fun readFailureShowsTheCatalogMessage() =
        runTest {
            val failure = ApiError.Network(IllegalStateException("x"))
            val pricing = FakeRatePricingSource().apply { restrictionReadFailure = failure }
            val state = state(pricing)
            assertEquals(failure.userMessage, state.message)
            assertTrue(state.days.isEmpty())
        }

    @Test
    fun withoutRestrictionsManageTheGridIsReadOnly() =
        runTest {
            val state = state(FakeRatePricingSource(), permissions = setOf(RATES_PLANS_READ))
            assertFalse(state.canManage)
            state.openBulk()
            assertNull(state.bulk)
        }

    @Test
    fun withRestrictionsManageTheBulkOpensAndRereadsTheMonthAfterSuccess() =
        runTest {
            val pricing = FakeRatePricingSource()
            val state = state(pricing)
            state.openBulk()
            val bulk = assertNotNull(state.bulk)
            bulk.setMode(RestrictionField.CLOSED, FieldMode.SET)
            bulk.selection.fromText = "11/12/2026"
            bulk.selection.toText = "12/12/2026"
            val reads = pricing.restrictionReads.size
            bulk.submit()
            runCurrent()
            assertEquals(1, pricing.restrictionUpdates.size)
            assertEquals(reads + 1, pricing.restrictionReads.size, "a grade do mês é relida")
            state.closeBulk()
            assertNull(state.bulk)
        }

    @Test
    fun withoutRoomsRegistryReadThePlansStillLoadAndRoomTypesAreNotRead() =
        runTest {
            val registry = FakeRateRegistrySource()
            val state =
                state(FakeRatePricingSource(), setOf(RATES_PLANS_READ, RATES_RESTRICTIONS_MANAGE), registry)
            assertEquals(2, state.plans.size)
            assertEquals(0, registry.roomTypeReads)
            assertEquals(RateRegistryText.NO_ROOM_TYPES_PERMISSION, state.message)
            assertFalse(state.empty, "não é 'sem restrições gravadas'")
        }

    @Test
    fun aPlanWithoutRoomTypesSaysSoInsteadOfNoRestrictions() =
        runTest {
            val registry = FakeRateRegistrySource()
            registry.roomTypes = emptyList()
            val state = state(FakeRatePricingSource(), registry = registry)
            assertEquals(RateRegistryText.PLAN_WITHOUT_ROOM_TYPES, state.message)
            assertFalse(state.empty)
        }
}
