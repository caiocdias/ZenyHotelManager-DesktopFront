package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.FakeCardAuthorizationSource
import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.app.folio.cardAuthorizationOf
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.StayDepositMode
import com.zeny.desktop.sdk.model.QuoteOfferResponse
import com.zeny.desktop.sdk.model.QuoteResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse
import com.zeny.desktop.sdk.model.StayDepositResponse
import com.zeny.desktop.sdk.model.StayReservationResponse
import com.zeny.desktop.sdk.model.StayRoomResponse
import com.zeny.desktop.sdk.model.WalkInResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val WDEP_RECEIVE = "billing.payments.receive"
private val wdepType = Uuid.parse("10000000-0000-0000-0000-000000000001")
private val wdepRoom = Uuid.parse("50000000-0000-0000-0000-000000000101")
private val wdepFolio = Uuid.parse("60000000-0000-0000-0000-0000000000f1")
private val wdepRequest = Uuid.parse("50000000-0000-0000-0000-0000000000b1")
private val wdepGuest = GuestPick("70000000-0000-0000-0000-000000000001", HolderSummary("Ana Teste", null))

private fun wdepProblem(
    code: String,
    vararg fields: String,
    status: Int = 422,
) = ApiError.Problem(status, code, null, fields.map { FieldError(it, "INVALID", "texto do campo $it") })

