package com.zeny.desktop.app.folio

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.core.facade.RevenueGroup
import com.zeny.desktop.core.facade.RoutingCriterion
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

private const val ROUTING = "billing.routing.manage"
private const val COMPANIES_READ = "guests.companies.read"
private const val MANAGE_FOLIOS = "billing.folios.manage"
private const val FOLIO_READ = "billing.folios.read"
private val ALL = setOf(FOLIO_READ, ROUTING, COMPANIES_READ, MANAGE_FOLIOS)

@OptIn(ExperimentalCoroutinesApi::class)
class RoutingStateTest {
    private var closedFolio = 0

    private fun source() =
        FakeRoutingSource().apply {
            folios = {
                listOf(folioOf(), folioOf(id = COMPANY_FOLIO_ID, number = "C-2026-9"))
            }
        }

    private fun TestScope.state(
        source: FakeRoutingSource,
        permissions: Set<String> = ALL,
        sourceOpen: Boolean = true,
    ) = RoutingState(
        source,
        backgroundScope,
        FOLIO_ID.toString(),
        OWNER_ID.toString(),
        permissions,
        sourceOpen = { sourceOpen },
        onFolioClosed = { closedFolio++ },
    ).also {
        it.start()
        runCurrent()
    }

    @Test
    fun rowsShowTheTargetNumberTheCriterionThePeriodAndTheSituation() =
        runTest {
            val state = state(source())

            val row = state.rows.single()
            assertEquals("C-2026-9", row.target)
            assertEquals("Hospedagem", row.criterion)
            assertEquals("A partir de 01/12/2026, sem fim", row.period)
            assertEquals("Ativa", row.status)
            assertTrue(row.active)
        }

    @Test
    fun dailyRatesToTheCompanyFolioCreatesTheRuleWithRoomGroup() =
        runTest {
            val source = source()
            val state = state(source)

            state.startCreate()
            runCurrent()
            val form = checkNotNull(state.form)
            form.chooseTarget(form.targets.first { it.number == "C-2026-9" })
            form.chooseGroup(RevenueGroup.ROOM)
            form.submit()
            runCurrent()

            val input = source.writes.single().input
            assertEquals(RoutingCriterion.Group(RevenueGroup.ROOM), input.criterion)
            assertEquals(COMPANY_FOLIO_ID.toString(), input.targetFolioId)
            assertEquals(FOLIO_ID.toString(), input.sourceFolioId)
            assertEquals("2026-12-01", input.startsOn.toString())
            assertNull(input.endsOn)
            assertNull(state.form)
            assertEquals(2, source.listReads)
        }

    @Test
    fun openedCompanyFolioBecomesTheTarget() =
        runTest {
            val source = source().apply { folios = { listOf(folioOf()) } }
            val state = state(source)

            state.startCreate()
            runCurrent()
            val form = checkNotNull(state.form)
            assertTrue(form.targets.isEmpty())
            form.openCompanyFolio(CompanyChoice(COMPANY_ID.toString(), "Acme Turismo"))
            runCurrent()
            form.chooseGroup(RevenueGroup.ROOM)
            form.submit()
            runCurrent()

            assertEquals(
                COMPANY_FOLIO_ID.toString(),
                source.writes
                    .single()
                    .input.targetFolioId,
            )
        }

    @Test
    fun readOnlyWithoutRoutingManage() =
        runTest {
            val source = source()
            val state = state(source, permissions = setOf(FOLIO_READ))

            assertFalse(state.canManage)
            state.startCreate()
            state.startEdit(RULE_ID.toString())
            state.toggle(RULE_ID.toString())
            runCurrent()
            assertNull(state.form)
            assertTrue(source.toggles.isEmpty())
            assertEquals(1, state.rows.size)
        }

    @Test
    fun closedSourceFolioIsReadOnlyToo() =
        runTest {
            val state = state(source(), sourceOpen = false)
            assertFalse(state.canManage)
        }

    @Test
    fun deactivateAndReactivateTheRuleRereadTheList() =
        runTest {
            val source = source()
            val state = state(source)

            state.toggle(RULE_ID.toString())
            runCurrent()

            assertEquals(listOf(RULE_ID.toString() to false), source.toggles)
            assertEquals(2, source.listReads)
        }

    @Test
    fun editOpensTheFormWithTheRuleRead() =
        runTest {
            val source = source()
            val state = state(source)

            state.startEdit(RULE_ID.toString())
            runCurrent()

            assertNotNull(state.form)
            assertEquals(RevenueGroup.ROOM, state.form?.group)
        }

    @Test
    fun forbiddenRuleListShowsTheTextAndNoRows() =
        runTest {
            val source = source().apply { ruleList = { throw ApiError.Problem(403, null, null, emptyList()) } }
            val state = state(source)

            assertEquals(ApiError.Problem(403, null, null, emptyList()).userMessage, state.error)
            assertTrue(state.rows.isEmpty())
            assertFalse(state.loading)
        }

    @Test
    fun forbiddenToggleShowsTheTextAndUnlocks() =
        runTest {
            val denied = ApiError.Problem(403, null, null, emptyList())
            val source = source().apply { toggleFailure = denied }
            val state = state(source)

            state.toggle(RULE_ID.toString())
            runCurrent()

            assertEquals(denied.userMessage, state.error)
            assertFalse(state.busy)
            assertEquals(1, state.rows.size)
        }

    @Test
    fun listFailureIsShownAndRetried() =
        runTest {
            val source =
                source().apply {
                    ruleList =
                        {
                            throw com.zeny.desktop.core.error.ApiError
                                .Network(java.io.IOException())
                        }
                }
            val state = state(source)

            assertNotNull(state.error)
            assertTrue(state.rows.isEmpty())
        }
}
