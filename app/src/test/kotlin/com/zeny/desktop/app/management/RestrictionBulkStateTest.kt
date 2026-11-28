package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.RatePeriod
import com.zeny.desktop.core.facade.RestrictionField
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RestrictionBulkStateTest {
    private val manage = setOf(RATES_PLANS_READ, RATES_RESTRICTIONS_MANAGE)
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
    ) = RestrictionBulkState(source, backgroundScope, permissions, PLAN_1, selection()) { changes++ }
        .also { runCurrent() }

    @Test
    fun setSendsOnlyDefinedFieldsAndClearOnlyRemovedOnes() =
        runTest {
            val source = FakeRatePricingSource()
            val state = state(source)
            state.setMode(RestrictionField.CLOSED, FieldMode.SET)
            state.setFlag(RestrictionField.CLOSED, false)
            state.setMode(RestrictionField.MIN_STAY, FieldMode.SET)
            state.setText(RestrictionField.MIN_STAY, "2")
            state.setMode(RestrictionField.MAX_ADVANCE_DAYS, FieldMode.CLEAR)
            state.submit()
            runCurrent()

            val (plan, selected, change) = source.restrictionUpdates.single()
            assertEquals(PLAN_1, plan)
            assertEquals(listOf(TYPE_A), selected.roomTypeIds)
            assertEquals(RatePeriod.Dates(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)), selected.period)
            assertEquals(false, change.set.closed)
            assertEquals(2, change.set.minStay)
            assertNull(change.set.maxStay, "manter não vai")
            assertEquals(setOf(RestrictionField.MAX_ADVANCE_DAYS), change.clear)
            assertEquals(RestrictionText.resultText(2, 1, 4), state.message)
            assertEquals(1, changes, "a grade é relida")
            assertFalse(state.busy)
        }

    @Test
    fun generalChoiceSendsEmptyTypesAndNoTypeMarkedIsRefused() =
        runTest {
            val source = FakeRatePricingSource()
            val state = state(source)
            state.setMode(RestrictionField.CLOSED, FieldMode.SET)
            state.selection.toggleRoomType(TYPE_A)
            state.submit()
            runCurrent()
            assertTrue(source.restrictionUpdates.isEmpty(), "nenhum tipo marcado é recusado")
            assertEquals(RateRegistryText.BULK_ROOM_TYPES_REQUIRED, state.selectionErrors[SELECTION_ROOM_TYPES])

            state.selection.chooseGeneral()
            assertTrue(state.selection.selectedRoomTypes.isEmpty())
            state.submit()
            runCurrent()
            assertEquals(
                emptyList(),
                source.restrictionUpdates
                    .single()
                    .second.roomTypeIds,
            )
            assertTrue(state.selectionErrors.isEmpty())

            state.selection.toggleRoomType(TYPE_B)
            assertFalse(state.selection.general, "marcar um tipo tira o Geral do plano")
        }

    @Test
    fun invalidValuesAreRefusedWithoutNetwork() =
        runTest {
            val source = FakeRatePricingSource()
            val state = state(source)

            state.submit()
            assertEquals(RestrictionText.NOTHING_TO_CHANGE, state.message, "nada a mudar")

            fun refuses(
                field: RestrictionField,
                text: String,
            ) {
                state.setMode(field, FieldMode.SET)
                state.setText(field, text)
                state.submit()
                assertEquals(RestrictionText.invalidNumber(field), state.fieldErrors[field.name], "$field $text")
                assertFalse(text in state.fieldErrors.getValue(field.name), "sem o valor digitado")
                state.setMode(field, FieldMode.KEEP)
            }
            refuses(RestrictionField.MIN_STAY, "0")
            refuses(RestrictionField.MAX_STAY, "366")
            refuses(RestrictionField.MIN_ADVANCE_DAYS, "-1")
            refuses(RestrictionField.MAX_ADVANCE_DAYS, "731")
            refuses(RestrictionField.MIN_STAY, "abc")

            state.setMode(RestrictionField.MIN_STAY, FieldMode.SET)
            state.setText(RestrictionField.MIN_STAY, "5")
            state.setMode(RestrictionField.MAX_STAY, FieldMode.SET)
            state.setText(RestrictionField.MAX_STAY, "3")
            state.submit()
            assertEquals(RestrictionText.RANGE_INVALID, state.fieldErrors[RestrictionField.MAX_STAY.name])
            runCurrent()
            assertTrue(source.restrictionUpdates.isEmpty())
        }

    @Test
    fun aFieldHasOneModeSoItCannotBeSetAndClearedAtOnce() =
        runTest {
            val state = state(FakeRatePricingSource())
            state.setMode(RestrictionField.CLOSED, FieldMode.SET)
            state.setMode(RestrictionField.CLOSED, FieldMode.CLEAR)
            assertEquals(FieldMode.CLEAR, state.modeOf(RestrictionField.CLOSED))
        }

    @Test
    fun doubleClickSendsOneRequest() =
        runTest {
            val source = FakeRatePricingSource()
            val state = state(source)
            state.setMode(RestrictionField.CLOSED, FieldMode.SET)
            state.submit()
            state.submit()
            runCurrent()
            assertEquals(1, source.restrictionUpdates.size)
        }

    @Test
    fun serverRefusalShowsTheCatalogMessageAndKeepsTheForm() =
        runTest {
            val refused = ApiError.Network(IllegalStateException("x"))
            val source = FakeRatePricingSource().apply { restrictionUpdateFailure = refused }
            val state = state(source)
            state.setMode(RestrictionField.MIN_STAY, FieldMode.SET)
            state.setText(RestrictionField.MIN_STAY, "2")
            state.submit()
            runCurrent()
            assertEquals(refused.userMessage, state.message)
            assertEquals("2", state.textOf(RestrictionField.MIN_STAY))
            assertEquals(FieldMode.SET, state.modeOf(RestrictionField.MIN_STAY))
            assertEquals(0, changes)
            assertFalse(state.busy)
        }

    @Test
    fun withoutRestrictionsManageNothingIsSent() =
        runTest {
            val source = FakeRatePricingSource()
            val state = state(source, permissions = setOf(RATES_PLANS_READ))
            state.setMode(RestrictionField.CLOSED, FieldMode.SET)
            state.submit()
            runCurrent()
            assertTrue(source.restrictionUpdates.isEmpty())
        }
}
