package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RevenueGroup
import com.zeny.desktop.core.facade.RoutingCriterion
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

private const val ROUTING = "billing.routing.manage"
private const val CODES_READ = "billing.codes.read"
private const val COMPANIES_READ = "guests.companies.read"
private const val MANAGE_FOLIOS = "billing.folios.manage"
private const val FOLIO_READ = "billing.folios.read"
private val ALL = setOf(FOLIO_READ, ROUTING, CODES_READ, COMPANIES_READ, MANAGE_FOLIOS)

private fun problem(
    status: Int,
    code: String,
) = ApiError.Problem(status, code, null, emptyList())

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um teste por regra do brief
class RoutingFormStateTest {
    private var saved = 0
    private var closedFolio = 0

    private fun TestScope.form(
        source: FakeRoutingSource,
        permissions: Set<String> = ALL,
        ruleId: String? = null,
    ) = RoutingFormState(
        source,
        backgroundScope,
        FOLIO_ID.toString(),
        OWNER_ID.toString(),
        permissions,
        ruleId,
        onSaved = { saved++ },
        onFolioClosed = { closedFolio++ },
    ).also {
        it.start()
        runCurrent()
    }

    private fun RoutingFormState.fillValid() {
        chooseTarget(targets.first { it.id == COMPANY_FOLIO_ID.toString() })
        chooseGroup(RevenueGroup.ROOM)
    }

    private fun source() =
        FakeRoutingSource().apply {
            folios = { listOf(folioOf(), folioOf(id = COMPANY_FOLIO_ID, number = "C-2026-9")) }
        }

    @Test
    fun startOffersTheOtherOpenFoliosOfTheReservationAndTodayAsStart() =
        runTest {
            val form = form(source())

            assertEquals(listOf("C-2026-9"), form.targets.map { it.number })
            assertEquals("01/12/2026", form.startsOnText)
            assertEquals("", form.endsOnText)
        }

    @Test
    fun groupAndCodesAreExclusive() =
        runTest {
            val form = form(source())

            form.chooseGroup(RevenueGroup.ROOM)
            form.toggleCode(CODE_ID.toString())
            assertNull(form.group)
            assertEquals(setOf(CODE_ID.toString()), form.selectedCodes)

            form.chooseGroup(RevenueGroup.LAUNDRY)
            assertEquals(RevenueGroup.LAUNDRY, form.group)
            assertTrue(form.selectedCodes.isEmpty())
        }

    @Test
    fun noCriterionIsRefusedWithoutNetwork() =
        runTest {
            val source = source()
            val form = form(source)
            form.chooseTarget(form.targets.first())

            form.submit()
            runCurrent()

            assertTrue(source.writes.isEmpty())
            assertNotNull(form.message)
        }

    @Test
    fun noTargetIsRefusedWithoutNetwork() =
        runTest {
            val source = source()
            val form = form(source)
            form.chooseGroup(RevenueGroup.ROOM)

            form.submit()
            runCurrent()

            assertTrue(source.writes.isEmpty())
            assertNotNull(form.message)
        }

