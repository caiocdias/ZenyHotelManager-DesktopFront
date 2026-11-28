package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RevenueGroup
import com.zeny.desktop.core.facade.RoutingCriterion
import com.zeny.desktop.sdk.model.FolioResponse
import com.zeny.desktop.sdk.model.RoutingRuleResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private val ALL_PERMS =
    setOf(
        "billing.folios.read",
        "billing.routing.manage",
        "billing.codes.read",
        "guests.companies.read",
        "billing.folios.manage",
    )

/** Ataques da E07 ao formulário da regra: concorrência, `If-Match`, `Idempotency-Key`, critério e período. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions")
class RoutingFormAtaqueTest {
    private var saved = 0

    private fun source() =
        FakeRoutingSource().apply {
            folios = { listOf(folioOf(), folioOf(id = COMPANY_FOLIO_ID, number = "C-2026-9")) }
        }

    private fun TestScope.form(
        source: FakeRoutingSource,
        permissions: Set<String> = ALL_PERMS,
        ruleId: String? = null,
    ) = RoutingFormState(
        source,
        backgroundScope,
        FOLIO_ID.toString(),
        OWNER_ID.toString(),
        permissions,
        ruleId,
        onSaved = { saved++ },
    ).also {
        it.start()
        runCurrent()
    }

    private fun RoutingFormState.fillValid() {
        chooseTarget(targets.first { it.id == COMPANY_FOLIO_ID.toString() })
        chooseGroup(RevenueGroup.ROOM)
    }

    private val company = CompanyChoice(COMPANY_ID.toString(), "Acme")

    @Test
    fun editDoubleClickSendsOnePut() =
        runTest {
            val late = LateAnswer<RegistryVersion<RoutingRuleResponse>>()
            val source = source().apply { update = { late.await() } }
            val form = form(source, ruleId = RULE_ID.toString())
            form.submit()
            runCurrent()
            form.submit()
            runCurrent()
            assertEquals(1, source.writes.size)
            late.answer(RegistryVersion(ruleOf(), "\"r2\""))
            runCurrent()
            assertEquals(1, saved)
            assertEquals(1, source.writes.size)
        }

    @Test
    fun staleEditReplacesTheChoiceWithAWarningAndTheNextPutUsesTheNewEtag() =
        runTest {
            val source =
                source().apply {
                    update = { throw ApiError.PreconditionFailed(null) }
                    ruleRead =
                        { RegistryVersion(ruleOf(group = RoutingRuleResponse.RevenueGroup.FOOD_BEVERAGE), "\"r8\"") }
                }
            val form = form(source, ruleId = RULE_ID.toString())
            form.chooseGroup(RevenueGroup.LAUNDRY)
            form.submit()
            runCurrent()
            assertEquals(RevenueGroup.FOOD_BEVERAGE, form.group, "o formulário mostra o que o servidor tem")
            assertEquals(RoutingText.STALE, form.message, "a troca não é silenciosa")
            assertEquals(0, saved)
            source.update = { RegistryVersion(ruleOf(), "\"r9\"") }
            form.submit()
            runCurrent()
            assertEquals("\"r8\"", source.writes.last().etag)
            val criterion =
                source.writes
                    .last()
                    .input.criterion
            assertEquals(RoutingCriterion.Group(RevenueGroup.FOOD_BEVERAGE), criterion)
        }

    @Test
    fun rereadFailureAfter412BlocksFurtherSubmitsInsteadOfReusingTheOldEtag() =
        runTest {
            val source = source()
            val form = form(source, ruleId = RULE_ID.toString())
            source.update = { throw ApiError.PreconditionFailed(null) }
            source.ruleRead = { throw ApiError.Network(IOException("sem rede")) }
            form.submit()
            runCurrent()
            assertFalse(form.canSubmit)
            val writes = source.writes.size
            form.submit()
            runCurrent()
            assertEquals(writes, source.writes.size)
        }

    @Test
    fun unknownEditResultRereadsAndWarnsInsteadOfClaimingSuccess() =
        runTest {
            val source = source()
            val form = form(source, ruleId = RULE_ID.toString())
            source.update = { throw ApiError.Network(IOException("caiu")) }
            source.ruleRead = { RegistryVersion(ruleOf(endsOn = "2026-12-31"), "\"r7\"") }
            form.submit()
            runCurrent()
            assertEquals(0, saved)
            assertEquals(RoutingText.UNCONFIRMED_EDIT, form.message)
            assertEquals("31/12/2026", form.endsOnText)
        }

    @Test
    fun editNeverSendsAnotherSourceThanTheOneOfTheForm() =
        runTest {
            val source = source()
            val form = form(source, ruleId = RULE_ID.toString())
            form.submit()
            runCurrent()
            assertEquals(
                FOLIO_ID.toString(),
                source.writes
                    .single()
                    .input.sourceFolioId,
            )
            assertEquals(RULE_ID.toString(), source.writes.single().id)
        }

    @Test
    fun definitiveRefusalThenCorrectedRetryUsesANewKey() =
        runTest {
            val source = source()
            val form = form(source)
            form.fillValid()
            source.create = { throw ApiError.Problem(409, "ROUTING_RULE_OVERLAP", null, emptyList()) }
            form.submit()
            runCurrent()
            assertFalse(form.unconfirmed)
            form.chooseGroup(RevenueGroup.LAUNDRY)
            source.create = { RegistryVersion(ruleOf(), "\"r1\"") }
            form.submit()
            runCurrent()
            assertEquals(2, source.writes.size)
            assertNotEquals(source.writes[0].intent?.key, source.writes[1].intent?.key)
        }

    @Test
    fun unknownResultLocksTheInputsAndRetrySendsTheSameBodyAndKey() =
        runTest {
            val source = source()
            val form = form(source)
            form.fillValid()
            source.create = { throw ApiError.Network(IOException("caiu")) }
            form.submit()
            runCurrent()
            assertTrue(form.unconfirmed)
            form.chooseGroup(RevenueGroup.LAUNDRY)
            form.toggleCode(CODE_ID.toString())
            form.startsOnText = "05/12/2026"
            assertEquals(RevenueGroup.ROOM, form.group, "com resultado desconhecido o critério não muda")
            assertEquals("01/12/2026", form.startsOnText)
            source.create = { RegistryVersion(ruleOf(), "\"r1\"") }
            form.submit()
            runCurrent()
            assertEquals(source.writes[0].input, source.writes[1].input)
            assertEquals(source.writes[0].intent?.key, source.writes[1].intent?.key)
        }

    @Test
    fun openCompanyDoubleClickSendsOneRequestAndSuccessMakesTheNextOpenANewIntent() =
        runTest {
            val late = LateAnswer<FolioResponse>()
            val source = source().apply { open = { late.await() } }
            val form = form(source)
            form.openCompanyFolio(company)
            runCurrent()
            form.openCompanyFolio(company)
            runCurrent()
            assertEquals(1, source.opens.size)
            late.answer(folioOf(id = COMPANY_FOLIO_ID, number = "C-2026-9"))
            runCurrent()
            source.open = { folioOf(id = COMPANY_FOLIO_ID, number = "C-2026-9") }
            form.openCompanyFolio(company)
            runCurrent()
            assertEquals(2, source.opens.size)
            assertNotEquals(source.opens[0].intent.key, source.opens[1].intent.key)
        }

    @Test
    fun openCompanyUnknownResultRetryKeepsKeyAndCompanyEvenIfAnotherIsPassed() =
        runTest {
            val source = source().apply { open = { throw ApiError.Network(IOException("caiu")) } }
            val form = form(source)
            form.openCompanyFolio(company)
            runCurrent()
            assertTrue(form.unconfirmed)
            val other = CompanyChoice("a0000000-0000-0000-0000-0000000000ff", "Outra")
            source.open = { folioOf(id = COMPANY_FOLIO_ID, number = "C-2026-9") }
            form.openCompanyFolio(other)
            runCurrent()
            assertEquals(2, source.opens.size)
            assertEquals(source.opens[0].intent.key, source.opens[1].intent.key)
            assertEquals(source.opens[0].companyId, source.opens[1].companyId)
            assertEquals(OWNER_ID.toString(), source.opens[1].reservationId)
        }

    @Test
    fun openCompanyWithoutFoliosManageDoesNothing() =
        runTest {
            val source = source()
            val form = form(source, permissions = setOf("billing.folios.read", "billing.routing.manage"))
            form.openCompanyFolio(company)
            runCurrent()
            assertTrue(source.opens.isEmpty())
            assertNotNull(form.openHint)
        }

    @Test
    fun endsOnEqualToStartsOnIsAcceptedAndBeforeIsRefusedWithoutNetwork() =
        runTest {
            val source = source()
            val form = form(source)
            form.fillValid()
            form.endsOnText = "30/11/2026"
            assertNotNull(form.endsOnError)
            form.submit()
            runCurrent()
            assertTrue(source.writes.isEmpty())
            form.endsOnText = "01/12/2026"
            assertNull(form.endsOnError)
            form.submit()
            runCurrent()
            assertEquals(
                LocalDate.of(2026, 12, 1),
                source.writes
                    .single()
                    .input.endsOn,
            )
        }

    @Test
    fun garbageDatesAreRefusedWithoutNetwork() =
        runTest {
            val source = source()
            val form = form(source)
            form.fillValid()
            form.endsOnText = "31/02/2026"
            form.submit()
            runCurrent()
            form.endsOnText = ""
            form.startsOnText = "xx"
            form.submit()
            runCurrent()
            form.startsOnText = ""
            form.submit()
            runCurrent()
            assertTrue(source.writes.isEmpty())
        }

    @Test
    fun exactlyFiftyCodesAreSentAndTheFiftyFirstIsRefusedAndNeverSent() =
        runTest {
            val ids =
                (1..51).map {
                    Uuid
                        .parse(
                            "b0000000-0000-0000-0000-${it.toString().padStart(12, '0')}",
                        ).toString()
                }
            val source = source()
            val form = form(source)
            form.chooseTarget(form.targets.first())
            ids.forEach { form.toggleCode(it) }
            assertEquals(50, form.selectedCodes.size)
            assertEquals(RoutingText.TOO_MANY_CODES, form.message)
            form.submit()
            runCurrent()
            val sent =
                source.writes
                    .single()
                    .input.criterion as RoutingCriterion.Codes
            assertEquals(50, sent.ids.size)
            assertFalse(ids.last() in sent.ids)
        }

    @Test
    fun codesCriterionNeverCarriesAGroupAfterSwitchingBackAndForth() =
        runTest {
            val source = source()
            val form = form(source)
            form.chooseTarget(form.targets.first())
            form.chooseGroup(RevenueGroup.ROOM)
            form.toggleCode(CODE_ID.toString())
            form.submit()
            runCurrent()
            assertTrue(
                source.writes
                    .single()
                    .input.criterion is RoutingCriterion.Codes,
            )
        }

    @Test
    fun withoutRoutingManageSubmitSendsNothing() =
        runTest {
            val source = source()
            val form = form(source, permissions = setOf("billing.folios.read"))
            form.fillValid()
            form.submit()
            runCurrent()
            assertTrue(source.writes.isEmpty())
        }

    @Test
    fun deselectingTheLastCodeLeavesNoCriterionAndNothingIsSent() =
        runTest {
            val source = source()
            val form = form(source)
            form.chooseTarget(form.targets.first())
            form.toggleCode(CODE_ID.toString())
            form.toggleCode(CODE_ID.toString())
            form.submit()
            runCurrent()
            assertTrue(source.writes.isEmpty())
            assertNotNull(form.message)
        }
}
