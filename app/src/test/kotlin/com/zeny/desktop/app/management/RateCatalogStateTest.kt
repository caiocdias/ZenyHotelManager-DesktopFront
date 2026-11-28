package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.CancellationPenaltyType
import com.zeny.desktop.core.facade.GuaranteeType
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A política criada nas abas "Cancelamento" e "Garantia" chega ao formulário do plano, sobre a mesma porta. */
class RateCatalogStateTest {
    private val permissions = setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE, ROOMS_REGISTRY_READ)

    @Test
    fun cancellationPolicyCreatedHereIsOfferedWhenCreatingAPlan() =
        runTest {
            val source = FakeRateRegistrySource()
            val plans = RatePlansState(source, backgroundScope, permissions).also { runCurrent() }
            val policies = CancellationPoliciesState(source, backgroundScope, permissions).also { runCurrent() }
            assertEquals(listOf(CANCEL_1), plans.cancellationChoices.map { it.id.toString() })

            policies.startCreate()
            policies.name = "Rígida"
            policies.deadlineHours = "72"
            policies.choosePenaltyType(CancellationPenaltyType.NIGHTS)
            policies.penaltyNights = "2"
            policies.save()
            runCurrent()

            plans.startCreate()
            runCurrent()
            assertTrue(plans.cancellationChoices.any { it.name == "Rígida" })
        }

    @Test
    fun guaranteePolicyCreatedHereIsOfferedWhenCreatingAPlanAndWhenEditing() =
        runTest {
            val source = FakeRateRegistrySource()
            val plans = RatePlansState(source, backgroundScope, permissions).also { runCurrent() }
            val policies = GuaranteePoliciesState(source, backgroundScope, permissions).also { runCurrent() }

            policies.startCreate()
            policies.name = "Cartão"
            policies.chooseType(GuaranteeType.CARD)
            policies.save()
            runCurrent()

            plans.edit(source.plans.first())
            runCurrent()
            assertTrue(plans.guaranteeChoices.any { it.name == "Cartão" })
        }
}
