package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RoomBlocksStateTest {
    private val read = setOf(RESERVATIONS_BLOCKS_READ)
    private val manage = setOf(RESERVATIONS_BLOCKS_READ, RESERVATIONS_BLOCKS_MANAGE)

    private fun source() =
        FakeGroupsSource().apply {
            blocks =
                listOf(
                    roomBlockResponse(
                        BLOCK_2,
                        "Feira",
                        "RELEASED",
                        "GRP-0002",
                        guestId = null,
                        companyId = BLOCK_COMPANY,
                        allocations = listOf(allocationResponse("2026-12-05", quantity = 3, pickedUp = 3)),
                    ),
                    roomBlockResponse(
                        BLOCK_1,
                        allocations =
                            listOf(
                                allocationResponse("2026-12-02", TYPE_2, quantity = 2, pickedUp = 1, rate = "300.00"),
                                allocationResponse("2026-12-02", TYPE_1, quantity = 5, pickedUp = 2, released = 1),
                                allocationResponse("2026-12-01", TYPE_1, quantity = 5, pickedUp = 1),
                            ),
                    ),
                    roomBlockResponse("0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e09", "Outro", "SOMETHING_NEW", "GRP-0003"),
                )
        }

    private fun TestScope.state(
        source: FakeGroupsSource,
        permissions: Set<String> = read,
        pageSize: Int = 50,
    ) = RoomBlocksState(source, backgroundScope, permissions, pageSize, BlockFilter.ALL) {}.also { runCurrent() }

    @Test
    fun listsByCursorAndFiltersByStatus() =
        runTest {
            val source = source()
            val state = state(source, pageSize = 2)
            assertEquals(listOf("GRP-0002", "GRP-0001"), state.rows.map { it.code })
            assertTrue(state.hasMore)
            state.loadMore()
            runCurrent()
            assertEquals(listOf("GRP-0002", "GRP-0001", "GRP-0003"), state.rows.map { it.code })
            assertFalse(state.hasMore)
            assertEquals(listOf(null, "2"), source.blockReads.map { it.second })
            state.chooseFilter(BlockFilter.RELEASED)
            runCurrent()
            assertEquals(listOf("GRP-0002"), state.rows.map { it.code })
            assertEquals("RELEASED", source.blockReads.last().first)
            state.chooseFilter(BlockFilter.ACTIVE)
            runCurrent()
            assertEquals("ACTIVE", source.blockReads.last().first)
            state.chooseFilter(BlockFilter.ALL)
            runCurrent()
            assertNull(source.blockReads.last().first)
        }

    @Test
    fun listRowShowsCodeNameHolderCutoffStatusAndCounts() =
        runTest {
            val state = state(source())
            val row = state.rows.last { it.id == BLOCK_1 }
            assertEquals(
                listOf("GRP-0001", "Casamento Silva", GroupsText.HOLDER_GUEST, "Ativo"),
                listOf(row.code, row.name, row.holder, row.statusLabel),
            )
            assertEquals(LocalDate.of(2026, 12, 20), row.cutoff)
            assertEquals(12 to 4, row.contracted to row.pickedUp)
            assertEquals(GroupsText.HOLDER_COMPANY, state.rows.first().holder)
        }

    @Test
    fun unknownStatusGetsAGenericLabel() =
        runTest {
            val state = state(source())
            state.loadMore()
            val label = state.rows.first { it.code == "GRP-0003" }.statusLabel
            assertEquals(GroupsText.STATUS_OTHER, label)
            assertEquals("Liberado", state.rows.first { it.code == "GRP-0002" }.statusLabel)
        }

    @Test
    fun detailShowsUnitsPerTypeAndNight() =
        runTest {
            val source = source()
            val state = state(source, manage)
            state.openDetail(BLOCK_1)
            runCurrent()
            val detail = checkNotNull(state.detail)
            assertEquals("GRP-0001", detail.code)
            assertEquals(
                listOf(
                    listOf("Standard", LocalDate.of(2026, 12, 1), 5, 1, 0, 4, "250,00"),
                    listOf("Standard", LocalDate.of(2026, 12, 2), 5, 2, 1, 2, "250,00"),
                    listOf("Luxo", LocalDate.of(2026, 12, 2), 2, 1, 0, 1, "300,00"),
                ),
                detail.cells.map {
                    listOf(it.roomTypeName, it.date, it.contracted, it.pickedUp, it.released, it.remaining, it.rate)
                },
            )
            assertTrue(detail.canEdit)
            source.blocks = source.blocks.map { it.copy(name = "Renomeado") }
            state.reloadDetail()
            runCurrent()
            assertEquals("Renomeado", state.detail?.name)
            assertEquals(2, source.detailReads.size)
            state.closeDetail()
            assertNull(state.detail)
        }

    @Test
    fun withoutManageHasNoCreateNorEdit() =
        runTest {
            val source = source().apply { plans = listOf(ratePlanResponse(BLOCK_PLAN)) }
            val state = state(source)
            assertFalse(state.canManage)
            state.startCreate()
            runCurrent()
            assertNull(state.form)
            state.openDetail(BLOCK_1)
            runCurrent()
            assertFalse(checkNotNull(state.detail).canEdit)
            state.startEdit()
            runCurrent()
            assertNull(state.form)
        }

    @Test
    fun releasedBlockHasNoEdit() =
        runTest {
            val state = state(source(), manage)
            state.openDetail(BLOCK_2)
            runCurrent()
            assertFalse(checkNotNull(state.detail).canEdit)
        }

    @Test
    fun forbiddenBecomesANotice() =
        runTest {
            val source = source()
            source.failWith = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())
            val state = state(source)
            assertEquals(ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList()).userMessage, state.notice)
            assertTrue(state.rows.isEmpty())
            source.failWith = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())
            state.openDetail(BLOCK_1)
            runCurrent()
            assertNull(state.detail)
            assertNotNull(state.notice)
        }

    @Test
    fun startEditOpensTheFormWithTheReadBlock() =
        runTest {
            val source = source().apply { plans = listOf(ratePlanResponse(BLOCK_PLAN)) }
            val state = state(source, manage)
            state.openDetail(BLOCK_1)
            runCurrent()
            state.startEdit()
            runCurrent()
            assertEquals("Casamento Silva", state.form?.name)
            state.closeForm()
            assertNull(state.form)
        }

    @Test
    fun pickUpActionsNeedPermissionAndActiveBlock() =
        runTest {
            val withPickUp = manage + RESERVATIONS_BLOCKS_PICKUP
            val cases =
                listOf(
                    Triple(read, BLOCK_1, false),
                    Triple(manage, BLOCK_1, false),
                    Triple(withPickUp, BLOCK_1, true),
                    Triple(setOf(RESERVATIONS_BLOCKS_READ, RESERVATIONS_BLOCKS_PICKUP), BLOCK_1, true),
                    Triple(withPickUp, BLOCK_2, false),
                )
            cases.forEach { (permissions, id, expected) ->
                val state = state(source(), permissions)
                state.openDetail(id)
                runCurrent()
                assertEquals(expected, state.detail?.canPickUp, "$permissions $id")
                state.startPickUp()
                assertEquals(expected, state.pickUp != null, "$permissions $id")
                state.closePickUp()
                state.startRoomingList()
                assertEquals(expected, state.pickUp != null, "$permissions $id")
            }
        }

    @Test
    fun roomTypesAreReadAgainWhenTheDetailOpensAfterAFailure() =
        runTest {
            val source =
                source().apply {
                    typesFailWith =
                        ApiError.Problem(
                            403,
                            "PERMISSION_DENIED",
                            null,
                            emptyList(),
                        )
                }
            val state = state(source)
            source.typesFailWith = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())
            state.openDetail(BLOCK_1)
            runCurrent()
            assertEquals(GroupsText.ROOM_TYPES_UNREADABLE, state.notice)
            assertEquals(
                GroupsText.ROOM_TYPE_NOT_LOADED,
                state.detail
                    ?.cells
                    ?.first()
                    ?.roomTypeName,
            )
            state.openDetail(BLOCK_1)
            runCurrent()
            assertEquals(
                "Standard",
                state.detail
                    ?.cells
                    ?.first()
                    ?.roomTypeName,
            )
        }

    @Test
    fun pickUpShowsTheNoticeWhenRoomTypesCannotBeRead() =
        runTest {
            val source =
                source().apply {
                    typesFailWith =
                        ApiError.Problem(
                            403,
                            "PERMISSION_DENIED",
                            null,
                            emptyList(),
                        )
                }
            val state = state(source, manage + RESERVATIONS_BLOCKS_PICKUP)
            source.typesFailWith = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())
            state.openDetail(BLOCK_1)
            runCurrent()
            source.typesFailWith = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())
            state.startPickUp()
            runCurrent()
            assertNull(state.pickUp)
            assertEquals(GroupsText.ROOM_TYPES_UNREADABLE, state.notice)
            state.startPickUp()
            runCurrent()
            assertNotNull(state.pickUp)
        }

    @Test
    fun editDoesNotNeedTheRatePlans() =
        runTest {
            val source = source()
            val state = state(source, manage)
            state.openDetail(BLOCK_1)
            runCurrent()
            state.startEdit()
            runCurrent()
            val form = checkNotNull(state.form)
            assertTrue(form.offeredTypes.isNotEmpty())
        }

    @Test
    fun aListRefreshDoesNotEraseTheDetailNotice() =
        runTest {
            val source =
                source().apply {
                    typesFailWith =
                        ApiError.Problem(
                            403,
                            "PERMISSION_DENIED",
                            null,
                            emptyList(),
                        )
                }
            val state = state(source)
            source.typesFailWith = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())
            state.openDetail(BLOCK_1)
            runCurrent()
            state.refresh()
            runCurrent()
            assertEquals(GroupsText.ROOM_TYPES_UNREADABLE, state.notice)
        }
}
