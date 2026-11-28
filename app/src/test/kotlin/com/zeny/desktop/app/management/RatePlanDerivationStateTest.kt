package com.zeny.desktop.app.management

import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.DerivationInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.RatePlanDerivationDto
import com.zeny.desktop.sdk.model.RatePlanResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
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

@OptIn(ExperimentalCoroutinesApi::class)
class RatePlanDerivationStateTest {
    private val manage = setOf(RATES_PLANS_READ, RATES_PRICES_MANAGE)
    private val adopted = mutableListOf<RegistryVersion<RatePlanResponse>>()
    private val rereads = mutableListOf<RegistryVersion<RatePlanResponse>>()

    private fun TestScope.state(
        source: FakeRateRegistrySource,
        permissions: Set<String> = manage,
        plan: RatePlanResponse = source.plans[1],
        approve: suspend (ApprovableAction<RatePlanResponse>) -> ApiResponse<RatePlanResponse>? = { it.run(null) },
    ) = RatePlanDerivationState(
        source,
        backgroundScope,
        permissions,
        RegistryVersion(plan, "\"read-1\""),
        { source.plans },
        approve,
        { adopted += it },
    ).also {
        it.onReread = { read -> rereads += read }
        runCurrent()
    }

    private fun RatePlanDerivationState.percent(
        text: String,
        base: String = PLAN_1,
    ) {
        type = DerivationType.PERCENT
        baseId = base
        valueText = text
    }

    private fun RatePlanDerivationState.amount(
        text: String,
        perPerson: Boolean = true,
    ) {
        type = DerivationType.AMOUNT
        baseId = PLAN_1
        valueText = text
        this.perPerson = perPerson
    }

    @Test
    fun percentIsSentAsContractDecimalWithTheReadEtag() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.percent("12,5")
            state.submit()
            runCurrent()

