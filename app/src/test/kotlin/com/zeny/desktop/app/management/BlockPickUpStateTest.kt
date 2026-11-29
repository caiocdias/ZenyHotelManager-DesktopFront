package com.zeny.desktop.app.management

import com.zeny.desktop.app.reservations.BookingText
import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BlockPickUpStateTest {
    private val permissions = setOf(RESERVATIONS_BLOCKS_READ, RESERVATIONS_BLOCKS_MANAGE, RESERVATIONS_BLOCKS_PICKUP)

    private fun source() =
        FakeGroupsSource().apply {
            blocks =
                listOf(
                    roomBlockResponse(
                        BLOCK_1,
                        allocations = listOf("2026-12-10", "2026-12-11", "2026-12-12").map { allocationResponse(it) },
                    ),
                    roomBlockResponse(
                        BLOCK_2,
                        "Feira",
                        "ACTIVE",
                        "GRP-0002",
                        guestId = null,
                        companyId = BLOCK_COMPANY,
                        allocations = listOf("2026-12-10", "2026-12-11").map { allocationResponse(it) },
                    ),
                )
        }

    private fun TestScope.blocks(source: FakeGroupsSource) =
        RoomBlocksState(source, backgroundScope, permissions, initialFilter = BlockFilter.ALL) {}.also { runCurrent() }

    private fun TestScope.single(
        source: FakeGroupsSource,
        id: String = BLOCK_1,
    ): BlockPickUpState {
        val blocks = blocks(source)
        blocks.openDetail(id)
        runCurrent()
        blocks.startPickUp()
        return checkNotNull(blocks.pickUp)
    }

    private fun BlockPickUpState.fill(row: Int = 0) {
        rows[row].apply {
            typeId = TYPE_1
            arrivalText = "10/12/2026"
            departureText = "12/12/2026"
            adultsText = "2"
        }
    }

    @Test
    fun departureNotAfterArrivalIsRefusedWithoutNetwork() =
        runTest {
            val source = source()
            val state = single(source)
            state.fill()
            state.rows[0].departureText = "10/12/2026"
            state.submit()
            runCurrent()
            assertEquals(GroupsText.DEPARTURE_AFTER_ARRIVAL, state.errors["row.0.departure"])
            assertTrue(source.pickedUp.isEmpty())
        }

    @Test
    fun datesOutsideTheBlockAreRefusedWithoutNetwork() =
        runTest {
            val source = source()
            val state = single(source)
            state.fill()
            state.rows[0].departureText = "14/12/2026"
            state.submit()
            runCurrent()
            assertEquals(GroupsText.DATES_OUTSIDE_BLOCK, state.errors["row.0.arrival"])
            state.rows[0].apply {
                arrivalText = "09/12/2026"
                departureText = "11/12/2026"
            }
            state.submit()
            runCurrent()
            assertEquals(GroupsText.DATES_OUTSIDE_BLOCK, state.errors["row.0.arrival"])
            assertTrue(source.pickedUp.isEmpty())
        }

    @Test
    fun onlyTheRoomTypesOfTheBlockAreOffered() =
        runTest {
            val state = single(source())
            assertEquals(listOf(TYPE_1), state.roomTypes.map { it.id.toString() })
        }

    @Test
    fun missingFieldsAreRefusedWithoutNetwork() =
        runTest {
            val source = source()
            val state = single(source)
            state.rows[0].apply {
                adultsText = "0"
                childAgesText = "4, x"
                specialRequests = "a".repeat(1001)
            }
            state.submit()
            runCurrent()
            assertEquals(
                setOf(
                    "row.0.roomTypeId",
                    "row.0.arrival",
                    "row.0.departure",
                    "row.0.adults",
                    "row.0.childAges",
                    "row.0.specialRequests",
                ),
                state.errors.keys,
            )
            assertTrue(source.pickedUp.isEmpty())
        }

    @Test
    fun companyBlockRequiresHolder() =
        runTest {
            val source = source()
            val state = single(source, BLOCK_2)
            state.fill()
            state.rows[0].departureText = "11/12/2026"
            state.submit()
            runCurrent()
            assertEquals(GroupsText.HOLDER_REQUIRED_FOR_COMPANY, state.errors["holder"])
            assertTrue(source.pickedUp.isEmpty())
            state.chooseHolder(BLOCK_GUEST, "Ana")
            state.submit()
            runCurrent()
            assertEquals(
                BLOCK_GUEST,
                source.pickedUp
                    .single()
                    .second.holderGuestId,
            )
        }

    @Test
    fun guestBlockSendsNoHolderByDefault() =
        runTest {
            val source = source()
            val state = single(source)
            state.fill()
            state.submit()
            runCurrent()
            val sent = source.pickedUp.single()
            assertEquals(BLOCK_1, sent.first)
            assertNull(sent.second.holderGuestId)
            assertEquals("FRONT_DESK", sent.second.origin)
        }

    @Test
    fun moreThanThirtyRowsIsRefused() =
        runTest {
            val blocks = blocks(source())
            blocks.openDetail(BLOCK_1)
            runCurrent()
            blocks.startRoomingList()
            val state = checkNotNull(blocks.pickUp)
            repeat(40) { state.addRow() }
            assertEquals(30, state.rows.size)
            assertEquals(GroupsText.ROWS_MAX, state.notice)
            state.removeRow(0)
            assertEquals(29, state.rows.size)
        }

    @Test
    fun singlePickUpHasOneRowOnly() =
        runTest {
            val state = single(source())
            state.addRow()
            assertEquals(1, state.rows.size)
            state.removeRow(0)
            assertEquals(1, state.rows.size)
        }

    @Test
    fun guestChosenGoesAsPrimary() =
        runTest {
            val source = source()
            val state = single(source)
            state.fill()
            state.chooseGuest(0, BLOCK_GUEST, "Ana")
            state.rows[0].specialRequests = "Andar alto"
            state.rows[0].childAgesText = "4, 9"
            state.submit()
            runCurrent()
            val stay =
                source.pickedUp
                    .single()
                    .second.reservation
            assertEquals(BLOCK_GUEST, stay.guestId)
            assertEquals(listOf(4, 9), stay.childAges)
            assertEquals("Andar alto", stay.specialRequests)
            assertEquals(2, stay.adults)
            assertEquals(LocalDate.of(2026, 12, 10), stay.arrival)
            assertEquals(LocalDate.of(2026, 12, 12), stay.departure)
        }

    @Test
    fun noGuestSendsEmptyGuests() =
        runTest {
            val source = source()
            val state = single(source)
            state.fill()
            state.submit()
            runCurrent()
            val stay =
                source.pickedUp
                    .single()
                    .second.reservation
            assertNull(stay.guestId)
            assertNull(stay.specialRequests)
            assertEquals(emptyList(), stay.childAges)
        }

    @Test
    fun successShowsTheBookingCodeAndRereadsTheBlock() =
        runTest {
            val source = source()
            val blocks = blocks(source)
            blocks.openDetail(BLOCK_1)
            runCurrent()
            assertEquals(0, blocks.detail?.pickedUp)
            blocks.startPickUp()
            val state = checkNotNull(blocks.pickUp)
            state.fill()
            state.submit()
            runCurrent()
            assertEquals("B-77", state.bookingCode)
            assertFalse(state.busy)
            assertEquals(2, source.detailReads.size)
            assertEquals(2, blocks.detail?.pickedUp)
            blocks.closePickUp()
            assertNull(blocks.pickUp)
        }

    @Test
    fun doubleClickConvertsOnce() =
        runTest {
            val source = source().apply { gate = CompletableDeferred() }
            val state = single(source)
            state.fill()
            state.submit()
            state.submit()
            runCurrent()
            assertEquals(1, source.pickedUp.size)
            assertTrue(state.busy)
            source.gate?.complete(Unit)
            runCurrent()
            state.submit()
            runCurrent()
            assertEquals(1, source.pickedUp.size)
            assertEquals("B-77", state.bookingCode)
        }

    @Test
    fun unknownResultRetryReusesTheKey() =
        runTest {
            val source = source()
            val state = single(source)
            state.fill()
            source.failWith = ApiError.Network(java.io.IOException("caiu"))
            state.submit()
            runCurrent()
            assertEquals(GroupsText.PICK_UP_UNCONFIRMED, state.notice)
            assertNull(state.bookingCode)
            state.submit()
            runCurrent()
            assertEquals(2, source.pickedUp.size)
            assertEquals(source.pickedUp[0].third, source.pickedUp[1].third)
            assertEquals("B-77", state.bookingCode)
            assertNull(state.notice)
        }

    @Test
    fun inputIsLockedAfterAnUnknownResultAndTheRetryKeepsTheKey() =
        runTest {
            val source = source()
            val state = single(source)
            state.fill()
            source.failWith = ApiError.Network(java.io.IOException("caiu"))
            state.submit()
            runCurrent()
            assertTrue(state.unconfirmed)
            assertFalse(state.editable)
            state.rows[0].adultsText = "3"
            state.addRow()
            state.chooseOrigin(BookingText.ORIGINS.last())
            assertEquals("2", state.rows[0].adultsText)
            state.submit()
            runCurrent()
            assertEquals(source.pickedUp[0].third, source.pickedUp[1].third)
            assertEquals(source.pickedUp[0].second, source.pickedUp[1].second)
            assertFalse(state.unconfirmed)
        }

    @Test
    fun storedServerFailureLeavesOnlyClose() =
        runTest {
            val source = source()
            val state = single(source)
            state.fill()
            source.failWith = ApiError.Problem(500, "INTERNAL_ERROR", null, emptyList())
            state.submit()
            runCurrent()
            assertTrue(state.closeOnly)
            state.submit()
            runCurrent()
            assertEquals(1, source.pickedUp.size)
            assertNull(state.bookingCode)
        }

    @Test
    fun keyInUseThenRetrySucceedsWithTheSameKey() =
        runTest {
            val source = source()
            val state = single(source)
            state.fill()
            source.failWith = ApiError.Problem(409, "IDEMPOTENCY_KEY_IN_USE", null, emptyList())
            state.submit()
            runCurrent()
            state.submit()
            runCurrent()
            assertNotNull(state.bookingCode)
            assertNull(state.notice)
            assertEquals(source.pickedUp[0].third, source.pickedUp[1].third)
        }

    @Test
    fun serverRefusalsKeepTheDialogOpen() =
        runTest {
            listOf(
                409 to "ROOM_BLOCK_RELEASED",
                422 to "ROOM_BLOCK_CUTOFF_PASSED",
                422 to "ROOM_BLOCK_DATES_NOT_COVERED",
                409 to "ROOM_BLOCK_UNAVAILABLE",
                400 to "STAY_INVALID",
            ).forEach { (status, code) ->
                val source = source()
                val state = single(source)
                state.fill()
                val problem = ApiError.Problem(status, code, null, emptyList())
                source.failWith = problem
                state.submit()
                runCurrent()
                assertEquals(problem.userMessage, state.notice, code)
                assertNull(state.bookingCode, code)
                assertFalse(state.busy, code)
                state.submit()
                runCurrent()
                assertNotEquals(source.pickedUp[0].third, source.pickedUp[1].third, code)
            }
        }

    @Test
    fun roomingListSendsEveryRowInOneRequestAndShowsTheCode() =
        runTest {
            val source = source()
            val blocks = blocks(source)
            blocks.openDetail(BLOCK_1)
            runCurrent()
            blocks.startRoomingList()
            val state = checkNotNull(blocks.pickUp)
            state.addRow()
            state.fill(0)
            state.fill(1)
            state.rows[1].adultsText = "1"
            state.chooseGuest(1, BLOCK_GUEST, "Ana")
            state.chooseOrigin("PHONE")
            state.submit()
            runCurrent()
            val sent = source.roomingLists.single().second
            assertEquals("PHONE", sent.origin)
            assertEquals(listOf(2, 1), sent.reservations.map { it.adults })
            assertEquals(listOf(null, BLOCK_GUEST), sent.reservations.map { it.guestId })
            assertTrue(source.pickedUp.isEmpty())
            assertEquals("B-77", state.bookingCode)
            assertEquals(4, blocks.detail?.pickedUp)
        }

    @Test
    fun oneInvalidRowRefusesTheWholeListWithoutNetwork() =
        runTest {
            val source = source()
            val blocks = blocks(source)
            blocks.openDetail(BLOCK_1)
            runCurrent()
            blocks.startRoomingList()
            val state = checkNotNull(blocks.pickUp)
            state.addRow()
            state.fill(0)
            state.fill(1)
            state.rows[1].adultsText = "0"
            state.submit()
            runCurrent()
            assertEquals(setOf("row.1.adults"), state.errors.keys)
            assertTrue(source.roomingLists.isEmpty())
        }
}
