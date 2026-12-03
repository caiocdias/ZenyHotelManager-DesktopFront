package com.zeny.desktop.app.reception

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.StayDepositMode
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.QuoteOfferResponse
import com.zeny.desktop.sdk.model.QuoteResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private const val WDD_RECEIVE = "billing.payments.receive"
private val wddType = Uuid.parse("10000000-0000-0000-0000-000000000001")
private val wddRoom = Uuid.parse("50000000-0000-0000-0000-000000000101")
private val wddGuest = GuestPick("70000000-0000-0000-0000-000000000001", HolderSummary("Ana Teste", null))

/** A opção "Caução no terminal" no diálogo do walk-in. */
@OptIn(ExperimentalTestApi::class)
class WalkInDepositDialogTest {
    private val receipts = FakeReceiptRequestSource().apply { terminals = { listOf("POS-1") } }

    private fun source() =
        FakeReceptionSource().apply {
            permissions = setOf("guests.profiles.read", "reservations.availability.read")
            businessDay = BusinessDay(BusinessDate.parse("2026-11-13"), ZoneId.of("America/Sao_Paulo"))
            stayQuote =
                QuoteResponse(
                    adults = 1,
                    arrival = "2026-11-13",
                    channel = "DIRECT",
                    childAges = emptyList(),
                    departure = "2026-11-15",
                    nights = 2,
                    offers =
                        listOf(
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
                                roomTypeId = wddType,
                                roomTypeName = "Standard",
                                total = "300.00",
                            ),
                        ),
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
                    roomId = wddRoom,
                    roomTypeId = wddType,
                    serviceFlag = RoomStatusResponse.ServiceFlag.NONE,
                    version = 1,
                )
            walkInResponse = wdepBaseResponse()
            guestsByName["Ana"] = listOf(wddGuest)
        }

    private fun ComposeUiTest.dialog(
        permissions: Set<String> = setOf(WDD_RECEIVE),
        tef: Boolean = true,
        withOption: Boolean = true,
    ) {
        val source = source()
        setContent {
            val scope = rememberCoroutineScope()
            val deposit =
                remember { StayDepositOptionState(permissions, receipts, tef, scope) {}.takeIf { withOption } }
            val state =
                remember {
                    WalkInState(source, scope, source.permissions, { it.run(null) }, deposit, null) {}
                }
            LaunchedEffect(Unit) { deposit?.load() }
            ZenyTheme { WalkInDialog(state, onClose = {}) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.ready() {
        onNodeWithTag("walk-in-departure").performScrollTo().performTextInput("15/11/2026")
        click("walk-in-quote")
        click("offer-choose-0")
        click("room-choose-0")
        click("swap-guest")
        onNodeWithTag("guest-query").performScrollTo().performTextInput("Ana")
        click("guest-search")
        click("guest-pick-0")
    }

    private fun ComposeUiTest.inputs() = onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size

    @Test
    fun withoutTheOptionTheDialogIsTheOneOfToday() =
        runComposeUiTest {
            dialog(withOption = false)
            ready()
            onNodeWithText("Caução no terminal").assertDoesNotExist()
            onNodeWithTag("walk-in-confirm").assertIsEnabled()
        }

    @Test
    fun unavailableOptionAddsNothing() =
        runComposeUiTest {
            dialog(permissions = emptySet())
            ready()
            assertEquals(0, onAllNodes(hasText("Caução", substring = true)).fetchSemanticsNodes().size)
        }

    @Test
    fun theOptionOnlyAppearsAfterTheGuestStepAndAddsOnlyTheAmountField() =
        runComposeUiTest {
            dialog()
            onNodeWithTag("stay-deposit-enabled").assertDoesNotExist()
            ready()
            val before = inputs()
            onNodeWithTag("stay-deposit-enabled").assertExists()
            onNodeWithTag("stay-deposit-enabled").performScrollTo().performClick()
            waitForIdle()
            assertEquals(before + 1, inputs())
            onNodeWithTag("stay-deposit-amount").assertExists()
        }

    @Test
    fun confirmNeedsAValidAmountAndAMode() =
        runComposeUiTest {
            dialog()
            ready()
            onNodeWithTag("walk-in-confirm").assertIsEnabled()
            click("stay-deposit-enabled")
            onNodeWithTag("walk-in-confirm").assertIsNotEnabled()
            onNodeWithTag("stay-deposit-amount").performScrollTo().performTextInput("150,00")
            waitForIdle()
            onNodeWithTag("walk-in-confirm").assertIsNotEnabled() // sem modo escolhido
            click("stay-deposit-mode-${StayDepositMode.TEF}")
            onNodeWithTag("walk-in-confirm").assertIsEnabled()
            onNodeWithTag("stay-deposit-amount").performScrollTo().performTextInput("0")
            waitForIdle()
            onNodeWithTag("walk-in-confirm").assertIsNotEnabled() // valor inválido
        }
}
