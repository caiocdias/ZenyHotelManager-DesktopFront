package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.RatePlanDerivationDto
import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** As correções da revisão final da E02: concorrência da derivação, perfis de permissão, valor desconhecido. */
@OptIn(ExperimentalCoroutinesApi::class)
class RatePlanRevisionTest {
    private val full = setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE, RATES_PRICES_MANAGE, ROOMS_REGISTRY_READ)

    private fun TestScope.plans(
        source: FakeRateRegistrySource,
        permissions: Set<String> = full,
    ) = RatePlansState(source, backgroundScope, permissions).also { runCurrent() }

    private fun RatePlanDerivationState.fillPercent() {
        type = DerivationType.PERCENT
        baseId = PLAN_1
        valueText = "10"
    }

    @Test
    fun reloadAfterDerivation412LeavesThePlanFormStaleAndSaveSendsNothing() =
        runTest {
            val source = FakeRateRegistrySource()
            val plans = plans(source)
            plans.edit(source.plans[1])
            runCurrent()
            plans.openDerivation()
            val derivation = assertNotNull(plans.derivation)
            source.derivationFailWith = ApiError.PreconditionFailed(null)
            derivation.fillPercent()
            derivation.submit()
            runCurrent()
            source.derivationFailWith = null
            derivation.reload()
            runCurrent()

            assertTrue(plans.staleOffered, "o formulário do plano continua na versão antiga: só Recarregar")
            plans.save()
            runCurrent()
            assertTrue(source.planUpdates.isEmpty(), "nenhum PUT com campos de v1 e ETag de v2")

            derivation.fillPercent()
            derivation.submit()
            runCurrent()
            assertTrue(plans.staleOffered, "a escrita sobre a versão relida também não destrava o formulário")
            plans.save()
            runCurrent()
            assertTrue(source.planUpdates.isEmpty())
        }

    @Test
    fun responseWithoutEtagRereadsAndLeavesTheFormStale() =
        runTest {
            val source = FakeRateRegistrySource().apply { derivationNoEtag = true }
            val plans = plans(source)
            plans.edit(source.plans[1])
            runCurrent()
            plans.openDerivation()
            val derivation = assertNotNull(plans.derivation)
            derivation.fillPercent()
            derivation.submit()
            runCurrent()

            assertEquals(2, source.planOneReads.size, "a edição e a releitura")
            assertEquals("\"p2\"", derivation.version.etag)
            assertTrue(plans.staleOffered)
            plans.save()
            runCurrent()
            assertTrue(source.planUpdates.isEmpty())
        }

    @Test
    fun derivationCannotOpenWhilePlanFormIsStale() =
        runTest {
            val source = FakeRateRegistrySource()
            val plans = plans(source)
            plans.edit(source.plans.first())
            runCurrent()
            source.planFailWith = ApiError.PreconditionFailed(null)
            plans.save()
            runCurrent()
            assertTrue(plans.staleOffered)
            plans.openDerivation()
            assertNull(plans.derivation)
        }

    @Test
    fun pricesManagerWithoutPlansManageOpensThePlanReadOnlyAndDerives() =
        runTest {
            val source = FakeRateRegistrySource()
            val plans = plans(source, setOf(RATES_PLANS_READ, RATES_PRICES_MANAGE, ROOMS_REGISTRY_READ))
            assertFalse(plans.canManage)
            assertTrue(plans.canOpen)
            plans.edit(source.plans[1])
            runCurrent()
            assertTrue(plans.formOpen)
            assertNotNull(plans.selected)
            plans.save()
            runCurrent()
            assertTrue(source.planUpdates.isEmpty())

            plans.openDerivation()
            val derivation = assertNotNull(plans.derivation)
            derivation.fillPercent()
            derivation.submit()
            runCurrent()
            assertEquals(1, source.derivationCalls.size)
        }

    @Test
    fun withoutRoomsRegistryReadTheTypesAreNotReadAndAWarningShowsInPortuguese() =
        runTest {
            val source = FakeRateRegistrySource()
            val plans = plans(source, setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE))
            assertEquals(0, source.roomTypeReads)
            assertEquals(RateRegistryText.NO_ROOM_TYPES_PERMISSION, plans.choiceWarnings["roomTypes"])
            assertEquals(
                "Sem permissão para ver os tipos de UH; peça a quem administra os acessos.",
                RateRegistryText.NO_ROOM_TYPES_PERMISSION,
            )
            assertTrue(plans.cancellationChoices.isNotEmpty(), "as políticas continuam lidas")
            assertTrue(plans.guaranteeChoices.isNotEmpty())
        }

    @Test
    fun oneFailingListDoesNotHideTheOthersAndShowsAWarning() =
        runTest {
            val source =
                FakeRateRegistrySource().apply { cancellationFailWith = ApiError.Network(RuntimeException("x")) }
            val plans = plans(source)
            assertTrue(plans.roomTypeChoices.isNotEmpty())
            assertTrue(plans.guaranteeChoices.isNotEmpty())
            assertTrue(plans.cancellationChoices.isEmpty())
            assertNotNull(plans.choiceWarnings["cancellation"])
            assertNull(plans.choiceWarnings["roomTypes"])
            assertFalse(plans.cancellationMissing, "a falha da leitura não é 'não há política'")
        }

    @Test
    fun unknownChannelOrMealPlanIsLockedAndSaveStaysRefused() =
        runTest {
            val source = FakeRateRegistrySource()
            source.plans[0] = ratePlanResponse(channels = listOf("DIRECT", "XYZ"), mealPlan = "FULL")
            val plans = plans(source)
            plans.edit(source.plans[0])
            runCurrent()
            plans.toggleChannel("XYZ")
            plans.toggleChannel("DIRECT")
            plans.toggleChannel("OTA")
            plans.chooseMealPlan("BREAKFAST")
            assertEquals(listOf("DIRECT", "XYZ"), plans.channels)
            assertEquals("FULL", plans.mealPlan)
            assertTrue(plans.fieldsLocked)
            plans.save()
            runCurrent()
            assertTrue(source.planUpdates.isEmpty())
            assertEquals(RateRegistryText.UNKNOWN_VALUE, plans.fieldErrors["channels"])
        }

    @Test
    fun closingThePlansStateClosesTheOpenDerivation() =
        runTest {
            val source = FakeRateRegistrySource()
            val plans = plans(source)
            plans.edit(source.plans[1])
            runCurrent()
            plans.openDerivation()
            val derivation = assertNotNull(plans.derivation)
            plans.close()
            derivation.fillPercent()
            derivation.submit()
            runCurrent()
            assertNull(plans.derivation)
            assertTrue(source.derivationCalls.isEmpty(), "a derivação fechada não envia")
        }

    @Test
    fun malformedOrMissingDerivationValueIsShownAsUnrecognizedWithoutCrashing() {
        val bar = ratePlanResponse()

        fun plan(dto: RatePlanDerivationDto) = ratePlanResponse(PLAN_2, "PROMO", derivation = dto)
        val bad =
            RatePlanDerivationDto(
                basePlanId = bar.id,
                percent = Option.Some("abc"),
                type = RatePlanDerivationDto.Type.PERCENT,
            )
        val missing = RatePlanDerivationDto(basePlanId = Uuid.parse(PLAN_1), type = RatePlanDerivationDto.Type.AMOUNT)
        assertEquals("Deriva de BAR: regra não reconhecida", RateRegistryText.derivationRule(plan(bad), listOf(bar)))
        assertEquals(
            "Deriva de BAR: regra não reconhecida",
            RateRegistryText.derivationRule(plan(missing), listOf(bar)),
        )
    }
}
