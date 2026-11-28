package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.CancellationPenaltyType
import com.zeny.desktop.core.facade.RatePeriod
import com.zeny.desktop.core.facade.RestrictionField
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ataques do testador: valor monetário digitado, seleção e escrita em massa (M7 E03). */
@OptIn(ExperimentalCoroutinesApi::class)
class RatePricingAtaqueTest {
    private val pricesManage = setOf(RATES_PLANS_READ, RATES_PRICES_MANAGE)
    private val restrictionsManage = setOf(RATES_PLANS_READ, RATES_RESTRICTIONS_MANAGE)

    private fun selection(
        from: String = "01/12/2026",
        to: String = "31/12/2026",
    ) = RateSelectionState(
        listOf(roomTypeResponse(TYPE_A, "Standard"), roomTypeResponse(TYPE_B, "Luxo")),
        listOf(seasonResponse()),
    ).apply {
        toggleRoomType(TYPE_A)
        fromText = from
        toText = to
    }

    private fun TestScope.prices(
        source: FakeRatePricingSource,
        sel: RateSelectionState = selection(),
    ) = PriceBulkState(source, backgroundScope, pricesManage, PLAN_1, sel, { it.run(null) }) {}.also { runCurrent() }

    private fun TestScope.restrictions(
        source: FakeRatePricingSource,
        sel: RateSelectionState = selection(),
    ) = RestrictionBulkState(source, backgroundScope, restrictionsManage, PLAN_1, sel) {}.also { runCurrent() }

    @Test
    fun moneyTypedInOddFormatsIsNeverSentAsAnotherValue() =
        runTest {
            // Cada entrada: o valor exato aceitável, ou null quando deve ser recusada.
            val cases =
                mapOf(
                    "0" to BigDecimal("0.00"),
                    "0,00" to BigDecimal("0.00"),
                    "1,5" to BigDecimal("1.50"),
                    "1.234,56" to BigDecimal("1234.56"),
                    "1.000.000,00" to BigDecimal("1000000.00"),
                    "1000000" to BigDecimal("1000000.00"),
                    "−5,00" to null,
                    "-5,00" to null,
                    "1.000.000,01" to null,
                    "12,345" to null,
                    "1,234.50" to null,
                    "1e3" to null,
                    "1,2,3" to null,
                    "NaN" to null,
                    "99999999999999999999999999" to null,
                )
            cases.forEach { (typed, expected) ->
                val source = FakeRatePricingSource()
                val state = prices(source)
                state.oneAdultText = typed
                state.submit()
                runCurrent()
                val sent =
                    source.updates
                        .singleOrNull()
                        ?.values
                        ?.oneAdult
                if (expected == null) {
                    assertNull(sent, "'$typed' deveria ser recusado e foi enviado como $sent")
                    assertTrue(state.fieldErrors.containsKey("oneAdult"), "'$typed' sem erro no campo")
                } else {
                    assertEquals(expected, sent, "'$typed' não foi enviado como o valor exato")
                }
            }
        }

    @Test
    fun spacesAroundOrInsideTheMoneyNeverChangeTheAmount() =
        runTest {
            listOf(" 100,00 " to "100.00", "1 234,50" to "1234.50", "1 234,50" to "1234.50").forEach { (typed, exact) ->
                val source = FakeRatePricingSource()
                val state = prices(source)
                state.oneAdultText = typed
                state.submit()
                runCurrent()
                val sent =
                    source.updates
                        .singleOrNull()
                        ?.values
                        ?.oneAdult
                if (sent != null) assertEquals(BigDecimal(exact), sent, "'$typed'")
            }
        }

    @Test
    fun periodOf366DaysIsAcceptedAnd367IsRefusedWithoutNetwork() =
        runTest {
            val ok = FakeRatePricingSource()
            val s1 = prices(ok, selection("01/01/2028", "31/12/2028"))
            s1.oneAdultText = "100"
            s1.submit()
            runCurrent()
            assertEquals(1, ok.updates.size, "366 dias é aceito")

            val bad = FakeRatePricingSource()
            val s2 = prices(bad, selection("01/01/2028", "01/01/2029"))
            s2.oneAdultText = "100"
            s2.submit()
            runCurrent()
            assertTrue(bad.updates.isEmpty(), "367 dias não vai à rede")
            assertTrue(s2.selectionErrors.isNotEmpty())
        }

