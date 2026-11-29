package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class InventoryStateTest {
    private val manage = setOf(RESERVATIONS_AVAILABILITY_READ, RESERVATIONS_INVENTORY_MANAGE)

    private fun TestScope.state(
        source: FakeGroupsSource,
        permissions: Set<String> = manage,
    ) = InventoryState(source, backgroundScope, permissions) { LocalDate.of(2026, 12, 1) }.also { runCurrent() }

    private fun InventoryState.query(
        type: String = TYPE_1,
        from: String = "01/12/2026",
        to: String = "03/12/2026",
    ) {
        chooseRoomType(type)
        fromText = from
        toText = to
        search()
    }

    private fun source() =
        FakeGroupsSource().apply {
            days =
                listOf(
                    inventoryDay("2026-12-01", sold = 4, blocked = 1, outOfOrder = 1),
                    inventoryDay("2026-12-02", sold = 12, limit = 3),
                    inventoryDay("2026-12-03", sold = 12),
                )
        }

    @Test
    fun showsCountersPerDateAndFlagsOversold() =
        runTest {
            val source = source()
            val state = state(source)
            assertEquals(listOf(TYPE_1, TYPE_2), state.roomTypes.map { it.id.toString() })
            state.query()
            runCurrent()
            assertEquals(
                Triple(TYPE_1, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3)),
                source.inventoryReads.single(),
            )
            val rows = state.rows
            assertEquals(
                listOf(
                    LocalDate.of(2026, 12, 1),
                    LocalDate.of(2026, 12, 2),
                    LocalDate.of(2026, 12, 3),
                ),
                rows.map {
                    it.date
                },
            )
            val first = rows.first()
            assertEquals(
                listOf(10, 4, 1, 1, 0, 4),
                listOf(first.total, first.sold, first.blocked, first.outOfOrder, first.limit, first.available),
            )
            assertEquals(listOf(false, false, true), rows.map { it.oversold })
            assertEquals(-2, rows.last().available)
        }

    @Test
    fun limitOutsideZeroToFiftyIsRefusedWithoutNetwork() =
        runTest {
            val source = source()
            val state = state(source)
            state.toggleLimitType(TYPE_1)
            state.limitFromText = "01/12/2026"
            state.limitToText = "02/12/2026"
            for (typed in listOf("51", "-1", "", "x", "1,5")) {
                state.limitText = typed
                state.submitLimit()
                runCurrent()
                assertEquals(GroupsText.LIMIT_INVALID, state.limitErrors["limit"], typed)
            }
            assertTrue(source.limits.isEmpty())
            state.limitText = "50"
            state.submitLimit()
            runCurrent()
            assertEquals(50, source.limits.single().limit)
        }

    @Test
    fun noRoomTypeChosenIsRefusedWithoutNetwork() =
        runTest {
            val source = source()
            val state = state(source)
            state.query(type = "", from = "01/12/2026", to = "02/12/2026")
            runCurrent()
            assertEquals(GroupsText.ROOM_TYPE_REQUIRED, state.errors["roomTypeId"])
            state.limitFromText = "01/12/2026"
            state.limitToText = "02/12/2026"
            state.limitText = "2"
            state.submitLimit()
            runCurrent()
            assertEquals(GroupsText.ROOM_TYPES_REQUIRED, state.limitErrors["roomTypeIds"])
            assertTrue(source.inventoryReads.isEmpty() && source.limits.isEmpty())
        }

    @Test
    fun endBeforeStartIsRefusedWithoutNetwork() =
        runTest {
            val source = source()
            val state = state(source)
            state.query(from = "05/12/2026", to = "01/12/2026")
            runCurrent()
            assertEquals(GroupsText.PERIOD_ORDER, state.errors["to"])
            state.toggleLimitType(TYPE_1)
            state.limitFromText = "05/12/2026"
            state.limitToText = "01/12/2026"
            state.limitText = "2"
            state.submitLimit()
            state.recountFromText = "05/12/2026"
            state.recountToText = "01/12/2026"
            state.recount()
            runCurrent()
            assertEquals(GroupsText.PERIOD_ORDER, state.limitErrors["to"])
            assertEquals(GroupsText.PERIOD_ORDER, state.recountErrors["to"])
            assertTrue(source.inventoryReads.isEmpty() && source.limits.isEmpty() && source.recounts.isEmpty())
        }

    @Test
    fun limitChangeRereadsTheShownInventory() =
        runTest {
            val source = source()
            val state = state(source)
            state.query()
            runCurrent()
            assertEquals(3, state.rows[1].limit)
            state.toggleLimitType(TYPE_1)
            state.toggleLimitType(TYPE_2)
            state.limitFromText = "01/12/2026"
            state.limitToText = "03/12/2026"
            state.limitText = "5"
            state.toggleLimitDay(DayOfWeek.WEDNESDAY)
            state.submitLimit()
            runCurrent()
            val sent = source.limits.single()
            assertEquals(listOf(TYPE_1, TYPE_2), sent.roomTypeIds)
            assertEquals(setOf(DayOfWeek.WEDNESDAY), sent.weekdays)
            assertEquals(2, source.inventoryReads.size, "a grade do tipo consultado foi relida")
            assertEquals(5, state.rows[1].limit)
            assertEquals(GroupsText.limitResult(3, 2), state.message)
            state.chooseAllLimitDays()
            state.submitLimit()
            runCurrent()
            assertEquals(emptySet(), source.limits.last().weekdays, "todos os dias vai como conjunto vazio")
        }

    @Test
    fun limitWithNoDayMarkedAndNotAllDaysIsRefusedWithoutNetwork() =
        runTest {
            val source = source()
            val state = state(source)
            state.toggleLimitType(TYPE_1)
            state.limitFromText = "01/12/2026"
            state.limitToText = "03/12/2026"
            state.limitText = "5"
            state.toggleLimitDay(DayOfWeek.MONDAY)
            state.toggleLimitDay(DayOfWeek.MONDAY)
            state.submitLimit()
            runCurrent()
            assertEquals(GroupsText.WEEKDAYS_REQUIRED, state.limitErrors["weekdays"])
            assertTrue(source.limits.isEmpty())
        }

    @Test
    fun periodInPastAndOutOfHorizonShowInPortuguese() =
        runTest {
            for (code in listOf("INVENTORY_PERIOD_IN_PAST", "INVENTORY_DATE_OUT_OF_HORIZON")) {
                val source = source().apply { failWith = ApiError.Problem(422, code, null, emptyList()) }
                val state = state(source)
                state.toggleLimitType(TYPE_1)
                state.limitFromText = "01/12/2026"
                state.limitToText = "03/12/2026"
                state.limitText = "5"
                state.submitLimit()
                runCurrent()
                val shown = state.message
                assertTrue(!shown.isNullOrBlank() && code !in shown && shown.any { it.isLetter() }, "$code: $shown")
                assertFalse(state.busy)
            }
        }

    @Test
    fun recountShowsTheResultAndRereads() =
        runTest {
            val source = source()
            val state = state(source)
            state.query()
            runCurrent()
            state.recountFromText = "01/12/2026"
            state.recountToText = "31/12/2026"
            state.recount()
            runCurrent()
            assertEquals(LocalDate.of(2026, 12, 1) to LocalDate.of(2026, 12, 31), source.recounts.single())
            assertEquals(GroupsText.recountResult(4, "2026-12-01", "2026-12-31", 2), state.message)
            assertEquals(2, source.inventoryReads.size)
            state.recountFromText = ""
            state.recountToText = ""
            state.recount()
            runCurrent()
            assertEquals(GroupsText.INVALID_DATE, state.recountErrors["from"])
            assertEquals(GroupsText.INVALID_DATE, state.recountErrors["to"])
            assertEquals(1, source.recounts.size, "as duas datas são obrigatórias")
        }

    @Test
    fun recountPeriodStartsAtTheOperationalDateAndThirtyDaysLater() =
        runTest {
            val source = source().apply { operational = LocalDate.of(2026, 12, 5) }
            val state = state(source)
            assertEquals("05/12/2026", state.recountFromText)
            assertEquals("04/01/2027", state.recountToText)
            state.recount()
            runCurrent()
            assertEquals(LocalDate.of(2026, 12, 5) to LocalDate.of(2027, 1, 4), source.recounts.single())
        }

    @Test
    fun doubleClickSendsOneRequest() =
        runTest {
            val source = source().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.toggleLimitType(TYPE_1)
            state.limitFromText = "01/12/2026"
            state.limitToText = "03/12/2026"
            state.limitText = "5"
            state.submitLimit()
            state.submitLimit()
            state.recount()
            runCurrent()
            assertEquals(1, source.limits.size)
            assertTrue(source.recounts.isEmpty(), "uma escrita por vez")
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.limits.size)
            assertFalse(state.busy)
        }

    @Test
    fun withoutManageOnlyReads() =
        runTest {
            val source = source()
            val state = state(source, setOf(RESERVATIONS_AVAILABILITY_READ))
            assertFalse(state.canManage)
            state.query()
            runCurrent()
            assertEquals(3, state.rows.size)
            state.toggleLimitType(TYPE_1)
            state.limitFromText = "01/12/2026"
            state.limitToText = "03/12/2026"
            state.limitText = "5"
            state.submitLimit()
            state.recount()
            runCurrent()
            assertTrue(source.limits.isEmpty() && source.recounts.isEmpty())
        }

    @Test
    fun forbiddenBecomesANoticeNotACrash() =
        runTest {
            val source = source().apply { failWith = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList()) }
            val state = state(source)
            state.query()
            runCurrent()
            assertEquals(ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList()).userMessage, state.message)
            assertTrue(state.rows.isEmpty())
            assertNull(state.errors["roomTypeId"])
        }
}
