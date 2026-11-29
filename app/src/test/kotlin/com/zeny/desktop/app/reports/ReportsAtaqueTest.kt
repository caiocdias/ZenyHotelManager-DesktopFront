package com.zeny.desktop.app.reports

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ExportFile
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.core.facade.ExportRequest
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val FORBIDDEN = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())

/** Uma porta cuja exportação pode esperar um portão e falhar; o resto vem da [FakeReportsSource]. */
private class GatedExportSource(
    val base: FakeReportsSource,
) : ReportsSource by base {
    val exportGates = ArrayDeque<CompletableDeferred<Unit>>()
    var exportFailure: Throwable? = null

    override suspend fun export(
        request: ExportRequest,
        format: ExportFormat,
    ): ExportFile {
        val file = base.export(request, format)
        exportGates.removeFirstOrNull()?.await()
        exportFailure?.let { throw it }
        return file
    }
}

/** Ataques do testador à área Relatórios (M6 E13): respostas velhas, fechar em voo, exportação e `toString`. */
@Suppress("InjectDispatcher") // o "Salvar como…" do teste roda no Unconfined, sem relógio virtual
@OptIn(ExperimentalCoroutinesApi::class)
class ReportsAtaqueTest {
    private val fake = FakeReportsSource()
    private val source = GatedExportSource(fake)
    private val folder: Path = Files.createTempDirectory("reports-ataque")
    private val suggested = mutableListOf<String>()
    private val export =
        FileExport(
            SaveLocationChooser {
                suggested += it
                folder.resolve(it)
            },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )

    private fun files(): List<String> = Files.list(folder).use { s -> s.map { it.fileName.toString() }.toList() }

    private fun TestScope.panel() = DayPanelState(source, backgroundScope, export).also { runCurrent() }

    private fun TestScope.housekeeping() =
        housekeepingReportState(source, backgroundScope, date(11, 28), export).also { runCurrent() }

    private fun TestScope.maintenance() =
        maintenanceReportState(source, backgroundScope, date(11, 28), export).also { runCurrent() }

    private fun TestScope.archive(): ArchiveState =
        ArchiveState(source, backgroundScope, date(11, 27)) { _, _ ->
            error("o teste não abre o visualizador")
        }.also { runCurrent() }

    @Test
    fun staleFailedPanelReadDoesNotClearTheFreshPanel() =
        runTest {
            val slow = CompletableDeferred<Unit>()
            fake.panelGates += slow
            val state = panel()
            state.selectDays(3)
            runCurrent()
            val fresh = assertNotNull(state.view)
            fake.failure = FORBIDDEN
            slow.complete(Unit)
            runCurrent()

            assertEquals(fresh, state.view)
            assertNull(state.error)
            assertEquals(3, state.days)
        }

    @Test
    fun staleFailedPeriodReadDoesNotClearTheFreshReport() =
        runTest {
            val slow = CompletableDeferred<Unit>()
            fake.periodGates += slow
            val state = housekeeping()
            state.from = "10/11/2026"
            state.apply()
            runCurrent()
            val fresh = assertNotNull(state.view)
            fake.failure = FORBIDDEN
            slow.complete(Unit)
            runCurrent()

            assertEquals(fresh, state.view)
            assertNull(state.error)
            assertFalse(state.loading)
        }

    @Test
    fun staleFailedArchiveReadDoesNotClearTheFreshList() =
        runTest {
            val slow = CompletableDeferred<Unit>()
            fake.archiveGates += slow
            fake.archived = { listOf(archivedDayReport()) }
            val state = archive()
            state.onDateText("20/11/2026")
            state.search()
            runCurrent()
            assertEquals(1, assertNotNull(state.lines).size)
            fake.failure = FORBIDDEN
            slow.complete(Unit)
            runCurrent()

            assertEquals(1, assertNotNull(state.lines).size)
            assertNull(state.error)
        }

