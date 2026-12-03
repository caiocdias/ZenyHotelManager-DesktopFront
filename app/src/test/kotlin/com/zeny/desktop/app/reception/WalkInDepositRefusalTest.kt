package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.StayDepositMode
import com.zeny.desktop.sdk.model.QuoteOfferResponse
import com.zeny.desktop.sdk.model.QuoteResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.uuid.Uuid

private val refType = Uuid.parse("10000000-0000-0000-0000-000000000001")
private val refRoom = Uuid.parse("50000000-0000-0000-0000-000000000101")
private val refGuest = GuestPick("70000000-0000-0000-0000-000000000001", HolderSummary("Ana Teste", null))

private fun refusal(
    code: String,
    vararg fields: String,
) = ApiError.Problem(422, code, null, fields.map { FieldError(it, "INVALID", "texto do campo $it") })

/** As recusas de `deposit…` no walk-in: vão à opção, sem erro geral, sem tocar nas escolhas nem avisar a lista. */
@OptIn(ExperimentalCoroutinesApi::class)
class WalkInDepositRefusalTest {
    private val receipts = FakeReceiptRequestSource().apply { terminals = { listOf("POS-1") } }
    private var changes = 0

    private fun source(): FakeReceptionSource {
        val offer =
            QuoteOfferResponse(
                accommodationTotal = "300.00",
                additionalPackagesTotal = "0.00",
                availableUnits = 2,
                cancellationPolicyId = Uuid.random(),
                category = QuoteOfferResponse.Category.NORMAL,
                guaranteePolicyId = Uuid.random(),
                includedPackagesTotal = "0.00",
                mealPlan = "BREAKFAST",
                nights = emptyList(),
                ratePlanCode = "BAR",
                ratePlanId = Uuid.random(),
                ratePlanName = "Balcão",
                roomTotal = "300.00",
                roomTypeCode = "STD",
                roomTypeId = refType,
                roomTypeName = "Standard",
                total = "300.00",
            )
        return FakeReceptionSource().apply {
            stayQuote =
                QuoteResponse(
                    adults = 1,
                    arrival = "2026-11-13",
                    channel = "DIRECT",
                    childAges = emptyList(),
                    departure = "2026-11-15",
                    nights = 2,
                    offers = listOf(offer),
                )
            roomStatusList +=
                RoomStatusResponse(
                    active = true,
                    changedAt = "2026-11-12T10:00:00Z",
                    housekeepingStatus = RoomStatusResponse.HousekeepingStatus.CLEAN,
                    inspectionPending = false,
                    number = "101",
                    occupancy = RoomStatusResponse.Occupancy.VACANT,
                    readyForCheckIn = true,
                    roomId = refRoom,
                    roomTypeId = refType,
                    serviceFlag = RoomStatusResponse.ServiceFlag.NONE,
                    version = 1,
                )
            walkInResponse = wdepBaseResponse()
        }
    }

    private fun TestScope.ready(
        source: FakeReceptionSource,
        option: StayDepositOptionState,
    ): WalkInState =
        WalkInState(
            source,
            backgroundScope,
            setOf("reservations.availability.read", "guests.profiles.read", "guests.profiles.manage"),
            { it.run(null) },
            option,
            null,
        ) { changes++ }.also {
            it.start()
            runCurrent()
            it.departureText = "15/11/2026"
            it.quote()
            runCurrent()
            it.chooseOffer(it.offers.first())
            runCurrent()
            it.chooseRoom(it.rooms.first())
            it.picker.pick(refGuest)
        }

    private fun TestScope.option() =
        StayDepositOptionState(setOf("billing.payments.receive"), receipts, false, backgroundScope) {}.also {
            it.load()
            runCurrent()
            it.enabled = true
            it.mode = StayDepositMode.SMART_POS
            it.amount = "150,00"
        }

    @Test
    fun aRefusalOfTheDepositFieldGoesToTheOptionAndKeepsEverythingElse() =
        runTest {
            val source = source().apply { walkInOutcomes += refusal("VALIDATION_FAILED", "deposit") }
            val option = option()
            val state = ready(source, option)
            val before = changes

            state.confirm()
            runCurrent()

            assertNotNull(option.depositError)
            assertNull(state.error)
            assertNull(state.done)
            assertNotNull(state.room)
            assertNotNull(state.primary)
            assertEquals(before, changes)
        }

    @Test
    fun aTerminalRefusalDoesNotNotifyTheList() =
        runTest {
            val source = source().apply { walkInOutcomes += refusal("CARD_TERMINAL_UNKNOWN") }
            val option = option()
            val state = ready(source, option)
            val before = changes

            state.confirm()
            runCurrent()

            assertNotNull(option.terminalError)
            assertNull(state.error)
            assertEquals(before, changes)
        }
}
