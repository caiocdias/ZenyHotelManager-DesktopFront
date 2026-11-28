package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CancellationPenaltyType
import com.zeny.desktop.sdk.model.CancellationPolicyResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CancellationPoliciesStateTest {
    private val manage = setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE)

    private fun TestScope.state(
        source: FakeRateRegistrySource,
        permissions: Set<String> = manage,
    ) = CancellationPoliciesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun CancellationPoliciesState.fill(
        name: String = "Rígida",
        hours: String = "72",
        type: CancellationPenaltyType = CancellationPenaltyType.NIGHTS,
        value: String = "2",
    ) {
        startCreate()
        this.name = name
        deadlineHours = hours
        choosePenaltyType(type)
        when (type) {
            CancellationPenaltyType.PERCENT_OF_STAY -> penaltyPercent = value
            CancellationPenaltyType.NIGHTS -> penaltyNights = value
            CancellationPenaltyType.FIXED_AMOUNT -> penaltyAmount = value
        }
    }

    @Test
    fun createSendsTheChosenPenaltyOnceAndRereadsTheList() =
        runTest {
            val source = FakeRateRegistrySource().apply { policyGate = CompletableDeferred() }
            val state = state(source)
            state.fill()

            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.cancellationCreates.size, "um clique, uma requisição")
            assertTrue(state.saving)

            source.policyGate?.complete(Unit)
            runCurrent()
            val sent = source.cancellationCreates.single()
            assertEquals("Rígida", sent.name)
            assertEquals(72, sent.deadlineHours)
            assertEquals(CancellationPenaltyType.NIGHTS, sent.penaltyType)
            assertEquals(2, sent.penaltyNights)
            assertNull(sent.penaltyPercent)
            assertNull(sent.penaltyAmount)
            assertFalse(state.formOpen)
            assertTrue(state.visible.any { it.name == "Rígida" })
        }

    @Test
    fun switchingThePenaltyTypeSendsOnlyTheValueOfTheChosenType() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.fill(type = CancellationPenaltyType.PERCENT_OF_STAY, value = "12,5")
            state.penaltyNights = "3"
            state.penaltyAmount = "99,90"
            state.save()
            runCurrent()
            val percent = source.cancellationCreates.last()
            assertEquals(BigDecimal("12.5"), percent.penaltyPercent)
            assertNull(percent.penaltyNights)
            assertNull(percent.penaltyAmount)

            state.fill(type = CancellationPenaltyType.FIXED_AMOUNT, value = "1.250,5")
            state.penaltyPercent = "10"
            state.save()
            runCurrent()
            val amount = source.cancellationCreates.last()
            assertEquals(BigDecimal("1250.50"), amount.penaltyAmount)
            assertNull(amount.penaltyPercent)
            assertNull(amount.penaltyNights)
        }

    @Test
    fun editSendsTheReadEtagAndShowsTheStoredPenalty() =
        runTest {
            val source = FakeRateRegistrySource()
            source.cancellationPolicies =
                listOf(
                    cancellationPolicyResponse(
                        CANCEL_1,
                        "Flexível",
                        penaltyType = CancellationPolicyResponse.PenaltyType.PERCENT_OF_STAY,
                        penaltyPercent = "12.5000",
                    ),
                )
            val state = state(source)
            state.edit(source.cancellationPolicies.first())
            runCurrent()
            assertEquals("48", state.deadlineHours)
            assertEquals(CancellationPenaltyType.PERCENT_OF_STAY, state.penaltyType)
            assertEquals("12,5", state.penaltyPercent)

            state.deadlineHours = "24"
            state.save()
            runCurrent()
            val (id, etag, input) = source.cancellationUpdates.single()
            assertEquals(CANCEL_1, id)
            assertEquals("\"k1\"", etag)
            assertEquals(24, input.deadlineHours)
            assertEquals(BigDecimal("12.5"), input.penaltyPercent)
        }

    @Test
    fun listShowsActiveByDefaultAndInactiveOnDemand() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            assertEquals(listOf("Flexível"), state.visible.map { it.name })
            state.showInactive = true
            assertEquals(2, state.visible.size)
        }

    @Test
    fun deactivateAndReactivateAskForConfirmation() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.askToggle(source.cancellationPolicies.first())
            assertTrue(source.policyToggles.isEmpty())
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate:$CANCEL_1"), source.policyToggles)
            assertEquals(RateRegistryText.CANCELLATION_DEACTIVATED, state.message)

            state.showInactive = true
            state.askToggle(state.items.first { it.id.toString() == CANCEL_OLD })
            state.confirmToggle()
            runCurrent()
            assertEquals("reactivate:$CANCEL_OLD", source.policyToggles.last())
        }

    @Test
    fun preconditionFailedOffersReloadAndDoesNotRewrite() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.edit(source.cancellationPolicies.first())
            runCurrent()
            source.policyFailWith = ApiError.PreconditionFailed(null)
            state.penaltyNights = "5"
            state.save()
            runCurrent()

            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.cancellationUpdates.size, "nada é regravado sozinho")

            source.policyFailWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            assertFalse(state.formOpen)
        }

    @Test
    fun duplicateNameMarksTheNameField() =
        runTest {
            val source =
                FakeRateRegistrySource().apply {
                    policyFailWith = ApiError.Problem(409, "CANCELLATION_POLICY_NAME_ALREADY_IN_USE", null, emptyList())
                }
            val state = state(source)
            state.fill(name = "Flexível")
            state.save()
            runCurrent()

            assertEquals(
                ApiError.Problem(409, "CANCELLATION_POLICY_NAME_ALREADY_IN_USE", null, emptyList()).userMessage,
                state.fieldErrors["name"],
            )
            assertTrue(state.formOpen)
            assertEquals("Flexível", state.name)
            assertEquals("72", state.deadlineHours)
        }

    @Test
    fun invalidNumbersAreRefusedInTheFieldWithoutNetwork() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            val percent = CancellationPenaltyType.PERCENT_OF_STAY
            val amount = CancellationPenaltyType.FIXED_AMOUNT

            state.fill(type = percent, value = "100,0001")
            state.save()
            assertEquals(RateRegistryText.INVALID_PENALTY_PERCENT, state.fieldErrors["penaltyPercent"])
            state.penaltyPercent = "12,12345"
            state.save()
            assertEquals(RateRegistryText.INVALID_PENALTY_PERCENT, state.fieldErrors["penaltyPercent"])
            state.penaltyPercent = "-1"
            state.save()
            assertEquals(RateRegistryText.INVALID_PENALTY_PERCENT, state.fieldErrors["penaltyPercent"])

            state.fill(hours = "8761", type = CancellationPenaltyType.NIGHTS, value = "366")
            state.save()
            assertEquals(RateRegistryText.INVALID_DEADLINE_HOURS, state.fieldErrors["deadlineHours"])
            assertEquals(RateRegistryText.INVALID_PENALTY_NIGHTS, state.fieldErrors["penaltyNights"])
            state.deadlineHours = "abc"
            state.penaltyNights = "-1"
            state.save()
            assertEquals(RateRegistryText.INVALID_DEADLINE_HOURS, state.fieldErrors["deadlineHours"])
            assertEquals(RateRegistryText.INVALID_PENALTY_NIGHTS, state.fieldErrors["penaltyNights"])

            state.fill(type = amount, value = "1.000.000,01")
            state.save()
            assertEquals(RateRegistryText.INVALID_PENALTY_AMOUNT, state.fieldErrors["penaltyAmount"])
            state.penaltyAmount = "10,001"
            state.save()
            assertEquals(RateRegistryText.INVALID_PENALTY_AMOUNT, state.fieldErrors["penaltyAmount"])
            state.penaltyAmount = ""
            state.save()
            assertEquals(RateRegistryText.INVALID_PENALTY_AMOUNT, state.fieldErrors["penaltyAmount"])

            assertTrue(source.cancellationCreates.isEmpty(), "nada vai à rede")
            assertTrue(state.fieldErrors.values.none { "8761" in it || "366" in it }, "sem repetir o digitado")
        }

    @Test
    fun boundaryValuesAreAccepted() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.fill(hours = "8760", type = CancellationPenaltyType.PERCENT_OF_STAY, value = "100")
            state.save()
            runCurrent()
            state.fill(hours = "0", type = CancellationPenaltyType.NIGHTS, value = "365")
            state.save()
            runCurrent()
            state.fill(type = CancellationPenaltyType.FIXED_AMOUNT, value = "1.000.000,00")
            state.save()
            runCurrent()
            state.fill(type = CancellationPenaltyType.FIXED_AMOUNT, value = "0")
            state.save()
            runCurrent()
            assertEquals(4, source.cancellationCreates.size)
            assertEquals(BigDecimal("1000000.00"), source.cancellationCreates[2].penaltyAmount)
            assertEquals(BigDecimal("0.00"), source.cancellationCreates[3].penaltyAmount)
        }

    @Test
    fun blankOrLongNameIsRefusedLocally() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.fill(name = " ")
            state.save()
            assertEquals(RoomRegistryText.REQUIRED, state.fieldErrors["name"])
            state.name = "x".repeat(81)
            state.save()
            assertEquals(RoomRegistryText.NAME_TOO_LONG, state.fieldErrors["name"])
            assertTrue(source.cancellationCreates.isEmpty())
        }

    @Test
    fun withoutManagePermissionNothingIsWritten() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source, setOf(RATES_PLANS_READ))
            assertFalse(state.canManage)
            state.startCreate()
            state.edit(source.cancellationPolicies.first())
            state.askToggle(source.cancellationPolicies.first())
            runCurrent()
            assertFalse(state.formOpen)
            assertNull(state.pendingToggle)
            assertEquals(0, source.policyOneReads.size)
        }
}
