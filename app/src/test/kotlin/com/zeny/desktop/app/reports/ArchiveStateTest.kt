package com.zeny.desktop.app.reports

import com.zeny.desktop.app.reception.PdfKind
import com.zeny.desktop.app.reception.RegistrationCardState
import com.zeny.desktop.design.pdf.PdfActions
import com.zeny.desktop.design.pdf.PdfDocumentState
import com.zeny.desktop.design.pdf.PrintOutcome
import com.zeny.desktop.design.pdf.SaveLocationChooser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Um PDF mínimo de uma página em branco; o PDFBox reconstrói a tabela de referências. */
private val SAMPLE_PDF: ByteArray =
    (
        "%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n" +
            "2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n" +
            "3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]>>endobj\n" +
            "trailer<</Root 1 0 R/Size 4>>\n%%EOF\n"
    ).toByteArray(Charsets.ISO_8859_1)

/** O arquivo do fechamento: a lista da data, o vazio, o tipo desconhecido, a data inválida e o PDF aberto. */
@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveStateTest {
    private val source = FakeReportsSource()
    private val savedNames = mutableListOf<String>()

    private fun TestScope.archive(initial: com.zeny.desktop.core.types.BusinessDate? = date(11, 27)): ArchiveState {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher)
        return ArchiveState(source, scope, initial) { id, code ->
            RegistrationCardState(
                archiveCards(source),
                scope,
                id,
                code,
                newDocument = { bytes, s -> PdfDocumentState(bytes, s, dispatcher) },
                newActions = { bytes, name ->
                    savedNames += name
                    PdfActions(
                        bytes,
                        name,
                        SaveLocationChooser { null },
                        { PrintOutcome.CANCELLED },
                        dispatcher,
                        dispatcher,
                    )
                },
                kind = PdfKind.DAY_REPORT,
            )
        }.also { runCurrent() }
    }

    @Test
    fun archiveShowsDayReport() =
        runTest {
            source.archived = { listOf(archivedDayReport()) }
            val state = archive()
            val line = assertNotNull(state.lines).single()

            assertEquals(listOf(date(11, 27)), source.archiveRequests)
            assertEquals("27/11/2026", state.dateText)
            assertEquals("Relatório do dia", line.kind)
            assertEquals("27/11/2026 03:30", line.createdAt)
            assertEquals(FILE_ID, line.fileId)
        }

    @Test
    fun archiveEmptyDate() =
        runTest {
            val state = archive()

            assertTrue(assertNotNull(state.lines).isEmpty())
            assertEquals(listOf(date(11, 27)), source.archiveRequests)
            assertNull(state.error)
        }

    @Test
    fun unknownArchiveKindShowsNeutralLabel() =
        runTest {
            source.archived = { listOf(archivedDayReport(kind = "BALANCE_SHEET")) }
            val state = archive()

            assertEquals("Outro documento", assertNotNull(state.lines).single().kind)
        }

    @Test
    fun invalidTypedDateShowsLocalMessageWithoutRequest() =
        runTest {
            val state = archive()
            source.archiveRequests.clear()
            state.onDateText("31/02/2026")
            state.search()
            runCurrent()

            assertEquals(ReportsText.INVALID_DATE, state.dateError)
            assertTrue(source.archiveRequests.isEmpty())
        }

    @Test
    fun typedDateIsSearched() =
        runTest {
            val state = archive()
            state.onDateText("20/11/2026")
            state.search()
            runCurrent()

            assertEquals(date(11, 20), source.archiveRequests.last())
            assertNull(state.dateError)
        }

    @Test
    fun openArchiveShowsViewer() =
        runTest {
            source.archived = { listOf(archivedDayReport()) }
            source.pdf = SAMPLE_PDF
            val state = archive()
            state.open(FILE_ID)
            runCurrent()
            val viewer = assertNotNull(state.viewer)

            assertEquals(listOf(FILE_ID), source.downloads)
            assertEquals("Relatório do dia — 2026-11-27", viewer.title)
            assertEquals(listOf("relatorio-do-dia-2026-11-27.pdf"), savedNames)
            assertNotNull(viewer.viewer)
        }

    @Test
    fun staleArchiveReadDoesNotWin() =
        runTest {
            val slow = CompletableDeferred<Unit>()
            source.archiveGates += slow
            source.archived = { listOf(archivedDayReport()) }
            val state = archive()
            source.archived = { emptyList() }
            state.onDateText("20/11/2026")
            state.search()
            runCurrent()
            slow.complete(Unit)
            runCurrent()

            assertTrue(assertNotNull(state.lines).isEmpty())
            assertEquals(false, state.loading)
        }

    @Test
    fun changingTheDateClearsTheOldListWhileLoading() =
        runTest {
            source.archived = { listOf(archivedDayReport()) }
            val state = archive()
            assertEquals(1, assertNotNull(state.lines).size)

            val slow = CompletableDeferred<Unit>()
            source.archiveGates += slow
            state.onDateText("26/11/2026")
            state.search()
            runCurrent()

            assertNull(state.lines)
            assertTrue(state.loading)
            slow.complete(Unit)
            runCurrent()
            assertEquals(false, state.loading)
            assertEquals(1, assertNotNull(state.lines).size)
        }

    @Test
    fun onlyTheDayReportCanBeOpened() =
        runTest {
            source.archived = { listOf(archivedDayReport(), archivedDayReport("SOMETHING_NEW")) }
            val lines = assertNotNull(archive().lines)

            assertEquals(listOf(true, false), lines.map { it.canOpen })
            assertEquals("Outro documento", lines[1].kind)
        }

    @Test
    fun theDefaultDateFollowsALaterBusinessDate() =
        runTest {
            val state = archive(initial = null)
            assertEquals("", state.dateText)
            assertTrue(source.archiveRequests.isEmpty())

            state.followDefaultDate(date(11, 27))
            runCurrent()
            assertEquals("27/11/2026", state.dateText)
            assertEquals(listOf(date(11, 27)), source.archiveRequests)

            state.followDefaultDate(date(11, 28))
            runCurrent()
            assertEquals("28/11/2026", state.dateText)

            state.onDateText("01/10/2026")
            state.followDefaultDate(date(11, 29))
            runCurrent()
            assertEquals("01/10/2026", state.dateText)
            assertEquals(listOf(date(11, 27), date(11, 28)), source.archiveRequests)
        }
}
