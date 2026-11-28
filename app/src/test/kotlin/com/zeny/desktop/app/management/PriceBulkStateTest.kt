package com.zeny.desktop.app.management

import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.ChildPriceInput
import com.zeny.desktop.core.facade.RatePeriod
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.RatePriceChangeResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PriceBulkStateTest {
    private val manage = setOf(RATES_PLANS_READ, RATES_PRICES_MANAGE)
    private var changes = 0

    private fun selection() =
        RateSelectionState(
            listOf(roomTypeResponse(TYPE_A, "Standard"), roomTypeResponse(TYPE_B, "Luxo")),
            listOf(seasonResponse()),
        ).apply {
            toggleRoomType(TYPE_A)
            fromText = "01/12/2026"
            toText = "31/12/2026"
        }

    private fun TestScope.state(
        source: FakeRatePricingSource,
        permissions: Set<String> = manage,
        approve: suspend (ApprovableAction<RatePriceChangeResponse>) -> ApiResponse<RatePriceChangeResponse>? = {
            it.run(null)
        },
    ) = PriceBulkState(source, backgroundScope, permissions, PLAN_1, selection(), approve) { changes++ }
        .also { runCurrent() }

    @Test
    fun everyCurrentChildBandIsSentAndEmptyBandsAreWarned() =
        runTest {
            val source = FakeRatePricingSource()
            val state = state(source)
            state.oneAdultText = "1.234,5"
            state.twoAdultsText = "300"
            state.setChildText(0, "50,00")
            assertEquals(RateRegistryText.BULK_CHILD_WARNING, state.childWarning)
            assertEquals(listOf("Criança"), state.emptyBandLabels, "a faixa sem preço é avisada")
            state.submit()
            runCurrent()

            val call = source.updates.single()
            assertEquals(PLAN_1, call.planId)
            assertEquals(BigDecimal("1234.50"), call.values.oneAdult)
            assertEquals(BigDecimal("300.00"), call.values.twoAdults)
            assertNull(call.values.extraAdult)
            assertEquals(
                listOf(ChildPriceInput(0, 2, BigDecimal("50.00"))),
                call.values.children,
            )
            assertEquals(listOf(TYPE_A), call.selection.roomTypeIds)
            assertEquals(
                RatePeriod.Dates(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)),
                call.selection.period,
            )
            assertEquals(bulkResultText(2, 1, 4, 0), state.message)
            assertEquals(1, changes, "a grade é relida")
            assertFalse(state.busy)
        }

    @Test
    fun noBandFilledSendsAnEmptyChildrenListAndAGateWaitsForTheBands() =
        runTest {
            val source = FakeRatePricingSource()
            val state = state(source)
            assertFalse(state.bandsLoading)
            state.oneAdultText = "100"
            state.submit()
            runCurrent()
            assertEquals(
                emptyList(),
                source.updates
                    .single()
                    .values.children,
            )
        }

    @Test
    fun savingWaitsWhileTheBandsAreStillLoading() =
        runTest {
            val source = FakeRatePricingSource()
            val state = PriceBulkState(source, backgroundScope, manage, PLAN_1, selection(), { it.run(null) }) {}
            assertTrue(state.bandsLoading)
            state.oneAdultText = "100"
            state.submit()
            assertNull(state.message, "carregando não é 'faixas não lidas'")
            runCurrent()
            assertTrue(source.updates.isEmpty())
            assertFalse(state.bandsLoading)
        }

    @Test
    fun serverFieldPathsMarkTheValueFieldsAndTheSentBands() =
        runTest {
            val error =
                ApiError.Problem(
                    400,
                    "VALIDATION_FAILED",
                    null,
                    listOf(
                        FieldError("prices.oneAdult", "INVALID", "um adulto inválido"),
                        FieldError("prices.children[0].amount", "INVALID", "faixa inválida"),
                    ),
                )
            val source = FakeRatePricingSource().apply { updateFailure = error }
            val state = state(source)
            state.oneAdultText = "100"
            state.setChildText(1, "5")
            state.submit()
            runCurrent()
            assertEquals("um adulto inválido", state.fieldErrors["oneAdult"])
            assertEquals("faixa inválida", state.fieldErrors[childField(1)])
        }

    @Test
    fun singleBandFromZeroToChildMaxAgeWhenHotelHasNoBands() {
        val policies = policySettings().copy(childAgeBands = emptyList(), childMaxAge = 12)
        assertEquals(listOf(ChildAgeBand(0, 12, "0 a 12 anos")), childBandsOf(policies))
        assertEquals(
            listOf(ChildAgeBand(0, 2, "Bebê"), ChildAgeBand(3, 11, "Criança")),
            childBandsOf(policySettings()),
        )
    }

    @Test
    fun withoutReadingChildBandsSavingIsRefusedLocally() =
        runTest {
            val source = FakeRatePricingSource().apply { bandsFailure = ApiError.Network(IllegalStateException("x")) }
            val state = state(source)
            state.oneAdultText = "100"
            state.submit()
            runCurrent()
            assertTrue(source.updates.isEmpty())
            assertEquals(RateRegistryText.BULK_CHILD_BANDS_UNREAD, state.message)
            assertFalse(state.busy)
        }

    @Test
    fun allDaysChoiceSendsEmptyWeekdaysAndNoDayMarkedIsRefused() =
        runTest {
            val source = FakeRatePricingSource()
            val state = state(source)
            state.oneAdultText = "100"
            state.submit()
            runCurrent()
            assertEquals(
                emptyList(),
                source.updates
                    .single()
                    .selection.weekdays,
                "Todos os dias, por escolha",
            )

            state.selection.toggleDay(DayOfWeek.FRIDAY)
            state.selection.toggleDay(DayOfWeek.FRIDAY)
            assertTrue(state.selection.days.isEmpty() && !state.selection.allDays)
            state.submit()
            runCurrent()
            assertEquals(1, source.updates.size, "nenhum dia marcado não vai à rede")
            assertEquals(RateRegistryText.BULK_WEEKDAYS_REQUIRED, state.selectionErrors[SELECTION_WEEKDAYS])

            state.selection.toggleDay(DayOfWeek.SATURDAY)
            state.selection.toggleDay(DayOfWeek.MONDAY)
            state.submit()
            runCurrent()
            assertEquals(
                listOf(DayOfWeek.MONDAY, DayOfWeek.SATURDAY),
                source.updates
                    .last()
                    .selection.weekdays,
            )
        }

    @Test
    fun noRoomTypeIsRefusedAndNeverBecomesAllTypes() =
        runTest {
            val source = FakeRatePricingSource()
            val state = state(source)
            state.selection.toggleRoomType(TYPE_A)
            state.oneAdultText = "100"
            state.submit()
            runCurrent()
            assertTrue(source.updates.isEmpty())
            assertEquals(RateRegistryText.BULK_ROOM_TYPES_REQUIRED, state.selectionErrors[SELECTION_ROOM_TYPES])
        }

    @Test
    fun invalidMoneyIsRefusedInTheFieldWithoutNetwork() =
        runTest {
            val source = FakeRatePricingSource()
            val state = state(source)
            listOf("-1,00", "1.000.000,01", "12,345", "abc").forEach { typed ->
                state.oneAdultText = typed
                state.submit()
                runCurrent()
                val shown = state.fieldErrors.getValue("oneAdult")
                assertEquals(RateRegistryText.BULK_PRICE_INVALID, shown)
                assertTrue(typed !in shown)
            }
            state.oneAdultText = ""
            state.submit()
            runCurrent()
            assertEquals(RateRegistryText.BULK_PRICE_REQUIRED, state.fieldErrors["oneAdult"])

            state.oneAdultText = "100"
            state.extraAdultText = "-5"
            state.setChildText(1, "x")
            state.submit()
            runCurrent()
            assertNotNull(state.fieldErrors["extraAdult"])
            assertNotNull(state.fieldErrors["child-1"])
            assertTrue(source.updates.isEmpty())

            state.extraAdultText = "1.000.000,00"
            state.setChildText(1, "")
            state.submit()
            runCurrent()
            assertEquals(
                BigDecimal("1000000.00"),
                source.updates
                    .single()
                    .values.extraAdult,
            )
        }

    @Test
    fun approvalRequiredRetriesWithTheSameBody() =
        runTest {
            val source = FakeRatePricingSource().apply { needsApproval = true }
            val coordinator = ApprovalCoordinator({ _, _ -> "tok" }, emptyFlow(), backgroundScope)
            val state = state(source, approve = coordinator::run)
            state.oneAdultText = "100"
            state.submit()
            runCurrent()
            assertNotNull(coordinator.dialog, "o diálogo de aprovação abre")
            coordinator.login = "gerente"
            coordinator.pin = "1234"
            coordinator.reason = "Alta"
            coordinator.confirm()
            runCurrent()

            assertEquals(listOf<String?>(null, "tok"), source.updates.map { it.token })
            assertEquals(source.updates[0].copy(token = null), source.updates[1].copy(token = null))
            assertEquals(1, changes)
            assertFalse(state.busy)
        }

    @Test
    fun cancellingApprovalSendsNothing() =
        runTest {
            val source = FakeRatePricingSource().apply { needsApproval = true }
            val coordinator = ApprovalCoordinator({ _, _ -> "tok" }, emptyFlow(), backgroundScope)
            val state = state(source, approve = coordinator::run)
            state.oneAdultText = "100"
            state.submit()
            runCurrent()
            coordinator.cancel()
            runCurrent()

            assertEquals(listOf<String?>(null), source.updates.map { it.token })
            assertEquals(0, changes)
            assertEquals("100", state.oneAdultText, "o formulário é mantido")
            assertNull(state.message)
            assertFalse(state.busy)
        }

    @Test
    fun doubleClickSendsOneRequest() =
        runTest {
            val source = FakeRatePricingSource()
            val state = state(source)
            state.oneAdultText = "100"
            state.submit()
            assertTrue(state.busy)
            state.submit()
            runCurrent()
            assertEquals(1, source.updates.size)
        }

    @Test
    fun bulkRemoveAsksConfirmationAndSendsTheSelection() =
        runTest {
            val source = FakeRatePricingSource().apply { derivedPlans = listOf(PLAN_2, PLAN_3) }
            val state = state(source)
            state.askRemove()
            assertTrue(state.removeAsked)
            runCurrent()
            assertTrue(source.removals.isEmpty(), "nada vai antes da confirmação")

            state.cancelRemove()
            state.confirmRemove()
            runCurrent()
            assertTrue(source.removals.isEmpty())

            state.askRemove()
            state.confirmRemove()
            state.confirmRemove()
            runCurrent()
            val call = source.removals.single()
            assertEquals(listOf(TYPE_A), call.selection.roomTypeIds)
            assertEquals(emptyList(), call.selection.weekdays)
            assertEquals(bulkResultText(2, 1, 4, 2), state.message)
            assertEquals(1, changes)
        }

    @Test
    fun serverRefusalShowsTheCatalogMessageAndKeepsTheForm() =
        runTest {
            val refused = ApiError.Network(IllegalStateException("x"))
            val source = FakeRatePricingSource().apply { updateFailure = refused }
            val state = state(source)
            state.oneAdultText = "100"
            state.submit()
            runCurrent()
            assertEquals(refused.userMessage, state.message)
            assertEquals("100", state.oneAdultText)
            assertEquals(0, changes)
            assertFalse(state.busy)
        }

    @Test
    fun withoutPricesManageNothingIsSent() =
        runTest {
            val source = FakeRatePricingSource()
            val state = state(source, permissions = setOf(RATES_PLANS_READ))
            assertFalse(state.canManage)
            state.oneAdultText = "100"
            state.submit()
            state.askRemove()
            state.confirmRemove()
            runCurrent()
            assertTrue(source.updates.isEmpty() && source.removals.isEmpty())
        }
}
