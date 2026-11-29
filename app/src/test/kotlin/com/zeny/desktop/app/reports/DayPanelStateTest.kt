package com.zeny.desktop.app.reports

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.core.facade.ExportRequest
import com.zeny.desktop.design.export.ExportSaveResult
import com.zeny.desktop.design.export.FileExport
import com.zeny.desktop.design.pdf.SaveLocationChooser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** O painel do dia: os números da API em pt-BR, a troca de dias, a falha e a exportação só por ação. */
@Suppress("InjectDispatcher") // o "Salvar como…" do teste roda no Unconfined, sem relógio virtual
@OptIn(ExperimentalCoroutinesApi::class)
class DayPanelStateTest {
    private val source = FakeReportsSource()
    private val folder: Path = Files.createTempDirectory("reports-day-panel")
    private val suggested = mutableListOf<String>()
    private var choice: Path? = folder.resolve("saida")
    private val export =
        FileExport(
            SaveLocationChooser {
                suggested += it
                choice
            },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )

    private fun TestScope.panel(withExport: Boolean = true) =
        DayPanelState(source, backgroundScope, export.takeIf { withExport }).also { runCurrent() }

    @Test
    fun dayPanelShowsTheApiNumbers() =
        runTest {
            val state = panel()
            val view = assertNotNull(state.view)

            assertEquals(listOf(7), source.panelRequests)
            assertEquals(date(11, 28), view.businessDate)
            assertEquals(rooms(), view.rooms)
            assertEquals(
                "28/11/2026 · Chegadas: 3 · Saídas: 2 · Hospedados: 25 · Ocupação: 12,5%",
                view.lines.first(),
            )
        }

    @Test
    fun nullOccupancyShowsDash() =
        runTest {
            val state = panel()

            assertTrue(assertNotNull(state.view).lines[1].endsWith("Ocupação: —"))
            assertEquals("999,9999%", ReportsText.percent(java.math.BigDecimal("999.9999")))
        }

    @Test
    fun selectingDaysReadsAgainWithThem() =
        runTest {
            val state = panel()
            state.selectDays(30)
            runCurrent()

            assertEquals(listOf(7, 30), source.panelRequests)
            assertEquals(30, state.days)
        }

    @Test
    fun staleDayPanelReadDoesNotWin() =
        runTest {
            val slow = CompletableDeferred<Unit>()
            source.panelGates += slow
            val state = DayPanelState(source, backgroundScope, export)
            runCurrent()
            source.panel = { panelOf(panelDay(1)) }
            state.selectDays(2)
            runCurrent()
            val fresh = assertNotNull(state.view)
            source.panel = { panelOf(panelDay(9)) }
            slow.complete(Unit)
            runCurrent()

            assertEquals(fresh, state.view)
            assertEquals(false, state.loading)
        }

    @Test
    fun dayPanelForbiddenShowsMessage() =
        runTest {
            val forbidden = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())
            source.failure = forbidden
            val state = panel()

            assertEquals(forbidden.userMessage, state.error)
            assertTrue("permissão" in assertNotNull(state.error))
            assertNull(state.view)
        }

    @Test
    fun dayPanelExportSavesOnlyOnAction() =
        runTest {
            val state = panel()
            assertTrue(source.exports.isEmpty())
            assertTrue(suggested.isEmpty())

            state.selectDays(14)
            runCurrent()
            state.save(ExportFormat.XLSX)
            runCurrent()

            assertEquals(
                listOf<Pair<ExportRequest, ExportFormat>>(ExportRequest.DayPanel(14) to ExportFormat.XLSX),
                source.exports,
            )
            assertEquals(listOf("painel-do-dia-2026-11-28.xlsx"), suggested)
            assertContentEquals(source.exportBytes, Files.readAllBytes(folder.resolve("saida")))
            assertEquals(ExportSaveResult.Saved(folder.toString()).message, state.savedMessage)
        }

    @Test
    fun cancellingTheSaveDialogWritesNothing() =
        runTest {
            choice = null
            val state = panel()
            state.save(ExportFormat.CSV)
            runCurrent()

            assertNull(state.savedMessage)
            assertNull(state.exportError)
            assertTrue(Files.list(folder).use { it.count() } == 0L)
        }

    @Test
    fun withoutFileExportThePanelDoesNotExport() =
        runTest {
            val state = panel(withExport = false)
            state.save(ExportFormat.CSV)
            runCurrent()

            assertEquals(false, state.canExport)
            assertTrue(source.exports.isEmpty())
        }
}