    @Test
    fun invalidArchiveDateDiscardsTheReadInFlight() =
        runTest {
            val slow = CompletableDeferred<Unit>()
            fake.archiveGates += slow
            fake.archived = { listOf(archivedDayReport()) }
            val state = archive()
            state.onDateText("32/11/2026")
            state.search()
            slow.complete(Unit)
            runCurrent()

            assertNull(state.lines)
            assertEquals(ReportsText.INVALID_DATE, state.dateError)
            assertFalse(state.loading)
            assertEquals(listOf(date(11, 27)), fake.archiveRequests)
        }

    @Test
    fun invalidTypedDatesSendNothing() =
        runTest {
            val state = archive()
            val period = maintenance()
            fake.archiveRequests.clear()
            fake.periodRequests.clear()
            for (text in listOf("2026-11-01", "", "00/11/2026", "29/02/2026", "1/13/2026", "aa/bb/cccc", "01/11/26")) {
                state.onDateText(text)
                state.search()
                period.to = text
                period.apply()
                runCurrent()
                assertEquals(ReportsText.INVALID_DATE, state.dateError, text)
                assertEquals(ReportsText.INVALID_DATE, period.toError, text)
            }
            assertTrue(fake.archiveRequests.isEmpty())
            assertTrue(fake.periodRequests.isEmpty())
        }

    @Test
    fun closingWithReadsInFlightIgnoresTheAnswersAndStopsReading() =
        runTest {
            val gates = List(3) { CompletableDeferred<Unit>() }
            fake.panelGates += gates[0]
            fake.periodGates += gates[1]
            fake.archiveGates += gates[2]
            fake.archived = { listOf(archivedDayReport()) }
            val panel = panel()
            val period = housekeeping()
            val archive = archive()
            panel.close()
            period.close()
            archive.close()
            gates.forEach { it.complete(Unit) }
            runCurrent()

            assertNull(panel.view)
            assertNull(period.view)
            assertNull(archive.lines)
            panel.refresh()
            period.apply()
            archive.search()
            archive.open(FILE_ID)
            runCurrent()
            assertEquals(1, fake.panelRequests.size)
            assertEquals(1, fake.periodRequests.size)
            assertEquals(1, fake.archiveRequests.size)
            assertTrue(fake.downloads.isEmpty())
            assertNull(archive.viewer)
        }

    @Test
    fun panelSaveExportsTheDaysOnScreenNotTheOnesInFlight() =
        runTest {
            val state = panel()
            fake.panelGates += CompletableDeferred()
            state.selectDays(14)
            runCurrent()
            state.save(ExportFormat.CSV)
            runCurrent()

            assertEquals(
                listOf<Pair<ExportRequest, ExportFormat>>(ExportRequest.DayPanel(7) to ExportFormat.CSV),
                fake.exports,
            )
            assertEquals(listOf("painel-do-dia-2026-11-28.csv"), suggested)
        }

    @Test
    fun periodSaveExportsThePeriodOnScreenNotTheTypedOne() =
        runTest {
            val state = housekeeping()
            fake.periodGates += CompletableDeferred()
            state.from = "05/11/2026"
            state.apply()
            runCurrent()
            state.save(ExportFormat.XLSX)
            runCurrent()

            assertEquals(
                listOf<Pair<ExportRequest, ExportFormat>>(
                    ExportRequest.Housekeeping(date(11, 1), date(11, 28)) to ExportFormat.XLSX,
                ),
                fake.exports,
            )
            assertEquals(listOf("governanca-2026-11-01-a-2026-11-28.xlsx"), suggested)
        }

