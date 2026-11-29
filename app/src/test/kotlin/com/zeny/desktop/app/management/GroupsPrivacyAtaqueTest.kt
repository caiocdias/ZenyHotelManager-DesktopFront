package com.zeny.desktop.app.management

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse

/** Dado pessoal fora do `toString()` dos estados do pick-up e do formulário do bloqueio. */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupsPrivacyAtaqueTest {
    private val secret = "SEGREDO-ALERGIA-AMENDOIM"
    private val permissions = setOf(RESERVATIONS_BLOCKS_READ, RESERVATIONS_BLOCKS_MANAGE, RESERVATIONS_BLOCKS_PICKUP)

    @Test
    fun pickUpStateAndRowToStringHideGuestNameAgesAndRequests() =
        runTest {
            val source =
                FakeGroupsSource().apply {
                    blocks = listOf(roomBlockResponse(BLOCK_1, allocations = listOf(allocationResponse("2026-12-10"))))
                }
            val blocks = RoomBlocksState(source, backgroundScope, permissions, initialFilter = BlockFilter.ALL) {}
            runCurrent()
            blocks.openDetail(BLOCK_1)
            runCurrent()
            blocks.startPickUp()
            val state = checkNotNull(blocks.pickUp)
            state.chooseHolder(BLOCK_GUEST, "Nome $secret")
            state.chooseGuest(0, BLOCK_GUEST, "Nome $secret")
            state.rows[0].specialRequests = secret
            state.rows[0].childAgesText = "7, 13"
            listOf(state.toString(), state.rows[0].toString()).forEach {
                assertFalse(secret in it, it)
                assertFalse("7, 13" in it, it)
            }
        }

    @Test
    fun blockFormToStringHidesHolderName() =
        runTest {
            val source = FakeGroupsSource()
            val today = java.time.LocalDate.of(2026, 12, 1)
            val form = RoomBlockFormState(source, backgroundScope, emptyList(), source.types, today)
            form.chooseGuest(BLOCK_GUEST, "Nome $secret")
            form.name = secret
            assertFalse(secret in form.toString(), form.toString())
            assertFalse(secret in form.lines.first().toString())
        }
}