    @Test
    fun seasonModeIgnoresGarbageInTheDateFieldsAndSendsNoDates() =
        runTest {
            val source = FakeRatePricingSource()
            val sel = selection(from = "lixo", to = "31/02/2026")
            sel.mode = PeriodMode.SEASON
            sel.seasonId = seasonResponse().id.toString()
            val state = prices(source, sel)
            state.oneAdultText = "100"
            state.submit()
            runCurrent()
            val call = source.updates.single()
            assertTrue(call.selection.period is RatePeriod.Season)
        }

    @Test
    fun removeNeverSendsBeforeConfirmationAndDoubleConfirmSendsOnce() =
        runTest {
            val source = FakeRatePricingSource()
            val state = prices(source)
            state.askRemove()
            runCurrent()
            assertTrue(source.removals.isEmpty())
            state.cancelRemove()
            state.confirmRemove()
            runCurrent()
            assertTrue(source.removals.isEmpty(), "confirmar depois de cancelar não envia")
            state.askRemove()
            state.confirmRemove()
            state.confirmRemove()
            runCurrent()
            assertEquals(1, source.removals.size, "duplo confirmar manda uma requisição")
        }

    @Test
    fun editingTheSelectionAfterAskingToRemoveDoesNotChangeWhatIsRemoved() =
        runTest {
            val source = FakeRatePricingSource()
            val sel = selection()
            val state = prices(source, sel)
            state.askRemove()
            sel.toggleRoomType(TYPE_B)
            sel.toText = "01/12/2027"
            state.confirmRemove()
            runCurrent()
            val removed = source.removals.single().selection
            assertEquals(listOf(TYPE_A), removed.roomTypeIds, "o confirmado é o que foi mostrado")
            assertEquals(RatePeriod.Dates(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)), removed.period)
        }

    @Test
    fun restrictionNumbersAcceptBoundariesAndRefuseSignsAndDecimals() =
        runTest {
            val source = FakeRatePricingSource()
            val state = restrictions(source)
            state.setMode(RestrictionField.MIN_STAY, FieldMode.SET)
            listOf("0", "366", "-1", "+2", "1,5", "1.5", "−1", "").forEach { typed ->
                state.setText(RestrictionField.MIN_STAY, typed)
                state.submit()
                runCurrent()
                assertTrue(source.restrictionUpdates.isEmpty(), "'$typed' deveria ser recusado")
            }
            state.setText(RestrictionField.MIN_STAY, "365")
            state.submit()
            runCurrent()
            assertEquals(
                365,
                source.restrictionUpdates
                    .single()
                    .third.set.minStay,
            )
        }

    @Test
    fun noRoomTypeAndNotGeneralIsRefusedForRestrictions() =
        runTest {
            val source = FakeRatePricingSource()
            val sel = selection()
            sel.toggleRoomType(TYPE_A)
            val state = restrictions(source, sel)
            state.setMode(RestrictionField.CLOSED, FieldMode.SET)
            state.submit()
            runCurrent()
            assertTrue(source.restrictionUpdates.isEmpty(), "nenhum tipo não vira Geral do plano")
        }

    @Test
    fun cancellationPercentAcceptsFourDecimalsAndRefusesFiveAndUnicodeMinus() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = CancellationPoliciesState(source, backgroundScope, setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE))
            runCurrent()
            state.startCreate()
            state.name = "P"
            state.deadlineHours = "1"
            state.choosePenaltyType(CancellationPenaltyType.PERCENT_OF_STAY)
            state.penaltyPercent = "0,00001"
            state.save()
            runCurrent()
            assertTrue(source.cancellationCreates.isEmpty(), "5 casas é recusado")
            state.penaltyPercent = "−5"
            state.save()
            runCurrent()
            assertTrue(source.cancellationCreates.isEmpty(), "U+2212 é recusado")
            state.penaltyPercent = "0,0001"
            state.save()
            runCurrent()
            assertEquals(BigDecimal("0.0001"), source.cancellationCreates.single().penaltyPercent)
        }
}
