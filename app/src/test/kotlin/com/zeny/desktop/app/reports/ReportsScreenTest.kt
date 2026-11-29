package com.zeny.desktop.app.reports

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.reception.PdfKind
import com.zeny.desktop.app.reception.RegistrationCardState
import com.zeny.desktop.app.reception.RegistrationCards
import com.zeny.desktop.core.facade.CompletedOrders
import com.zeny.desktop.core.facade.VoluntaryInspections
import com.zeny.desktop.design.export.FileExport
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.Dispatchers
import java.math.BigDecimal.ZERO
import kotlin.test.Test
import kotlin.test.assertEquals

/** As seções da área "Relatórios" seguem as permissões do usuário. */
@Suppress("InjectDispatcher") // o "Salvar como…" do teste roda no Unconfined, sem relógio virtual
@OptIn(ExperimentalTestApi::class)
class ReportsScreenTest {
    private val source = FakeReportsSource()

    @Test
    fun dayPanelScreenShowsTheGridTheDaysAndTheSaveButtons() =
        runComposeUiTest {
            setContent {
                val scope = rememberCoroutineScope()
                val export = FileExport(SaveLocationChooser { null }, Dispatchers.Unconfined, Dispatchers.Unconfined)
                val state = remember { DayPanelState(source, scope, export) }
                DisposableEffect(state) { onDispose { state.close() } }
                ZenyTheme { DayPanelScreen(state) }
            }
            waitForIdle()

            onNodeWithTag("reports-room-1").assertTextEquals("25", "Ocupadas")
            onNodeWithTag("reports-day-line-1").assertTextEquals(
                "29/11/2026 · Chegadas: 3 · Saídas: 2 · Hospedados: 25 · Ocupação: —",
            )
            onNodeWithTag("reports-day-panel-save-csv").assertTextEquals("Salvar CSV")
            onNodeWithTag("reports-day-panel-save-xlsx").assertTextEquals("Salvar XLSX")
        }

    @Test
    fun periodScreensShowTheReportsAndTheSaveButtons() =
        runComposeUiTest {
            setContent {
                val scope = rememberCoroutineScope()
                val export = FileExport(SaveLocationChooser { null }, Dispatchers.Unconfined, Dispatchers.Unconfined)
                val housekeeping = remember { housekeepingReportState(source, scope, date(11, 28), export) }
                val maintenance = remember { maintenanceReportState(source, scope, date(11, 28), export) }
                ZenyTheme {
                    HousekeepingReportScreen(housekeeping)
                    MaintenanceReportScreen(maintenance)
                }
            }
            waitForIdle()

            onNodeWithTag("reports-housekeeping-from").assertTextContains("01/11/2026")
            onNodeWithTag("reports-housekeeping-attendant-0").assertTextEquals("Maria Souza · UHs: 12 · Créditos: 15")
            onNodeWithTag("reports-housekeeping-save-csv").assertTextEquals("Salvar CSV")
            onNodeWithTag("reports-maintenance-cost-3").assertTextEquals("Total: R$ 1.234,56")
            onNodeWithTag("reports-maintenance-save-xlsx").assertTextEquals("Salvar XLSX")
        }

    @Test
    fun periodScreensShowTheEmptyState() =
        runComposeUiTest {
            source.housekeeping = {
                housekeepingReportOf(
                    attendants = emptyList(),
                    cleaningTypes = emptyList(),
                    voluntary = VoluntaryInspections(0, 0, null),
                )
            }
            source.maintenance = {
                maintenanceReportOf(
                    byStatus = emptyList(),
                    byCategory = emptyList(),
                    completed = CompletedOrders(0, null, ZERO, ZERO, ZERO, ZERO),
                )
            }
            setContent {
                val scope = rememberCoroutineScope()
                val housekeeping = remember { housekeepingReportState(source, scope, date(11, 28)) }
                val maintenance = remember { maintenanceReportState(source, scope, date(11, 28)) }
                ZenyTheme {
                    HousekeepingReportScreen(housekeeping)
                    MaintenanceReportScreen(maintenance)
                }
            }
            waitForIdle()

            onNodeWithTag("reports-housekeeping-empty").assertTextEquals("Nenhum dado no período.")
            onNodeWithTag("reports-maintenance-empty").assertTextEquals("Nenhum dado no período.")
        }

    @Test
    fun archiveScreenShowsTheEmptyMessage() =
        runComposeUiTest {
            setContent {
                val scope = rememberCoroutineScope()
                val state =
                    remember {
                        ArchiveState(source, scope, date(11, 27)) { id, code ->
                            RegistrationCardState(
                                RegistrationCards { error("sem download") },
                                scope,
                                id,
                                code,
                                { _, _ -> error("sem documento") },
                                { _, _ -> error("sem ações") },
                                PdfKind.DAY_REPORT,
                            )
                        }
                    }
                DisposableEffect(state) { onDispose { state.close() } }
                ZenyTheme { ArchiveScreen(state) }
            }
            waitForIdle()

            onNodeWithTag("reports-archive-empty").assertTextEquals("Nenhum documento arquivado nesta data.")
        }

    @Test
    fun sectionsFollowPermissions() {
        assertEquals(emptyList(), ReportSection.visible(setOf("reporting.pending.read")))
        assertEquals(listOf(ReportSection.DAY_PANEL), ReportSection.visible(setOf(DASHBOARD_READ)))
        assertEquals(listOf(ReportSection.ARCHIVE), ReportSection.visible(setOf(ARCHIVE_READ)))
        assertEquals(
            listOf(ReportSection.DAY_PANEL, ReportSection.ARCHIVE),
            ReportSection.visible(setOf(ARCHIVE_READ, DASHBOARD_READ)),
        )
        assertEquals(
            listOf("Painel do dia", "Governança", "Manutenção", "Arquivo do fechamento"),
            ReportSection.entries.map { it.label },
        )
    }
}
