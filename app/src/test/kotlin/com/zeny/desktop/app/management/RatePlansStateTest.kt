package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RatePlansStateTest {
    private val manage = setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE, ROOMS_REGISTRY_READ)

    private fun TestScope.state(
        source: FakeRateRegistrySource,
        permissions: Set<String> = manage,
    ) = RatePlansState(source, backgroundScope, permissions).also { runCurrent() }

    private fun RatePlansState.fillNew(code: String = "NOVO") {
        startCreate()
        this.code = code
        name = "Plano novo"
        toggleChannel("WEBSITE")
        toggleRoomType(TYPE_A)
        chooseCancellationPolicy(CANCEL_1)
        chooseGuaranteePolicy(GUARANTEE_1)
    }

    @Test
    fun createSendsEveryFieldAndReloads() =
        runTest {
            val source = FakeRateRegistrySource().apply { createGate = CompletableDeferred() }
            val state = state(source)
            state.fillNew()
            state.category = "COURTESY"
            state.mealPlan = "HALF_BOARD"

            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.planCreates.size, "um clique, uma requisição")
            source.createGate?.complete(Unit)
            runCurrent()

            val sent = source.planCreates.single()
            assertEquals("NOVO", sent.code)
            assertEquals("Plano novo", sent.name)
            assertNull(sent.description, "descrição vazia vai null")
            assertEquals("COURTESY", sent.category)
            assertEquals(listOf("WEBSITE"), sent.channels)
            assertEquals("HALF_BOARD", sent.mealPlan)
            assertEquals(listOf(TYPE_A), sent.roomTypeIds)
            assertEquals(CANCEL_1, sent.cancellationPolicyId)
            assertEquals(GUARANTEE_1, sent.guaranteePolicyId)
            assertEquals(emptyList(), sent.packageIds)
            assertEquals(2, source.planReads, "depois do sucesso a lista é relida")
            assertFalse(state.formOpen)
        }

    @Test
    fun updateResendsReadPackagesWithIfMatch() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.edit(source.plans.first())
            runCurrent()
            assertEquals("BAR", state.code)
            assertEquals("NORMAL", state.category)
            assertEquals("Plano base", state.description)

            state.name = "Tarifa balcão 2"
            state.description = ""
            state.save()
            runCurrent()

            val (id, etag, sent) = source.planUpdates.single()
            assertEquals(PLAN_1, id)
            assertEquals("\"p1\"", etag)
            assertEquals(listOf(PACKAGE_1), sent.packageIds)
            assertNull(sent.description, "descrição apagada vai null, nunca vazia")
            assertEquals("NORMAL", sent.category)
            assertNotNull(state.selected)
            assertEquals("\"pu1\"", state.selected?.etag)
        }

    @Test
    fun chosenPackagesGoInPackageIds() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.fillNew()
            assertEquals(listOf(PACKAGE_1), state.packageChoices.map { it.id.toString() }, "só os ativos")
            state.togglePackage(PACKAGE_1)
            state.save()
            runCurrent()
            assertEquals(listOf(PACKAGE_1), source.planCreates.single().packageIds)

            state.fillNew("OUTRO")
            state.togglePackage(PACKAGE_1)
            state.togglePackage(PACKAGE_1)
            state.save()
            runCurrent()
            assertEquals(emptyList(), source.planCreates.last().packageIds)
        }

    @Test
    fun editKeepsReadPackages() =
        runTest {
            val source = FakeRateRegistrySource()
            source.plans[0] = ratePlanResponse(packageIds = listOf(PACKAGE_1, PACKAGE_OLD))
            val state = state(source)
            state.edit(source.plans.first())
            runCurrent()
            assertEquals(listOf(PACKAGE_1, PACKAGE_OLD), state.selectedPackages, "o lido vem marcado")
            assertTrue(state.packageChoices.any { it.id.toString() == PACKAGE_OLD }, "inativo marcado continua")

            state.togglePackage(PACKAGE_1)
            state.save()
            runCurrent()
            assertEquals(
                listOf(PACKAGE_OLD),
                source.planUpdates
                    .single()
                    .third.packageIds,
            )
        }

    @Test
    fun inactiveAssignmentsAreShownMarkedAndResent() =
        runTest {
            val source = FakeRateRegistrySource()
            source.plans[0] =
                ratePlanResponse(
                    roomTypeIds = listOf(TYPE_A, TYPE_OLD),
                    cancellationPolicyId = CANCEL_OLD,
                    packageIds = listOf(PACKAGE_OLD),
                )
            val state = state(source)
            state.edit(source.plans.first())
            runCurrent()

            assertTrue(state.roomTypeChoices.any { it.id.toString() == TYPE_OLD })
            assertTrue(state.cancellationChoices.any { it.id.toString() == CANCEL_OLD })
            assertEquals(listOf(PACKAGE_1, PACKAGE_OLD), state.packageChoices.map { it.id.toString() })
            state.save()
            runCurrent()
            val sent = source.planUpdates.single().third
            assertEquals(listOf(TYPE_A, TYPE_OLD), sent.roomTypeIds)
            assertEquals(CANCEL_OLD, sent.cancellationPolicyId)
            assertEquals(listOf(PACKAGE_OLD), sent.packageIds)

            state.startCreate()
            assertFalse(state.roomTypeChoices.any { it.id.toString() == TYPE_OLD }, "inativo não é oferecido de novo")
        }

    @Test
    fun unknownChannelOrMealPlanBlocksSaveWithoutCalling() =
        runTest {
            val source = FakeRateRegistrySource()
            source.planRead = ratePlanResponse(channels = listOf("DIRECT", "KIOSK"), mealPlan = "ALL_INCLUSIVE")
            val state = state(source)
            state.edit(source.plans.first())
            runCurrent()

            assertEquals(listOf("Outro (KIOSK)"), state.unknownChannelLabels)
            assertEquals("Outro (ALL_INCLUSIVE)", state.unknownMealPlanLabel)
            state.save()
            runCurrent()

            assertTrue(source.planUpdates.isEmpty(), "sem chamada")
            assertEquals(RateRegistryText.UNKNOWN_VALUE, state.fieldErrors["channels"])
            assertEquals(RateRegistryText.UNKNOWN_VALUE, state.fieldErrors["mealPlan"])
            assertTrue(state.formOpen)
            assertEquals("ALL_INCLUSIVE", state.mealPlan, "o valor não é descartado")
        }

    @Test
    fun noActivePolicyExplainsAndDoesNotSend() =
        runTest {
            val source =
                FakeRateRegistrySource().apply {
                    cancellationPolicies = listOf(cancellationPolicyResponse(CANCEL_OLD, "Antiga", false))
                    guaranteePolicies = emptyList()
                }
            val state = state(source)
            state.startCreate()
            state.code = "NOVO"
            state.name = "Plano novo"
            state.toggleChannel("DIRECT")
            state.toggleRoomType(TYPE_A)
            state.save()
            runCurrent()

            assertTrue(source.planCreates.isEmpty())
            assertEquals(RateRegistryText.NO_CANCELLATION_POLICY, state.fieldErrors["cancellationPolicyId"])
            assertEquals(RateRegistryText.NO_GUARANTEE_POLICY, state.fieldErrors["guaranteePolicyId"])
            assertTrue(state.cancellationMissing)
            assertTrue(state.guaranteeMissing)
        }

    @Test
    fun localValidationRefusesWithoutTheTypedValue() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.startCreate()
            state.code = "código inválido!"
            state.name = " "
            state.description = "x".repeat(1001)
            state.save()
            runCurrent()

            assertTrue(source.planCreates.isEmpty())
            assertEquals(RoomRegistryText.INVALID_CODE, state.fieldErrors["code"])
            assertEquals(RoomRegistryText.REQUIRED, state.fieldErrors["name"])
            assertEquals(RateRegistryText.CHANNEL_REQUIRED, state.fieldErrors["channels"])
            assertEquals(RateRegistryText.ROOM_TYPE_REQUIRED, state.fieldErrors["roomTypeIds"])
            assertEquals(RoomRegistryText.REQUIRED, state.fieldErrors["cancellationPolicyId"])
            assertFalse(state.fieldErrors.values.any { "inválido!" in it })
        }

    @Test
    fun duplicateCodeMarksTheCodeAndKeepsTheForm() =
        runTest {
            val source =
                FakeRateRegistrySource().apply {
                    planFailWith = ApiError.Problem(409, "RATE_PLAN_CODE_ALREADY_IN_USE", null, emptyList())
                }
            val state = state(source)
            state.fillNew("BAR")
            state.save()
            runCurrent()

            assertEquals(
                ApiError.Problem(409, "RATE_PLAN_CODE_ALREADY_IN_USE", null, emptyList()).userMessage,
                state.fieldErrors["code"],
            )
            assertTrue(state.formOpen)
            assertEquals("BAR", state.code)
        }

    @Test
    fun fieldErrorsFromTheServerMarkTheRoomTypes() =
        runTest {
            val refused =
                ApiError.Problem(
                    400,
                    "VALIDATION_FAILED",
                    null,
                    listOf(FieldError("roomTypeIds", "UNKNOWN_ROOM_TYPE", "O tipo de UH informado não existe.")),
                )
            val source = FakeRateRegistrySource().apply { planFailWith = refused }
            val state = state(source)
            state.fillNew()
            state.save()
            runCurrent()

            assertEquals("O tipo de UH informado não existe.", state.fieldErrors["roomTypeIds"])
            assertTrue(state.formOpen)
        }

    @Test
    fun preconditionFailedOffersReloadAndDoesNotRewrite() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.edit(source.plans.first())
            runCurrent()
            source.planFailWith = ApiError.PreconditionFailed(null)
            state.name = "Outro nome"
            state.save()
            runCurrent()

            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.planUpdates.size, "nada é regravado sozinho")

            source.planFailWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            assertFalse(state.formOpen)
            assertNull(state.selected)
        }

    @Test
    fun withoutRatesPlansManageItIsReadOnly() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source, permissions = setOf(RATES_PLANS_READ, RATES_PRICES_MANAGE))
            assertFalse(state.canManage)
            state.startCreate()
            assertFalse(state.formOpen)
            state.edit(source.plans.first())
            state.askToggle(source.plans.first())
            runCurrent()
            assertNull(state.pendingToggle)
            assertEquals(listOf(PLAN_1), source.planOneReads, "quem deriva abre o plano, só leitura")
            assertTrue(source.planCreates.isEmpty())
            assertTrue(source.planToggles.isEmpty())
        }

    @Test
    fun toggleConfirmsThenRereadsAndReactivationRefusalShowsTheCatalogMessage() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.askToggle(source.plans.first())
            assertTrue(source.planToggles.isEmpty(), "pede confirmação antes")
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate:$PLAN_1"), source.planToggles)
            assertEquals(2, source.planReads)
            assertEquals(listOf(PLAN_2), state.activePlans.map { it.id.toString() })

            val refusal = ApiError.Problem(422, "CANCELLATION_POLICY_INACTIVE", null, emptyList())
            source.planFailWith = refusal
            state.showInactive = true
            state.askToggle(source.plans.first())
            state.confirmToggle()
            runCurrent()
            assertEquals(refusal.userMessage, state.message)
            assertEquals(2, source.planReads)
        }
}