    @Test
    fun endBeforeStartIsRefusedInTheField() =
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
        }

    @Test
    fun invalidStartIsRefusedInTheField() =
        runTest {
            val form = form(source())
            form.startsOnText = "31/02/2026"
            assertNotNull(form.startsOnError)
            form.startsOnText = ""
            assertNotNull(form.startsOnError)
        }

    @Test
    fun moreThanFiftyCodesIsRefused() =
        runTest {
            val ids = List(51) { Uuid.parse("b0000000-0000-0000-0000-${(1000 + it).toString().padStart(12, '0')}") }
            val source =
                source().apply { codes = { ids.mapIndexed { i, id -> codeOf(id = id, code = "C$i") } } }
            val form = form(source)

            ids.forEach { form.toggleCode(it.toString()) }

            assertEquals(50, form.selectedCodes.size)
            assertNotNull(form.message)
        }

    @Test
    fun submitSendsTheCriterionAndThePeriod() =
        runTest {
            val source = source()
            val form = form(source)
            form.chooseTarget(form.targets.first())
            form.toggleCode(CODE_ID.toString())
            form.endsOnText = "05/12/2026"

            form.submit()
            runCurrent()

            val input = source.writes.single().input
            assertEquals(FOLIO_ID.toString(), input.sourceFolioId)
            assertEquals(COMPANY_FOLIO_ID.toString(), input.targetFolioId)
            assertEquals(RoutingCriterion.Codes(listOf(CODE_ID.toString())), input.criterion)
            assertEquals(LocalDate.of(2026, 12, 1), input.startsOn)
            assertEquals(LocalDate.of(2026, 12, 5), input.endsOn)
            assertEquals(1, saved)
            assertTrue(form.saved)
        }

    @Test
    fun overlapCycleAndClosedFoliosShowThePortugueseMessage() =
        runTest {
            val texts =
                mapOf(
                    problem(409, "ROUTING_RULE_OVERLAP") to "A regra de roteamento se sobrepõe a outra.",
                    problem(422, "ROUTING_RULE_CYCLE") to "A regra de roteamento criaria um ciclo.",
                    problem(409, "FOLIO_CLOSED") to "A conta já está fechada.",
                    problem(409, "ROUTING_TARGET_CLOSED") to "A conta de destino do roteamento está fechada.",
                )
            texts.forEach { (error, text) ->
                val source = source().apply { create = { throw error } }
                val form = form(source)
                form.fillValid()

                form.submit()
                runCurrent()

                assertEquals(text, form.message)
                assertFalse(form.saved)
                assertTrue(form.canSubmit, "o formulário fica para corrigir")
                assertFalse(form.unconfirmed)
                assertEquals(RevenueGroup.ROOM, form.group)
            }
        }

    @Test
    fun closedSourceFolioTellsThePanel() =
        runTest {
            val source = source().apply { create = { throw problem(409, "FOLIO_CLOSED") } }
            val form = form(source)
            form.fillValid()

            form.submit()
            runCurrent()

            assertEquals(1, closedFolio)
        }

    @Test
    fun doubleClickSendsOneRequest() =
        runTest {
            val late = LateAnswer<RegistryVersion<RoutingRuleResponse>>()
            val source = source().apply { create = { late.await() } }
            val form = form(source)
            form.fillValid()

            form.submit()
            runCurrent()
            form.submit()
            runCurrent()

            assertEquals(1, source.writes.size)
            assertTrue(form.busy)
            late.answer(RegistryVersion(ruleOf(), "\"r1\""))
            runCurrent()
            assertEquals(1, saved)
        }

    @Test
    fun unknownResultRetryReusesTheIdempotencyKey() =
        runTest {
            var fail = true
            val source =
                source().apply {
                    create = {
                        if (fail) throw ApiError.Network(IOException("caiu")) else RegistryVersion(ruleOf(), "\"r1\"")
                    }
                }
            val form = form(source)
            form.fillValid()

            form.submit()
            runCurrent()
            assertTrue(form.unconfirmed)
            fail = false
            form.submit()
            runCurrent()

            assertEquals(2, source.writes.size)
            assertEquals(source.writes[0].intent?.key, source.writes[1].intent?.key)
            assertTrue(form.saved)
        }

    @Test
    fun definitiveRefusalMakesTheNextAttemptANewIntent() =
        runTest {
            var fail = true
            val source =
                source().apply {
                    create =
                        { if (fail) throw problem(409, "ROUTING_RULE_OVERLAP") else RegistryVersion(ruleOf(), "\"r\"") }
                }
            val form = form(source)
            form.fillValid()

            form.submit()
            runCurrent()
            fail = false
            form.submit()
            runCurrent()

            assertNotEquals(source.writes[0].intent?.key, source.writes[1].intent?.key)
        }

    @Test
    fun editSendsTheReadVersionAndKeepsTheSource() =
        runTest {
            val source = source().apply { ruleRead = { RegistryVersion(ruleOf(endsOn = "2026-12-09"), "\"r7\"") } }
            val form = form(source, ruleId = RULE_ID.toString())

            assertEquals(RevenueGroup.ROOM, form.group)
            assertEquals(COMPANY_FOLIO_ID.toString(), form.target?.id)
            assertEquals("09/12/2026", form.endsOnText)
            form.endsOnText = ""
            form.submit()
            runCurrent()

            val write = source.writes.single()
            assertEquals(RULE_ID.toString(), write.id)
            assertEquals("\"r7\"", write.etag)
            assertEquals(FOLIO_ID.toString(), write.input.sourceFolioId)
            assertNull(write.input.endsOn)
        }

    @Test
    fun preconditionFailedRereadsTheRule() =
        runTest {
            val source =
                source().apply {
                    update = { throw ApiError.PreconditionFailed(null) }
                    ruleRead = { RegistryVersion(ruleOf(endsOn = "2026-12-20"), "\"r8\"") }
                }
            val form = form(source, ruleId = RULE_ID.toString())
            val before = source.ruleReads

            form.submit()
            runCurrent()

            assertEquals(before + 1, source.ruleReads)
            assertEquals("20/12/2026", form.endsOnText)
            assertTrue(form.message.orEmpty().contains("relid"))
            assertTrue(form.canSubmit)
            source.update = { RegistryVersion(ruleOf(), "\"r9\"") }
            form.submit()
            runCurrent()
            assertEquals("\"r8\"", source.writes.last().etag)
        }

    @Test
    fun withoutCodesReadTheFormExplainsWhy() =
        runTest {
            val form = form(source(), permissions = setOf(FOLIO_READ, ROUTING))

            assertTrue(form.codes.isEmpty())
            assertNotNull(form.codesHint)
        }

    @Test
    fun openCompanyFolioSendsReservationOwnerAndBecomesTheTarget() =
        runTest {
            val source = source()
            val form = form(source)

            form.openCompanyFolio(
                com.zeny.desktop.core.facade
                    .CompanyChoice(COMPANY_ID.toString(), "Acme"),
            )
            runCurrent()

            val call = source.opens.single()
            assertEquals(OWNER_ID.toString(), call.reservationId)
            assertEquals(COMPANY_ID.toString(), call.companyId)
            assertEquals(COMPANY_FOLIO_ID.toString(), form.target?.id)
        }

    @Test
    fun openCompanyFolioDoubleClickAndRetryKeepOneIntent() =
        runTest {
            var fail = true
            val source =
                source().apply {
                    open = {
                        if (fail) throw ApiError.Network(IOException("caiu")) else folioOf(id = COMPANY_FOLIO_ID)
                    }
                }
            val form = form(source)
            val company =
                com.zeny.desktop.core.facade
                    .CompanyChoice(COMPANY_ID.toString(), "Acme")

            form.openCompanyFolio(company)
            form.openCompanyFolio(company)
            runCurrent()
            assertEquals(1, source.opens.size)
            fail = false
            form.openCompanyFolio(company)
            runCurrent()

            assertEquals(2, source.opens.size)
            assertEquals(source.opens[0].intent.key, source.opens[1].intent.key)
        }

    @Test
    fun unknownOpenResultOffersOnlyTheOriginalCompanyAgain() =
        runTest {
            val source =
                source().apply { open = { throw ApiError.Network(IOException("caiu")) } }
            val form = form(source)
            val first = CompanyChoice(COMPANY_ID.toString(), "Acme")
            val other = CompanyChoice(OTHER_COMPANY_ID.toString(), "Viagens Sul")

            form.openCompanyFolio(first)
            runCurrent()

            assertEquals(first, form.openRetry)
            assertTrue(form.canOpenFor(first))
            assertFalse(form.canOpenFor(other))
        }

    @Test
    fun unknownCreateResultBlocksOpeningAnotherCompanyFolio() =
        runTest {
            val source = source().apply { create = { throw ApiError.Network(IOException("caiu")) } }
            val form = form(source)
            form.fillValid()
            form.submit()
            runCurrent()
            assertTrue(form.unconfirmed)

            form.openCompanyFolio(CompanyChoice(COMPANY_ID.toString(), "Acme"))
            runCurrent()

            assertTrue(source.opens.isEmpty())
            assertEquals(COMPANY_FOLIO_ID.toString(), form.target?.id)
        }

    @Test
    fun openedCompanyFolioIsReportedAndTheButtonStops() =
        runTest {
            val source = source()
            val form = form(source)
            val company = CompanyChoice(COMPANY_ID.toString(), "Acme")

            form.openCompanyFolio(company)
            runCurrent()

            assertEquals("Conta C-2026-9 aberta para Acme.", form.openedNotice)
            assertFalse(form.canOpenFor(company), "o botão fica desligado depois de aberta a conta")
        }

    @Test
    fun reservationFoliosFailureIsShownAndCanBeRetried() =
        runTest {
            val source = source().apply { folios = { throw problem(500, "INTERNAL_ERROR") } }
            val form = form(source)

            assertNotNull(form.targetsError)
            assertTrue(form.targets.isEmpty())

            source.folios = { listOf(folioOf(), folioOf(id = COMPANY_FOLIO_ID, number = "C-2026-9")) }
            form.retryTargets()
            runCurrent()

            assertNull(form.targetsError)
            assertEquals(listOf("C-2026-9"), form.targets.map { it.number })
        }

    @Test
    fun withoutFolioManageThereIsNoOpenCompanyFolio() =
        runTest {
            val form = form(source(), permissions = setOf(FOLIO_READ, ROUTING, COMPANIES_READ))

            assertFalse(form.canOpenCompanyFolio)
        }
}
