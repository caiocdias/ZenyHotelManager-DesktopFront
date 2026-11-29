package com.zeny.desktop.app.reports

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CategoryCount
import com.zeny.desktop.core.facade.CompletedOrders
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.core.facade.ExportRequest
import com.zeny.desktop.core.facade.StatusCount
import com.zeny.desktop.core.facade.VoluntaryInspections
import com.zeny.desktop.design.export.ExportSaveResult
import com.zeny.desktop.design.export.FileExport
import com.zeny.desktop.design.pdf.SaveLocationChooser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Os relatórios de governança e de manutenção de um período: padrão, entrada, nomes, rótulos e exportação. */
@Suppress("InjectDispatcher") // o "Salvar como…" do teste roda no Unconfined, sem relógio virtual
@OptIn(ExperimentalCoroutinesApi::class)
class PeriodReportsStateTest {
    private val source = FakeReportsSource()
    private val folder: Path = Files.createTempDirectory("reports-period")
    private val suggested = mutableListOf<String>()
    private val export =
        FileExport(
            SaveLocationChooser {
                suggested += it
                folder.resolve("saida")
            },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )

    private val noneCompleted =
        CompletedOrders(0, null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)

    private fun TestScope.housekeeping() =
        housekeepingReportState(source, backgroundScope, date(11, 28), export).also { runCurrent() }

    private fun TestScope.maintenance() =
        maintenanceReportState(source, backgroundScope, date(11, 28), export).also { runCurrent() }

    @Test
    fun periodDefaultsToMonthToDate() =
        runTest {
            val state = housekeeping()

            assertEquals("01/11/2026", state.from)
            assertEquals("28/11/2026", state.to)
            assertEquals(listOf(date(11, 1) to date(11, 28)), source.periodRequests)
        }

    @Test
    fun typedDateInvalidSendsNothing() =
        runTest {
            val state = housekeeping()
            source.periodRequests.clear()
            state.from = "31/02/2026"
            state.apply()
            runCurrent()

            assertEquals(ReportsText.INVALID_DATE, state.fromError)
            assertNull(state.toError)
            assertTrue(source.periodRequests.isEmpty())
        }

    @Test
    fun periodInvalidShowsCatalogMessage() =
        runTest {
            val state = housekeeping()
            source.failure = ApiError.Problem(400, "REPORT_PERIOD_INVALID", null, emptyList())
            state.from = "29/11/2026"
            state.apply()
            runCurrent()

            assertEquals("O período do relatório está inválido.", state.error)
            assertEquals(date(11, 29) to date(11, 28), source.periodRequests.last())
            assertNull(state.view)
        }

    @Test
    fun stalePeriodReadDoesNotWin() =
        runTest {
            val slow = CompletableDeferred<Unit>()
            source.periodGates += slow
            val state = housekeepingReportState(source, backgroundScope, date(11, 28), export)
            runCurrent()
            source.housekeeping = { housekeepingReportOf(attendants = emptyList(), cleaningTypes = emptyList()) }
            state.from = "02/11/2026"
            state.apply()
            runCurrent()
            val fresh = assertNotNull(state.view)
            source.housekeeping = { housekeepingReportOf() }
            slow.complete(Unit)
            runCurrent()

            assertEquals(fresh, state.view)
            assertEquals(false, state.loading)
        }

    @Test
    fun invalidTypedDateDropsTheReadInFlight() =
        runTest {
            val slow = CompletableDeferred<Unit>()
            source.periodGates += slow
            val state = housekeepingReportState(source, backgroundScope, date(11, 28), export)
            runCurrent()
            state.to = "99/99/2026"
            state.apply()
            slow.complete(Unit)
            runCurrent()

            assertNull(state.view)
            assertEquals(false, state.loading)
            assertEquals(ReportsText.INVALID_DATE, state.toError)
        }

    @Test
    fun theDefaultPeriodFollowsALaterBusinessDate() =
        runTest {
            val state = housekeepingReportState(source, backgroundScope, null, export)
            runCurrent()
            assertEquals("", state.from)
            assertTrue(source.periodRequests.isEmpty())

            state.followToday(date(11, 28))
            runCurrent()
            assertEquals("01/11/2026", state.from)
            assertEquals("28/11/2026", state.to)
            assertEquals(listOf(date(11, 1) to date(11, 28)), source.periodRequests)

            state.followToday(date(12, 1))
            runCurrent()
            assertEquals("01/12/2026", state.from)

            state.from = "05/12/2026"
            state.followToday(date(12, 2))
            runCurrent()
            assertEquals("05/12/2026", state.from)
            assertEquals(2, source.periodRequests.size)
        }

