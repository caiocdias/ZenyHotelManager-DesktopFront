package com.zeny.desktop.app.reservations

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.reception.FakeReceptionSource
import com.zeny.desktop.app.reception.GuestPick
import com.zeny.desktop.app.reception.HolderSummary
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.QuoteOfferResponse
import java.time.ZoneId
import kotlin.test.Test
import kotlin.uuid.Uuid

private val rhStay = QuotedStay(BusinessDate.parse("2026-11-13"), BusinessDate.parse("2026-11-16"), 2, emptyList())

private val rhOffer =
    QuoteOfferResponse(
        accommodationTotal = "655.37",
        additionalPackagesTotal = "0.00",
        availableUnits = 2,
        cancellationPolicyId = Uuid.random(),
        category = QuoteOfferResponse.Category.NORMAL,
        guaranteePolicyId = Uuid.random(),
        includedPackagesTotal = "0.00",
        mealPlan = "BREAKFAST",
        nights = emptyList(),
        ratePlanCode = "FLEX",
        ratePlanId = Uuid.random(),
        ratePlanName = "Flexível",
        roomTotal = "655.37",
        roomTypeCode = "STD",
        roomTypeId = Uuid.random(),
        roomTypeName = "Standard",
        total = "655.37",
    )

private const val RH_NOTICE = "Hóspede na lista de restrição: Calote"

/** O titular já escolhido na nova reserva mostra o aviso de restrição ao lado do nome (E08, Task 2). */
@OptIn(ExperimentalTestApi::class)
class NewReservationRestrictedHolderAtaqueTest {
    private val reception =
        FakeReceptionSource().apply { businessDay = BusinessDay(rhStay.arrival, ZoneId.of("America/Sao_Paulo")) }

    private fun ComposeUiTest.dialog(): NewReservationState {
        lateinit var state: NewReservationState
        setContent {
            val scope = rememberCoroutineScope()
            state =
                remember {
                    NewReservationState(
                        FakeNewReservationSource(),
                        reception,
                        scope,
                        rhOffer,
                        rhStay,
                        setOf("guests.profiles.read", "guests.profiles.manage"),
                        { it.run(null) },
                    ) {}
                }
            ZenyTheme { NewReservationDialog(state, onConfirmation = null) {} }
        }
        waitForIdle()
        return state
    }

    @Test
    fun aRestrictedHolderShowsTheNoticeBesideTheNameAndAFreeOneDoesNot() =
        runComposeUiTest {
            val state = dialog()
            onNodeWithTag("guest-picked-restricted", useUnmergedTree = true).assertDoesNotExist()

            state.picker.pick(GuestPick("70000000-0000-0000-0000-0000000000e1", HolderSummary("Ana", null), "Calote"))
            waitForIdle()
            onNodeWithTag("guest-picked-restricted", useUnmergedTree = true).assertTextEquals(RH_NOTICE)

            state.picker.pick(GuestPick("70000000-0000-0000-0000-0000000000e2", HolderSummary("Bia", null)))
            waitForIdle()
            onNodeWithTag("guest-picked-restricted", useUnmergedTree = true).assertDoesNotExist()
        }

    @Test
    fun swappingToARestrictedHolderThroughTheSearchShowsTheNotice() =
        runComposeUiTest {
            val state = dialog()
            reception.guestsByName["Ana"] =
                listOf(GuestPick("70000000-0000-0000-0000-0000000000e3", HolderSummary("Ana", null), "Calote"))
            state.picker.pick(GuestPick("70000000-0000-0000-0000-0000000000e2", HolderSummary("Bia", null)))
            waitForIdle()

            onNodeWithTag("new-reservation-swap-holder").performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("guest-query").performTextInput("Ana")
            onNodeWithTag("guest-search").performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("guest-restricted-0", useUnmergedTree = true).assertTextEquals(RH_NOTICE)
            onNodeWithTag("guest-pick-0").performScrollTo().performClick()
            waitForIdle()

            onNodeWithTag("guest-picked-restricted", useUnmergedTree = true).assertTextEquals(RH_NOTICE)
        }
}