            val call = source.derivationCalls.single()
            assertEquals(PLAN_2, call.id)
            assertEquals("\"read-1\"", call.etag)
            assertEquals(DerivationInput.Percent(PLAN_1, "12.5"), call.input)
            assertNull(call.token)
            assertEquals("\"d1\"", state.version.etag, "a resposta vira a nova versão")
            assertEquals(state.version, adopted.single())
            assertFalse(state.busy)
        }

    @Test
    fun amountIsSentPerPersonOrPerRoom() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.amount("-1.000.000,00", perPerson = false)
            state.submit()
            runCurrent()
            assertEquals(DerivationInput.Amount(PLAN_1, "-1000000.00", false), source.derivationCalls.single().input)
        }

    @Test
    fun percentParsingAcceptsAndRefusesLocally() =
        runTest {
            assertEquals("12.5", DerivationNumbers.percent("12,5"))
            assertEquals("-10", DerivationNumbers.percent("-10"))
            assertEquals("-99.9999", DerivationNumbers.percent("-99,9999"))
            assertNull(DerivationNumbers.percent("-100"))
            assertNull(DerivationNumbers.percent("-100,0"))
            assertNull(DerivationNumbers.percent("1,23456"))
            assertNull(DerivationNumbers.percent("abc"))
            assertNull(DerivationNumbers.percent(""))
        }

    @Test
    fun amountParsingAcceptsAndRefusesLocally() =
        runTest {
            assertEquals("-1000000.00", DerivationNumbers.amount("-1.000.000,00"))
            assertEquals("1000000.00", DerivationNumbers.amount("1.000.000,00"))
            assertEquals("20", DerivationNumbers.amount("20"))
            assertEquals("-0.5", DerivationNumbers.amount("-0,5"))
            assertNull(DerivationNumbers.amount("1.000.000,01"))
            assertNull(DerivationNumbers.amount("-1.000.000,01"))
            assertNull(DerivationNumbers.amount("10,123"))
            assertNull(DerivationNumbers.amount("1.00,00"))
            assertNull(DerivationNumbers.amount("x"))
        }

    @Test
    fun leadingZeroThousandsIsRefused() =
        runTest {
            assertNull(DerivationNumbers.amount("0.500"))
            assertNull(DerivationNumbers.amount("-0.500,00"))
            assertNull(DerivationNumbers.amount("00.500"))
            assertEquals("1500", DerivationNumbers.amount("1.500"))
            assertEquals("0.50", DerivationNumbers.amount("0,50"))
            assertEquals("500", DerivationNumbers.amount("500"))

            val source = FakeRateRegistrySource()
            val state = state(source)
            state.amount("0.500")
            state.submit()
            runCurrent()
            assertTrue(source.derivationCalls.isEmpty())
            assertEquals(RateRegistryText.INVALID_AMOUNT, state.fieldErrors.getValue("value"))
        }

    @Test
    fun invalidValueNeverGoesToTheNetworkAndDoesNotEchoTheTypedText() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.percent("-100")
            state.submit()
            runCurrent()
            assertTrue(source.derivationCalls.isEmpty())
            val shown = state.fieldErrors.getValue("value")
            assertTrue("-100" !in shown, shown)

            state.amount("1.000.000,01")
            state.submit()
            runCurrent()
            assertTrue(source.derivationCalls.isEmpty())
            assertTrue("1.000.000,01" !in state.fieldErrors.getValue("value"))
        }

    @Test
    fun ownPlanIsNotOfferedAsBaseAndBaseIsRequired() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            assertEquals(listOf(PLAN_1), state.baseChoices.map { it.id.toString() })
            state.type = DerivationType.PERCENT
            state.valueText = "10"
            state.submit()
            runCurrent()
            assertTrue(source.derivationCalls.isEmpty())
            assertNotNull(state.fieldErrors["basePlanId"])
        }

    @Test
    fun withoutPermissionNothingIsSentAndCannotManage() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source, permissions = setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE))
            assertFalse(state.canManage)
            state.percent("10")
            state.submit()
            state.askRemove()
            state.confirmRemove()
            runCurrent()
            assertTrue(source.derivationCalls.isEmpty())
        }

    @Test
    fun existingDerivationFillsTheForm() =
        runTest {
            val source = FakeRateRegistrySource()
            val derived =
                ratePlanResponse(
                    PLAN_2,
                    "PROMO",
                    "Promocional",
                    derivation =
                        RatePlanDerivationDto(
                            amount = Option.Some("20.00"),
                            basePlanId = Uuid.parse(PLAN_1),
                            perPerson = Option.Some(false),
                            type = RatePlanDerivationDto.Type.AMOUNT,
                        ),
                )
            val state = state(source, plan = derived)
            assertEquals(DerivationType.AMOUNT, state.type)
            assertEquals(PLAN_1, state.baseId)
            assertEquals("20,00", state.valueText)
            assertFalse(state.perPerson)
            assertTrue(state.hasDerivation)
        }

    @Test
    fun removeAsksConfirmationThenSendsIfMatch() =
        runTest {
            val source = FakeRateRegistrySource()
            val derived =
                ratePlanResponse(
                    PLAN_2,
                    "PROMO",
                    derivation =
                        RatePlanDerivationDto(
                            basePlanId = Uuid.parse(PLAN_1),
                            percent = Option.Some("-10"),
                            type = RatePlanDerivationDto.Type.PERCENT,
                        ),
                )
            val state = state(source, plan = derived)
            state.askRemove()
            assertTrue(state.removeAsked)
            state.cancelRemove()
            runCurrent()
            assertTrue(source.derivationCalls.isEmpty())

            state.askRemove()
            state.confirmRemove()
            runCurrent()
            val call = source.derivationCalls.single()
            assertEquals("\"read-1\"", call.etag)
            assertNull(call.input)
            assertFalse(state.removeAsked)
            assertEquals(1, adopted.size)
        }

    @Test
    fun approvalRequiredRetriesWithTokenAndSameEtag() =
        runTest {
            val source = FakeRateRegistrySource().apply { derivationNeedsApproval = true }
            val coordinator = ApprovalCoordinator({ _, _ -> "tok" }, emptyFlow(), backgroundScope)
            val state = state(source, approve = coordinator::run)
            state.percent("-10")
            state.submit()
            runCurrent()
            assertNotNull(coordinator.dialog, "o diálogo de aprovação abre")
            coordinator.login = "gerente"
            coordinator.pin = "1234"
            coordinator.reason = "Promoção"
            coordinator.confirm()
            runCurrent()

            assertEquals(listOf<String?>(null, "tok"), source.derivationCalls.map { it.token })
            assertEquals(setOf("\"read-1\""), source.derivationCalls.map { it.etag }.toSet())
            assertEquals(1, adopted.size)
            assertFalse(state.busy)
        }

    @Test
    fun cancellingApprovalSendsNothing() =
        runTest {
            val source = FakeRateRegistrySource().apply { derivationNeedsApproval = true }
            val coordinator = ApprovalCoordinator({ _, _ -> "tok" }, emptyFlow(), backgroundScope)
            val state = state(source, approve = coordinator::run)
            state.percent("-10")
            state.submit()
            runCurrent()
            coordinator.cancel()
            runCurrent()

            assertEquals(listOf<String?>(null), source.derivationCalls.map { it.token })
            assertTrue(adopted.isEmpty())
            assertEquals("-10", state.valueText.replace(',', '.'), "o formulário é mantido")
            assertEquals(PLAN_1, state.baseId)
            assertFalse(state.busy)
            assertNull(state.message)
        }

    @Test
    fun staleVersionOffersReloadAndReloadAdoptsTheFreshRead() =
        runTest {
            val source = FakeRateRegistrySource().apply { derivationFailWith = ApiError.PreconditionFailed(null) }
            val state = state(source)
            state.percent("10")
            state.submit()
            runCurrent()
            assertTrue(state.staleOffered)
            assertEquals(ApiError.PreconditionFailed(null).userMessage, state.message)
            state.submit()
            runCurrent()
            assertEquals(1, source.derivationCalls.size, "nada é regravado antes de recarregar")

            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            assertEquals(listOf(PLAN_2), source.planOneReads)
            assertEquals("\"p1\"", state.version.etag)
            assertEquals(1, rereads.size, "a releitura não adianta o ETag do formulário")
            assertTrue(adopted.isEmpty())
        }

    @Test
    fun catalogRefusalsAreShownInPortuguese() =
        runTest {
            listOf(
                "RATE_PLAN_DERIVATION_CYCLE",
                "RATE_PLAN_DERIVATION_TOO_DEEP",
                "RATE_PLAN_HAS_PRICES",
            ).forEach { code ->
                val failure = ApiError.Problem(422, code, null, emptyList())
                val source = FakeRateRegistrySource().apply { derivationFailWith = failure }
                val state = state(source)
                state.percent("10")
                state.submit()
                runCurrent()
                assertEquals(failure.userMessage, state.message)
                assertTrue(code !in state.message.orEmpty(), "sem code cru: ${state.message}")
                assertTrue(adopted.isEmpty())
                assertEquals("10", state.valueText, "o formulário mantém o digitado")
            }
        }

    @Test
    fun oneSubmitAtATime() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.percent("10")
            state.submit()
            state.submit()
            runCurrent()
            assertEquals(1, source.derivationCalls.size)
        }

    @Test
    fun ruleTextIsShownInPortugueseForTheList() {
        val bar = ratePlanResponse()

        fun plan(dto: RatePlanDerivationDto) = ratePlanResponse(PLAN_2, "PROMO", derivation = dto)
        val percent =
            RatePlanDerivationDto(
                basePlanId = bar.id,
                percent = Option.Some("-10"),
                type = RatePlanDerivationDto.Type.PERCENT,
            )
        val amount =
            RatePlanDerivationDto(
                amount = Option.Some("20.00"),
                basePlanId = bar.id,
                perPerson = Option.Some(true),
                type = RatePlanDerivationDto.Type.AMOUNT,
            )
        val rooms = amount.copy(amount = Option.Some("-5.50"), perPerson = Option.Some(false))
        val all = listOf(bar)
        assertEquals("Deriva de BAR: −10%", RateRegistryText.derivationRule(plan(percent), all))
        assertEquals("Deriva de BAR: + R$ 20,00 por pessoa", RateRegistryText.derivationRule(plan(amount), all))
        assertEquals("Deriva de BAR: − R$ 5,50 por UH", RateRegistryText.derivationRule(plan(rooms), all))
        assertNull(RateRegistryText.derivationRule(bar, all))
        assertEquals("Deriva de outro plano: −10%", RateRegistryText.derivationRule(plan(percent), emptyList()))
    }

    @Test
    fun derivationOfTheOpenPlanFeedsTheListAndTheNextSave() =
        runTest {
            val source = FakeRateRegistrySource()
            val plans =
                RatePlansState(
                    source,
                    backgroundScope,
                    setOf(RATES_PLANS_MANAGE, RATES_PRICES_MANAGE, ROOMS_REGISTRY_READ),
                ).also { runCurrent() }
            plans.edit(source.plans[1])
            runCurrent()
            plans.openDerivation()
            val derivation = assertNotNull(plans.derivation)
            derivation.percent("-10")
            derivation.submit()
            runCurrent()

            assertEquals("Deriva de BAR: \u221210%", plans.ruleOf(plans.items.single { it.code == "PROMO" }))
            assertEquals("\"d1\"", plans.selected?.etag)
            plans.save()
            runCurrent()
            assertEquals("\"d1\"", source.planUpdates.single().second, "o PUT leva o ETag da derivação")

            plans.closeDerivation()
            assertNull(plans.derivation)
        }

    @Test
    fun withoutPricesPermissionTheDerivationCannotBeOpened() =
        runTest {
            val source = FakeRateRegistrySource()
            val plans = RatePlansState(source, backgroundScope, setOf(RATES_PLANS_MANAGE)).also { runCurrent() }
            plans.edit(source.plans[1])
            runCurrent()
            assertFalse(plans.canDerive)
            plans.openDerivation()
            assertNull(plans.derivation)
        }
}