    @Test
    fun housekeepingShowsNames() =
        runTest {
            val view = assertNotNull(housekeeping().view)

            assertEquals(listOf("Maria Souza · UHs: 12 · Créditos: 15"), view.attendants)
            assertEquals(
                listOf(
                    "Faxina completa · Suíte · Tarefas: 10 · Tempo médio: 32,5 min · Inspeções: 8 · " +
                        "Reprovações: 2 · Taxa de reprovação: 25.0%".replace('.', ','),
                ),
                view.cleaningTypes,
            )
            assertEquals("Inspeções voluntárias: 3 · Reprovações: 1 · Taxa de reprovação: —", view.voluntary)
            assertEquals(false, view.empty)
        }

    @Test
    fun missingNameShowsNotIdentified() =
        runTest {
            source.employeeNames = emptyMap()
            val view = assertNotNull(housekeeping().view)
            assertEquals("Não identificado · UHs: 12 · Créditos: 15", view.attendants.single())

            source.lookupFailure = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())
            val refused = assertNotNull(housekeeping().view)
            assertEquals("Não identificado · UHs: 12 · Créditos: 15", refused.attendants.single())
            assertTrue(refused.cleaningTypes.single().startsWith("Não identificado · Não identificado · "))
            assertTrue(EMPLOYEE_ID !in refused.attendants.single())
        }

    @Test
    fun emptyPeriodShowsEmptyState() =
        runTest {
            source.housekeeping = {
                housekeepingReportOf(
                    attendants = emptyList(),
                    cleaningTypes = emptyList(),
                    voluntary = VoluntaryInspections(0, 0, null),
                )
            }
            val house = assertNotNull(housekeeping().view)
            source.maintenance = {
                maintenanceReportOf(byStatus = emptyList(), byCategory = emptyList(), completed = noneCompleted)
            }
            val maint = assertNotNull(maintenance().view)

            assertTrue(house.empty)
            assertTrue(maint.empty)
        }

    @Test
    fun maintenanceShowsLabelsAndCosts() =
        runTest {
            val view = assertNotNull(maintenance().view)

            assertEquals(listOf("Aberta: 4", "Concluída: 2"), view.byStatus)
            assertEquals(listOf("Hidráulica: 5"), view.byCategory)
            assertEquals("Concluídas: 2 · Tempo médio: 3,5 h", view.completed)
            assertEquals(
                listOf(
                    "Mão de obra: R$ 100,50",
                    "Peças: R$ 20,00",
                    "Terceiros: R$ 0,00",
                    "Total: R$ 1.234,56",
                ),
                view.costs,
            )
        }

    @Test
    fun unknownStatusAndCategoryShowNeutralLabel() =
        runTest {
            source.maintenance = {
                maintenanceReportOf(
                    byStatus = listOf(StatusCount("WAITING_PARTS", 1)),
                    byCategory = listOf(CategoryCount("ROOF", 1)),
                    completed = noneCompleted,
                )
            }
            val view = assertNotNull(maintenance().view)

            assertEquals(listOf("Outro status: 1"), view.byStatus)
            assertEquals(listOf("Outra categoria: 1"), view.byCategory)
            assertEquals("Concluídas: 0 · Tempo médio: —", view.completed)
        }

    @Test
    fun periodExportSavesOnlyOnAction() =
        runTest {
            val state = housekeeping()
            assertTrue(source.exports.isEmpty())
            assertTrue(suggested.isEmpty())

            state.save(ExportFormat.CSV)
            runCurrent()

            assertEquals(
                listOf<Pair<ExportRequest, ExportFormat>>(
                    ExportRequest.Housekeeping(date(11, 1), date(11, 28)) to ExportFormat.CSV,
                ),
                source.exports,
            )
            assertEquals(listOf("governanca-2026-11-01-a-2026-11-28.csv"), suggested)
            assertContentEquals(source.exportBytes, Files.readAllBytes(folder.resolve("saida")))
            assertEquals(ExportSaveResult.Saved(folder.toString()).message, state.savedMessage)

            val other = maintenance()
            other.save(ExportFormat.XLSX)
            runCurrent()
            assertEquals("manutencao-2026-11-01-a-2026-11-28.xlsx", suggested.last())
        }

    @Test
    fun periodSectionsFollowPermissions() {
        assertEquals(
            listOf(ReportSection.HOUSEKEEPING, ReportSection.MAINTENANCE),
            ReportSection.visible(setOf(MAINTENANCE_READ, HOUSEKEEPING_READ)),
        )
        assertEquals(listOf(ReportSection.MAINTENANCE), ReportSection.visible(setOf(MAINTENANCE_READ)))
        assertEquals("Governança", ReportSection.HOUSEKEEPING.label)
        assertEquals("Manutenção", ReportSection.MAINTENANCE.label)
    }
}
