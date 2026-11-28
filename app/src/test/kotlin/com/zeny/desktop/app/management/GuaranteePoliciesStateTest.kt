package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuaranteeType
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

class GuaranteePoliciesStateTest {
    private val manage = setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE)

    private fun TestScope.state(
        source: FakeRateRegistrySource,
        permissions: Set<String> = manage,
    ) = GuaranteePoliciesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun GuaranteePoliciesState.fill(
        name: String = "Sinal",
        type: GuaranteeType = GuaranteeType.DEPOSIT,
        percent: String = "30",
        days: String = "7",
    ) {
        startCreate()
        this.name = name
        chooseType(type)
        depositPercent = percent
        dueDaysBefore = days
    }

    @Test
    fun createDepositSendsPercentAndDaysOnce() =
        runTest {
            val source = FakeRateRegistrySource().apply { policyGate = CompletableDeferred() }
            val state = state(source)
            state.fill(percent = "30,5")

            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.guaranteeCreates.size, "um clique, uma requisição")

            source.policyGate?.complete(Unit)
            runCurrent()
            val sent = source.guaranteeCreates.single()
            assertEquals(GuaranteeType.DEPOSIT, sent.type)
            assertEquals(BigDecimal("30.5"), sent.depositPercent)
            assertEquals(7, sent.dueDaysBefore)
            assertFalse(state.formOpen)
            assertTrue(state.visible.any { it.name == "Sinal" })
        }

    @Test
    fun otherTypesSendNullDepositFieldsEvenWithLeftoverText() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.fill(name = "Cartão", type = GuaranteeType.CARD)
            state.save()
            runCurrent()
            state.fill(name = "Nenhuma", type = GuaranteeType.NONE)
            state.save()
            runCurrent()
            source.guaranteeCreates.forEach {
                assertNull(it.depositPercent)
                assertNull(it.dueDaysBefore)
            }
            assertEquals(listOf(GuaranteeType.CARD, GuaranteeType.NONE), source.guaranteeCreates.map { it.type })
        }

    @Test
    fun editSendsTheReadEtag() =
        runTest {
            val source = FakeRateRegistrySource()
            source.guaranteePolicies =
                listOf(
                    guaranteePolicyResponse(
                        GUARANTEE_1,
                        "Sinal",
                        type = "DEPOSIT",
                        depositPercent = "30.0000",
                        dueDaysBefore = 5,
                    ),
                )
            val state = state(source)
            state.edit(source.guaranteePolicies.first())
            runCurrent()
            assertEquals("30", state.depositPercent)
            assertEquals("5", state.dueDaysBefore)

            state.dueDaysBefore = "10"
            state.save()
            runCurrent()
            val (id, etag, input) = source.guaranteeUpdates.single()
            assertEquals(GUARANTEE_1, id)
            assertEquals("\"g1\"", etag)
            assertEquals(10, input.dueDaysBefore)
        }

    @Test
    fun preconditionFailedOffersReloadAndDoesNotRewrite() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.edit(source.guaranteePolicies.first())
            runCurrent()
            source.policyFailWith = ApiError.PreconditionFailed(null)
            state.name = "Outro"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.guaranteeUpdates.size)
        }

    @Test
    fun duplicateNameMarksTheNameField() =
        runTest {
            val source =
                FakeRateRegistrySource().apply {
                    policyFailWith = ApiError.Problem(409, "GUARANTEE_POLICY_NAME_ALREADY_IN_USE", null, emptyList())
                }
            val state = state(source)
            state.fill(name = "Sem garantia")
            state.save()
            runCurrent()
            assertEquals(
                ApiError.Problem(409, "GUARANTEE_POLICY_NAME_ALREADY_IN_USE", null, emptyList()).userMessage,
                state.fieldErrors["name"],
            )
            assertTrue(state.formOpen)
        }

    @Test
    fun unknownGuaranteeTypeRefusesToSaveWithoutNetwork() =
        runTest {
            val source = FakeRateRegistrySource()
            source.guaranteePolicies = listOf(guaranteePolicyResponse(GUARANTEE_1, "Nova", type = "WIRE"))
            val state = state(source)
            state.edit(source.guaranteePolicies.first())
            runCurrent()

            assertEquals("Outro (WIRE)", state.unknownTypeLabel)
            state.chooseType(GuaranteeType.CARD)
            assertEquals("WIRE", state.type, "o valor não é descartado")
            state.save()
            runCurrent()
            assertTrue(source.guaranteeUpdates.isEmpty(), "sem chamada")
            assertEquals(RateRegistryText.UNKNOWN_POLICY_VALUE, state.fieldErrors["type"])
            assertTrue(state.formOpen)
        }

    @Test
    fun invalidDepositNumbersAreRefusedInTheFieldWithoutNetwork() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.fill(percent = "100,0001", days = "366")
            state.save()
            assertEquals(RateRegistryText.INVALID_DEPOSIT_PERCENT, state.fieldErrors["depositPercent"])
            assertEquals(RateRegistryText.INVALID_DUE_DAYS, state.fieldErrors["dueDaysBefore"])
            state.depositPercent = ""
            state.dueDaysBefore = "-1"
            state.save()
            assertEquals(RateRegistryText.INVALID_DEPOSIT_PERCENT, state.fieldErrors["depositPercent"])
            assertEquals(RateRegistryText.INVALID_DUE_DAYS, state.fieldErrors["dueDaysBefore"])
            assertTrue(source.guaranteeCreates.isEmpty())

            state.fill(percent = "100", days = "0")
            state.save()
            runCurrent()
            assertEquals(1, source.guaranteeCreates.size)
        }

    @Test
    fun deactivateAsksForConfirmationAndWithoutPermissionNothingIsWritten() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.askToggle(source.guaranteePolicies.first())
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate:$GUARANTEE_1"), source.policyToggles)

            val readOnly = state(source, setOf(RATES_PLANS_READ))
            readOnly.startCreate()
            readOnly.askToggle(source.guaranteePolicies.first())
            assertFalse(readOnly.formOpen)
            assertNull(readOnly.pendingToggle)
        }
}