/** A caução integrada no walk-in: o corpo, a chave, as recusas e o acompanhamento. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um teste por regra do brief
class WalkInDepositStateTest {
    private val receipts = FakeReceiptRequestSource().apply { terminals = { listOf("POS-1") } }
    private val authorizations = FakeCardAuthorizationSource()
    private var changes = 0
    private var followUpsAsked = 0
    private val offer = wdepOffer()

    private fun wdepOffer() =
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
            roomTypeId = wdepType,
            roomTypeName = "Standard",
            total = "300.00",
        )

    private fun source() =
        FakeReceptionSource().apply {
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
                    roomId = wdepRoom,
                    roomTypeId = wdepType,
                    serviceFlag = RoomStatusResponse.ServiceFlag.NONE,
                    version = 1,
                )
            walkInResponse = response()
        }

    private fun response(deposit: StayDepositResponse? = null): WalkInResponse {
        val base = wdepBaseResponse()
        return if (deposit == null) base else base.copy(deposit = Option.Some(deposit))
    }

    private fun TestScope.option(permissions: Set<String> = setOf(WDEP_RECEIVE)) =
        StayDepositOptionState(permissions, receipts, false, backgroundScope) {}.also {
            it.load()
            runCurrent()
        }

    private fun TestScope.state(
        source: FakeReceptionSource,
        option: StayDepositOptionState?,
    ): WalkInState =
        WalkInState(
            source,
            backgroundScope,
            setOf("reservations.availability.read", "guests.profiles.read", "guests.profiles.manage"),
            { it.run(null) },
            option,
            { resp, input ->
                followUpsAsked++
                val requestId = (resp.cardAuthorizationRequestId as? Option.Some)?.value
                requestId?.let {
                    StayDepositFollowUpState(
                        resp.folioId.toString(),
                        it.toString(),
                        input.mode,
                        authorizations,
                        null,
                        backgroundScope,
                        input.amount,
                    )
                }
            },
        ) { changes++ }.also {
            it.start()
            runCurrent()
            it.departureText = "15/11/2026"
            it.quote()
            runCurrent()
            it.chooseOffer(offer)
            runCurrent()
            it.chooseRoom(it.rooms.first())
            it.picker.pick(wdepGuest)
        }

    private fun StayDepositOptionState.fill(amount: String = "150,00") {
        enabled = true
        this.amount = amount
    }

    private fun TestScope.confirm(state: WalkInState) {
        state.confirm()
        runCurrent()
    }

    private fun withDeposit(
        method: String = "CARD",
        requestId: Uuid? = wdepRequest,
    ) = response(
        StayDepositResponse(
            cardAuthorizationRequestId = requestId?.let { Option.Some(it) } ?: Option.Undefined,
            folioId = wdepFolio,
            method = method,
        ),
    )

    @Test
    fun withoutTheOptionTheInputHasNoDeposit() =
        runTest {
            val source = source()
            val state = state(source, null)
            confirm(state)
            assertNull(
                source.walkInCalls
                    .single()
                    .input.deposit,
            )
            assertNull(state.followUp)
            assertNull(state.depositNote)
            assertEquals(0, followUpsAsked)
        }

    @Test
    fun unavailableOptionSendsNoDeposit() =
        runTest {
            val source = source()
            val state = state(source, option(permissions = emptySet()))
            confirm(state)
            assertNull(
                source.walkInCalls
                    .single()
                    .input.deposit,
            )
        }

    @Test
    fun invalidAmountBlocksConfirm() =
        runTest {
            val option = option()
            val state = state(source(), option)
            assertTrue(state.canConfirm)
            option.enabled = true
            option.mode = StayDepositMode.SMART_POS
            option.amount = "0"
            assertFalse(state.canConfirm)
            option.amount = "150,00"
            assertTrue(state.canConfirm)
        }

    @Test
    fun theInputCarriesTheDepositOfTheOption() =
        runTest {
            val source = source()
            val option = option().also { it.fill() }
            val state = state(source, option)
            confirm(state)
            assertEquals(
                option.input(),
                source.walkInCalls
                    .single()
                    .input.deposit,
            )
            assertEquals(
                StayDepositMode.SMART_POS,
                source.walkInCalls
                    .single()
                    .input.deposit
                    ?.mode,
            )
        }

    @Test
    fun changingTheDepositMakesAnotherIntent() =
        runTest {
            val source = source().apply { walkInOutcomes += ApiError.Network(IOException("offline")) }
            val option = option().also { it.fill() }
            val state = state(source, option)
            confirm(state)
            option.amount = "151,00"
            confirm(state)
            val (first, second) = source.walkInCalls
            assertNotEquals(first.intent.key, second.intent.key)
            assertEquals(
                "151.00",
                second.input.deposit
                    ?.amount
                    ?.toApi(),
            )
        }

    @Test
    fun retryAfterNetworkErrorKeepsTheIntentAndTheDeposit() =
        runTest {
            val source = source().apply { walkInOutcomes += ApiError.Network(IOException("offline")) }
            val option = option().also { it.fill() }
            val state = state(source, option)
            confirm(state)
            assertNull(state.done)
            confirm(state)
            val (first, second) = source.walkInCalls
            assertEquals(first.intent.key, second.intent.key)
            assertEquals(first.input.deposit, second.input.deposit)
        }

    @Test
    fun amountRefusalGoesToTheFieldAndKeepsTheChoices() =
        runTest {
            val source = source().apply { walkInOutcomes += wdepProblem("VALIDATION_FAILED", "deposit.amount") }
            val option = option().also { it.fill() }
            val state = state(source, option)
            val before = changes
            confirm(state)
            assertEquals("texto do campo deposit.amount", option.amountError)
            assertNull(state.error)
            assertNull(state.done)
            assertNotNull(state.room)
            assertNotNull(state.primary)
            assertEquals(before, changes)
            confirm(state)
            assertNotEquals(source.walkInCalls[0].intent.key, source.walkInCalls[1].intent.key)
        }

    @Test
    fun terminalRefusalGoesToTheTerminalAndRereadsTheList() =
        runTest {
            val source = source().apply { walkInOutcomes += wdepProblem("CARD_TERMINAL_UNKNOWN") }
            val option = option().also { it.fill() }
            val state = state(source, option)
            val reads = receipts.cardTerminalCalls
            confirm(state)
            assertNotNull(option.terminalError)
            assertEquals(reads + 1, receipts.cardTerminalCalls)
            assertNull(state.done)
            assertNull(state.error)
        }

    @Test
    fun forbiddenIsAGeneralErrorOfTheDialog() =
        runTest {
            val source = source().apply { walkInOutcomes += wdepProblem("FORBIDDEN", status = 403) }
            val option = option().also { it.fill() }
            val state = state(source, option)
            confirm(state)
            assertNotNull(state.error)
            assertNull(state.done)
            assertNull(option.depositError)
        }

    @Test
    fun smartPosDepositStartsTheFollowUpWithTheResponseAndTheInput() =
        runTest {
            val source = source().apply { walkInResponse = withDeposit() }
            val option = option().also { it.fill() }
            val state = state(source, option)
            confirm(state)
            assertNotNull(state.done)
            assertNotNull(state.followUp)
            assertNull(state.depositNote)
            assertEquals(listOf(wdepRequest.toString()), authorizations.getCalls)
        }

    @Test
    fun responseWithoutDepositOrWithoutRequestIdSaysToCheckTheAccount() =
        runTest {
            listOf(response(), withDeposit(requestId = null)).forEach { resp ->
                val source = source().apply { walkInResponse = resp }
                val option = option().also { it.fill() }
                val state = state(source, option)
                confirm(state)
                assertNotNull(state.done)
                assertNull(state.followUp)
                assertEquals("Caução pedida; confira na conta.", state.depositNote)
            }
            assertTrue(authorizations.getCalls.isEmpty())
        }

    @Test
    fun closingTheStateClosesTheFollowUp() =
        runTest {
            val source = source().apply { walkInResponse = withDeposit() }
            val option = option().also { it.fill() }
            val state = state(source, option)
            authorizations.get = { cardAuthorizationOf(id = it, status = "PENDING") }
            confirm(state)
            state.close()
            val reads = authorizations.getCalls.size
            advanceTimeBy(20_000)
            runCurrent()
            assertEquals(reads, authorizations.getCalls.size)
        }

    @Test
    fun toStringsCarryNoCardData() =
        runTest {
            val source = source().apply { walkInResponse = withDeposit() }
            val option = option().also { it.fill("1234,56") }
            val state = state(source, option)
            confirm(state)
            val text = listOf(state, state.done, state.followUp, option).joinToString("|")
            listOf("POS-1", "1234", "VISA", "4242").forEach { assertFalse(it in text, it) }
        }

    // Ataque do testador: duplo clique, diálogo fechado com o envio em voo e terminal único removido.

    @Test
    fun aDoubleClickOnConfirmSendsOneWalkInWithOneDeposit() =
        runTest {
            val source = source().apply { holdWalkIn = true }
            val option = option().also { it.fill() }
            val state = state(source, option)
            state.confirm()
            state.confirm()
            runCurrent()
            state.confirm()
            runCurrent()
            assertEquals(1, source.walkInCalls.size)
        }

    @Test
    fun closingWhileTheWalkInIsInFlightNeverStartsTheFollowUp() =
        runTest {
            val source =
                source().apply {
                    holdWalkIn = true
                    walkInResponse = withDeposit()
                }
            val option = option().also { it.fill() }
            val state = state(source, option)
            authorizations.get = { cardAuthorizationOf(id = it, status = "PENDING") }
            confirm(state)
            state.close()
            source.heldWalkIns.forEach { it.complete(Unit) }
            runCurrent()
            advanceTimeBy(20_000)
            runCurrent()
            assertNull(state.followUp)
            assertEquals(0, followUpsAsked)
            assertTrue(authorizations.getCalls.isEmpty())
        }

    @Test
    fun theOnlyTerminalRemovedDoesNotLeaveTheWalkInStuck() =
        runTest {
            val source = source().apply { walkInOutcomes += wdepProblem("CARD_TERMINAL_UNKNOWN") }
            val option = option().also { it.fill() }
            val state = state(source, option)
            receipts.terminals = { emptyList() }
            confirm(state)
            assertNull(state.done)
            // Sem terminal e sem TEF a opção some da tela; o "Confirmar" travado sem erro visível não tem saída.
            assertTrue(
                option.available || state.canConfirm,
                "opção invisível (available=${option.available}) e Confirmar travado (canConfirm=${state.canConfirm})",
            )
        }
}

internal fun wdepBaseResponse() =
    WalkInResponse(
        bookingCode = "B-12",
        bookingId = Uuid.random(),
        holderGuestId = Uuid.parse(wdepGuest.id),
        reservation =
            StayReservationResponse(
                adults = 1,
                arrival = "2026-11-13",
                bookingId = Uuid.random(),
                children = 0,
                code = "R-90",
                dayUse = false,
                departure = "2026-11-15",
                folioId = wdepFolio,
                guests = emptyList(),
                id = Uuid.random(),
                roomTypeId = wdepType,
                status = "CHECKED_IN",
                version = 2,
            ),
        restrictionAlerts = emptyList(),
        room =
            StayRoomResponse(
                housekeepingStatus = StayRoomResponse.HousekeepingStatus.CLEAN,
                inspectionPending = false,
                number = "101",
                occupancy = StayRoomResponse.Occupancy.OCCUPIED,
                roomId = wdepRoom,
                version = 3,
            ),
        total = "600.00",
    )
