package com.zeny.desktop.app.folio

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.FolioOwnerDto
import kotlin.test.Test
import kotlin.test.assertEquals

private const val READ = "billing.folios.read"
private const val ROUTING = "billing.routing.manage"
private const val MANAGE = "billing.folios.manage"
private const val COMPANIES = "guests.companies.read"

/** "Roteamento" no painel real da conta de uma reserva e o diálogo dele. */
@OptIn(ExperimentalTestApi::class)
class FolioRoutingScreenTest {
    private fun wiring(
        folios: FakeFolioSource,
        routing: RoutingSource?,
        permissions: Set<String>,
    ) = FolioWiring(folios, permissions, { it.run(null) }, null, null, routing = routing)

    private fun routing() =
        FakeRoutingSource().apply {
            folios = { listOf(folioOf(), folioOf(id = COMPANY_FOLIO_ID, number = "C-2026-9")) }
        }

    private fun ComposeUiTest.panel(
        folios: FakeFolioSource,
        routing: RoutingSource?,
        permissions: Set<String>,
    ) {
        setContent {
            val scope = rememberCoroutineScope()
            val state =
                remember {
                    FolioState(wiring(folios, routing, permissions), scope, "$FOLIO_ID").also { it.start() }
                }
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme { FolioPanel(state) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun buttonOnlyOnReservationFoliosWithTheRoutingPort() =
        runComposeUiTest {
            val reservation = FakeFolioSource().apply { folio = { folioOf() } }
            panel(reservation, routing(), setOf(READ))
            onNodeWithTag("folio-routing").assertExists()
        }

    @Test
    fun noButtonOnAFolioThatIsNotOfAReservation() =
        runComposeUiTest {
            val group = FakeFolioSource().apply { folio = { folioOf(ownerType = FolioOwnerDto.Type.GROUP) } }
            panel(group, routing(), setOf(READ))
            onNodeWithTag("folio-routing").assertDoesNotExist()
        }

    @Test
    fun noButtonWithoutTheRoutingPortOrTheReadPermission() =
        runComposeUiTest {
            val folios = FakeFolioSource().apply { folio = { folioOf() } }
            panel(folios, null, setOf(READ))
            onNodeWithTag("folio-routing").assertDoesNotExist()
        }

    @Test
    fun readOnlyDialogListsTheRulesWithoutWriteButtons() =
        runComposeUiTest {
            panel(FakeFolioSource(), routing(), setOf(READ))
            click("folio-routing")

            onNodeWithTag("routing-row-0").assertTextContains("C-2026-9", substring = true)
            onNodeWithTag("routing-row-0").assertTextContains("Hospedagem", substring = true)
            onNodeWithTag("routing-create").assertDoesNotExist()
            onNodeWithTag("routing-toggle-0").assertDoesNotExist()
            onNodeWithTag("routing-edit-0").assertDoesNotExist()
        }

    @Test
    fun managerCreatesTheDailyRatesRuleThroughTheDialog() =
        runComposeUiTest {
            val routing = routing()
            panel(FakeFolioSource(), routing, setOf(READ, ROUTING, MANAGE, COMPANIES))
            click("folio-routing")

            click("routing-create")
            click("routing-target-0")
            click("routing-group-ROOM")
            click("routing-submit")

            assertEquals(1, routing.writes.size)
            assertEquals(
                "2026-12-01",
                routing.writes
                    .single()
                    .input.startsOn
                    .toString(),
            )
            onNodeWithTag("routing-form").assertDoesNotExist()
        }

    @Test
    fun openedCompanyFolioIsAnnouncedAndTheCompanyButtonsStop() =
        runComposeUiTest {
            val routing = routing()
            panel(FakeFolioSource(), routing, setOf(READ, ROUTING, MANAGE, COMPANIES))
            click("folio-routing")
            click("routing-create")

            click("routing-open-company-0")

            onNodeWithTag("routing-opened").assertTextContains("Acme Turismo", substring = true)
            click("routing-open-company-0")
            assertEquals(1, routing.opens.size)
        }

    @Test
    fun deactivateGoesThroughTheRowButton() =
        runComposeUiTest {
            val routing = routing()
            panel(FakeFolioSource(), routing, setOf(READ, ROUTING))
            click("folio-routing")

            onNodeWithTag("routing-dialog").performScrollToNode(hasTestTag("routing-toggle-0"))
            click("routing-toggle-0")

            assertEquals(listOf(RULE_ID.toString() to false), routing.toggles)
        }
}
