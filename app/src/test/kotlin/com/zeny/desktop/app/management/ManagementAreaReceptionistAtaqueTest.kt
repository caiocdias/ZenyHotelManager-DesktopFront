package com.zeny.desktop.app.management

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Ataque à autorização da "Gestão" com as permissões do Recepcionista semeado (modelo RECEPTIONIST do servidor no
 * pin `db424c51c752`, lidas de `/auth/me` em 2026-12-01). Ele entra na Gestão por leituras e pelo pick-up; nenhuma
 * ação `*.manage` nem `iam.*` pode ficar alcançável: botões de escrita ocultos ou desabilitados em toda seção e aba.
 */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaReceptionistAtaqueTest {
    /** Uma conexão com todas as portas da Gestão abertas: só a permissão decide o que aparece. */
    private fun connection(): ServerConnection {
        val flow = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))
        val rates = FakeRateRegistrySource()
        val sources: Map<String, Any?> =
            mapOf(
                "getState" to flow,
                "hotelSettingsSource" to FakeHotelSettingsSource(),
                "roomRegistrySource" to FakeRoomRegistrySource(),
                "rateRegistrySource" to rates,
                "rateCatalogSource" to rates,
                "ratePricingSource" to FakeRatePricingSource(),
                "accessSource" to FakeAccessSource(),
                "financeRegistrySource" to FakeFinanceRegistrySource(),
                "housekeepingConfigSource" to FakeHousekeepingConfigSource(),
                "checklistConfigSource" to FakeChecklistConfigSource(),
                "staffConfigSource" to FakeStaffConfigSource(),
                "groupsSource" to FakeGroupsSource(),
                "auditSource" to FakeAuditSource(),
                "fnrhSource" to FakeFnrhSource(),
                "printingSource" to FakePrintingSource(),
                "paymentProvidersSource" to FakePaymentProvidersSource(),
                "receptionSource" to null,
                "close" to Unit,
            )
        return Proxy.newProxyInstance(
            ServerConnection::class.java.classLoader,
            arrayOf(ServerConnection::class.java),
        ) { _, method, _ ->
            check(method.name in sources) { "chamada inesperada: ${method.name}" }
            sources[method.name]
        } as ServerConnection
    }

    private fun ComposeUiTest.tags(): List<Pair<String, Boolean>> =
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { node ->
                val tag = checkNotNull(node.config.getOrNull(SemanticsProperties.TestTag))
                tag to (node.config.getOrNull(SemanticsProperties.Disabled) == null)
            }

    /** Os botões de escrita que aparecem e estão habilitados na tela agora. */
    private fun ComposeUiTest.enabledWrites(): List<String> =
        tags().filter { (tag, enabled) -> enabled && WRITE.containsMatchIn(tag) }.map { it.first }

    @Test
    fun receptionistSeesOnlyReadSectionsOfManagement() =
        runComposeUiTest {
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", RECEPTIONIST, {}) } }
            waitForIdle()
            val sections =
                tags().map { it.first }.filter { it.startsWith(SECTION) }.map { it.removePrefix(SECTION) }
            assertEquals(
                listOf(
                    "HOTEL",
                    "ROOMS",
                    "RATES",
                    "FINANCE",
                    "HOUSEKEEPING_CONFIG",
                    "STAFF",
                    "GROUPS",
                    "FNRH",
                    "PRINTING",
                ),
                sections,
                "sem iam.* nem leitura de auditoria, checklists ou pagamentos essas seções não podem aparecer",
            )
        }

    @Test
    fun receptionistReachesNoManagementWriteInAnySectionOrTab() =
        runComposeUiTest {
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", RECEPTIONIST, {}) } }
            waitForIdle()
            val sections = tags().map { it.first }.filter { it.startsWith(SECTION) }
            assertTrue(sections.isNotEmpty())
            val reached = mutableMapOf<String, List<String>>()
            val visited = mutableListOf<String>()
            for (section in sections) {
                onNodeWithTag(section, useUnmergedTree = true).performClick()
                waitForIdle()
                visited += section
                enabledWrites().takeIf { it.isNotEmpty() }?.let { reached[section] = it }
                val tabs = tags().map { it.first }.filter { TAB.matches(it) }
                for (tab in tabs) {
                    onNodeWithTag(tab, useUnmergedTree = true).performClick()
                    waitForIdle()
                    visited += "$section/$tab"
                    enabledWrites().takeIf { it.isNotEmpty() }?.let { reached["$section/$tab"] = it }
                }
            }
            assertTrue(visited.size > sections.size, "nenhuma aba visitada: $visited")
            assertEquals(emptyMap(), reached, "escrita de Gestão alcançável pelo Recepcionista")
        }

    private companion object {
        const val SECTION = "management-section-"

        /** Abas das seções (`management-tab-*` do Hotel, `printing-tab-*`, `fnrh-tab-*`...). */
        val TAB = Regex("^[a-z-]+-tab-[A-Z_]+$")

        /** Sufixos das ações de escrita da Gestão; `pick-up` fica de fora porque o Recepcionista o tem. */
        val WRITE =
            Regex(
                "-(new|create|save|save-name|save-roles|limit-save|edit|publish|generate|bulk-open|add-line|" +
                    "add-row|add-band|section-add|credit-add|submit|record|recount-run|choose-logo|remove)$|" +
                    "-(edit|deactivate|reactivate|duplicate|reset-password|reset-pin|rotate|toggle|revoke|retry|" +
                    "dismiss)-.+$",
            )

        /** `/auth/me` do Recepcionista semeado no `zeny-front` (pin `db424c51c752`). */
        val RECEPTIONIST =
            setOf(
                "billing.cashier.operate",
                "billing.codes.read",
                "billing.folios.manage",
                "billing.folios.read",
                "billing.payments.receive",
                "billing.postings.create",
                "billing.postings.transfer",
                "billing.routing.manage",
                "billing.servicecharge.remove",
                "billing.shifts.read",
                "endofday.runs.read",
                "fnrh.domains.read",
                "fnrh.submissions.read",
                "frontdesk.stays.checkin",
                "frontdesk.stays.checkout",
                "frontdesk.stays.move",
                "frontdesk.traces.manage",
                "frontdesk.traces.read",
                "frontdesk.traces.resolve",
                "guests.attachments.manage",
                "guests.attachments.read",
                "guests.companies.read",
                "guests.documents.reveal",
                "guests.profiles.manage",
                "guests.profiles.read",
                "hotel.settings.read",
                "housekeeping.config.read",
                "housekeeping.damages.manage",
                "housekeeping.lostfound.manage",
                "housekeeping.occurrences.report",
                "housekeeping.tasks.read",
                "housekeeping.tasks.request",
                "maintenance.workorders.read",
                "maintenance.workorders.request",
                "printing.jobs.read",
                "rates.discounts.apply",
                "rates.plans.read",
                "reporting.dashboard.read",
                "reporting.pending.read",
                "reservations.assignments.manage",
                "reservations.availability.read",
                "reservations.blocks.pickup",
                "reservations.blocks.read",
                "reservations.reservations.manage",
                "reservations.reservations.read",
                "rooms.outoforder.read",
                "rooms.registry.read",
                "rooms.status.flag",
                "rooms.status.read",
                "staff.employees.read",
            )
    }
}
