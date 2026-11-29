package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.RoomBlockResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ataques de concorrência do M7 E04: `If-Match` do bloqueio e `Idempotency-Key` por intenção. */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupsConcurrencyAtaqueTest {
    private val operational = LocalDate.of(2026, 12, 1)
    private val plans = listOf(ratePlanResponse(BLOCK_PLAN, roomTypeIds = listOf(TYPE_1)))
    private val network = ApiError.Network(java.io.IOException("caiu"))

    private fun TestScope.form(
        source: FakeGroupsSource,
        editing: RegistryVersion<RoomBlockResponse>? = null,
    ) = RoomBlockFormState(source, backgroundScope, plans, source.types, operational, editing)

    private fun RoomBlockFormState.fillValid() {
        name = "Casamento"
        chooseGuest(BLOCK_GUEST, "Ana")
        choosePlan(BLOCK_PLAN)
        cutoffText = "20/12/2026"
        lines.first().apply {
            typeId = TYPE_1
            fromText = "10/12/2026"
            toText = "12/12/2026"
            quantityText = "5"
            rateText = "250,00"
        }
    }

    private fun editable(): Pair<FakeGroupsSource, RoomBlockResponse> {
        val old = roomBlockResponse(allocations = listOf(allocationResponse("2026-12-02")))
        return FakeGroupsSource().apply { blocks = listOf(old) } to old
    }

    @Test
    fun editNeverReusesTheOldEtagAfterTwoConsecutive412() =
        runTest {
            val (source, old) = editable()
            val form = form(source, RegistryVersion(old, "\"1\""))
            source.failWith = ApiError.PreconditionFailed(null)
            form.submit()
            runCurrent()
            source.blocks = listOf(old.copy(version = 2))
            source.failWith = ApiError.PreconditionFailed(null)
            form.submit()
            runCurrent()
            source.blocks = listOf(old.copy(version = 3))
            form.submit()
            runCurrent()
            assertEquals(listOf("\"1\"", "\"1\"", "\"2\""), source.changed.map { it.third })
            assertNotNull(form.done)
        }

    @Test
    fun editDoubleClickSendsOneRequest() =
        runTest {
            val (source, old) = editable()
            source.gate = CompletableDeferred()
            val form = form(source, RegistryVersion(old, "\"1\""))
            form.submit()
            form.submit()
            runCurrent()
            assertEquals(1, source.changed.size)
            source.gate?.complete(Unit)
            runCurrent()
            form.submit()
            runCurrent()
            assertEquals(1, source.changed.size)
        }

    @Test
    fun editNetworkFailureRetryKeepsTheEtagWithoutRereading() =
        runTest {
            val (source, old) = editable()
            val form = form(source, RegistryVersion(old, "\"1\""))
            source.failWith = network
            form.submit()
            runCurrent()
            assertEquals(GroupsText.UNCONFIRMED, form.notice)
            assertTrue(source.detailReads.isEmpty())
            form.submit()
            runCurrent()
            assertEquals(listOf("\"1\"", "\"1\""), source.changed.map { it.third })
        }

    @Test
    fun editSuccessUpdatesTheEtagSoNothingOldIsReusable() =
        runTest {
            val (source, old) = editable()
            val form = form(source, RegistryVersion(old, "\"1\""))
            form.submit()
            runCurrent()
            assertNotNull(form.done)
            assertEquals(1, source.changed.size)
        }

    @Test
    fun createUnknownThenNewIntentionAfterDefinitiveRefusalThenUnknownAgainKeepsTheNewKey() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            source.failWith = network
            form.submit()
            runCurrent()
            source.failWith = ApiError.Problem(422, "RATE_PLAN_INACTIVE", null, emptyList())
            form.submit()
            runCurrent()
            source.failWith = network
            form.submit()
            runCurrent()
            form.submit()
            runCurrent()
            val keys = source.created.map { it.second }
            assertEquals(keys[0], keys[1])
            assertNotEquals(keys[1], keys[2])
            assertEquals(keys[2], keys[3])
        }

    @Test
    fun createReplayedKeyInUseIsRetriedWithTheSameKey() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            source.failWith = ApiError.Problem(409, "IDEMPOTENCY_KEY_IN_USE", null, emptyList())
            form.submit()
            runCurrent()
            form.submit()
            runCurrent()
            assertEquals(source.created[0].second, source.created[1].second)
            assertNotNull(form.done)
        }

    @Test
    fun createEditAfterUnknownIsIgnoredAndRetryReusesTheKeyAndInput() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            source.failWith = network
            form.submit()
            runCurrent()
            form.lines.first().quantityText = "6"
            form.name = "Outro nome"
            assertEquals("5", form.lines.first().quantityText)
            assertEquals("Casamento", form.name)
            form.submit()
            runCurrent()
            assertEquals(source.created[0].second, source.created[1].second)
            assertEquals(source.created[0].first, source.created[1].first)
        }

    private fun pickUpSource() =
        FakeGroupsSource().apply {
            blocks =
                listOf(
                    roomBlockResponse(
                        BLOCK_1,
                        allocations = listOf("2026-12-10", "2026-12-11", "2026-12-12").map { allocationResponse(it) },
                    ),
                )
        }

    private val permissions = setOf(RESERVATIONS_BLOCKS_READ, RESERVATIONS_BLOCKS_MANAGE, RESERVATIONS_BLOCKS_PICKUP)

    private fun TestScope.list(source: FakeGroupsSource): BlockPickUpState {
        val blocks = RoomBlocksState(source, backgroundScope, permissions, initialFilter = BlockFilter.ALL) {}
        runCurrent()
        blocks.openDetail(BLOCK_1)
        runCurrent()
        blocks.startRoomingList()
        return checkNotNull(blocks.pickUp)
    }

    private fun BlockPickUpState.fill() {
        rows[0].apply {
            typeId = TYPE_1
            arrivalText = "10/12/2026"
            departureText = "12/12/2026"
            adultsText = "2"
        }
    }

    @Test
    fun roomingListUnknownRetryReusesTheKeyAndAddedRowStartsANewOne() =
        runTest {
            val source = pickUpSource()
            val state = list(source)
            state.fill()
            val unknown = network
            source.failWith = unknown
            state.submit()
            runCurrent()
            assertEquals(GroupsText.ROOMING_UNCONFIRMED, state.notice)
            state.submit()
            runCurrent()
            assertEquals(source.roomingLists[0].third, source.roomingLists[1].third)
            assertEquals("B-77", state.bookingCode)
        }

    @Test
    fun roomingListEditAfterUnknownIsIgnoredAndRetryReusesTheKeyAndInput() =
        runTest {
            val source = pickUpSource()
            val state = list(source)
            state.fill()
            source.failWith = network
            state.submit()
            runCurrent()
            state.addRow()
            state.rows[0].adultsText = "4"
            assertEquals(1, state.rows.size)
            assertEquals("2", state.rows[0].adultsText)
            state.submit()
            runCurrent()
            assertEquals(source.roomingLists[0].third, source.roomingLists[1].third)
            assertEquals(source.roomingLists[0].second, source.roomingLists[1].second)
        }

    @Test
    fun roomingListDoubleClickAndSubmitAfterSuccessSendOneRequest() =
        runTest {
            val source = pickUpSource().apply { gate = CompletableDeferred() }
            val state = list(source)
            state.fill()
            state.submit()
            state.submit()
            runCurrent()
            assertEquals(1, source.roomingLists.size)
            source.gate?.complete(Unit)
            runCurrent()
            state.submit()
            runCurrent()
            assertEquals(1, source.roomingLists.size)
            assertNotNull(state.bookingCode)
        }

    @Test
    fun pickUpDefinitiveRefusalThenUnknownThenRetryUsesOneFreshKey() =
        runTest {
            val source = pickUpSource()
            val blocks = RoomBlocksState(source, backgroundScope, permissions, initialFilter = BlockFilter.ALL) {}
            runCurrent()
            blocks.openDetail(BLOCK_1)
            runCurrent()
            blocks.startPickUp()
            val state = checkNotNull(blocks.pickUp)
            state.fill()
            source.failWith = ApiError.Problem(409, "ROOM_BLOCK_UNAVAILABLE", null, emptyList())
            state.submit()
            runCurrent()
            source.failWith = network
            state.submit()
            runCurrent()
            state.submit()
            runCurrent()
            val keys = source.pickedUp.map { it.third }
            assertNotEquals(keys[0], keys[1])
            assertEquals(keys[1], keys[2])
            assertNull(state.notice)
        }
}