    @Test
    fun secondSaveWhileTheFirstIsInFlightIsIgnored() =
        runTest {
            val panel = panel()
            val period = maintenance()
            val gates = List(2) { CompletableDeferred<Unit>() }
            source.exportGates += gates
            panel.save(ExportFormat.CSV)
            period.save(ExportFormat.CSV)
            runCurrent()
            panel.save(ExportFormat.XLSX)
            period.save(ExportFormat.XLSX)
            runCurrent()
            assertTrue(panel.saving)
            assertTrue(period.saving)
            gates.forEach { it.complete(Unit) }
            runCurrent()

            assertEquals(listOf(ExportFormat.CSV, ExportFormat.CSV), fake.exports.map { it.second })
            assertEquals(
                setOf("painel-do-dia-2026-11-28.csv", "manutencao-2026-11-01-a-2026-11-28.csv"),
                files().toSet(),
            )
            assertFalse(panel.saving)
            assertFalse(period.saving)
            assertContentEquals(fake.exportBytes, Files.readAllBytes(folder.resolve("painel-do-dia-2026-11-28.csv")))
        }

    @Test
    fun forbiddenExportShowsMessageAndOpensNoDialog() =
        runTest {
            source.exportFailure = FORBIDDEN
            val panel = panel()
            val period = housekeeping()
            panel.save(ExportFormat.XLSX)
            period.save(ExportFormat.CSV)
            runCurrent()

            for (message in listOf(panel.exportError, period.exportError)) {
                assertEquals(FORBIDDEN.userMessage, message)
                assertFalse("PERMISSION_DENIED" in assertNotNull(message))
            }
            assertTrue(suggested.isEmpty())
            assertTrue(files().isEmpty())
            assertNull(panel.savedMessage)
            assertFalse(panel.saving)
            assertFalse(period.saving)
        }

    @Test
    fun forbiddenOnEachSectionShowsThePortugueseMessage() =
        runTest {
            fake.failure = FORBIDDEN
            val housekeeping = housekeeping()
            val maintenance = maintenance()
            val archive = archive()

            for (error in listOf(housekeeping.error, maintenance.error, archive.error)) {
                assertEquals(FORBIDDEN.userMessage, error)
                assertFalse("PERMISSION_DENIED" in assertNotNull(error))
                assertFalse("403" in error)
            }
            assertNull(housekeeping.view)
            assertNull(maintenance.view)
            assertNull(archive.lines)
        }

    @Test
    fun forbiddenNamesFallBackToNotIdentified() =
        runTest {
            fake.lookupFailure = FORBIDDEN
            val state = housekeeping()
            val view = assertNotNull(state.view)

            assertTrue(view.attendants.single().startsWith(ReportsText.NOT_IDENTIFIED))
            assertNull(state.error)
        }

    @Test
    fun toStringNeverShowsNamesFileIdsOrBytes() =
        runTest {
            fake.archived = { listOf(archivedDayReport()) }
            val period = housekeeping()
            val archive = archive()
            val view = assertNotNull(period.view)
            assertTrue(view.attendants.single().contains("Maria Souza"))
            val texts =
                listOf(
                    view.toString(),
                    period.toString(),
                    archive.toString(),
                    assertNotNull(archive.lines).single().toString(),
                    ExportFile(byteArrayOf(77, 97, 114, 105, 97), ExportFormat.CSV).toString(),
                    export.toString(),
                )
            for (text in texts) {
                assertFalse("Maria" in text, text)
                assertFalse(FILE_ID in text, text)
                assertFalse("77, 97" in text, text)
            }
        }

    @Test
    fun percentKeepsTheServerDigits() {
        assertEquals("-0,0001%", ReportsText.percent(BigDecimal("-0.0001")))
        assertEquals("12,50%", ReportsText.percent(BigDecimal("12.50")))
        assertEquals("0%", ReportsText.percent(BigDecimal("0")))
        assertEquals("—", ReportsText.percent(null))
    }

    @Test
    fun noSaveMeansNoFileOnDisk() =
        runTest {
            panel()
            housekeeping()
            maintenance()
            archive()
            runCurrent()

            assertTrue(fake.exports.isEmpty())
            assertTrue(suggested.isEmpty())
            assertTrue(files().isEmpty())
        }
}
