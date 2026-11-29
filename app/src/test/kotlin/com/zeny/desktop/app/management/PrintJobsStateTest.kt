package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PrintJobPage
import com.zeny.desktop.core.facade.PrintJobStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A aba "Fila": filtros, textos em pt-BR, o trabalho pendente e "Carregar mais". */
@OptIn(ExperimentalCoroutinesApi::class)
class PrintJobsStateTest {
    private fun TestScope.state(source: FakePrintingSource) =
        PrintJobsState(source, backgroundScope).also { runCurrent() }

    @Test
    fun rowsShowPrinterNameAndDocumentInPortuguese() =
        runTest {
            val row = state(FakePrintingSource()).rows.single()
            assertEquals("Impressora 1", row.printerName)
            assertEquals("Ficha de registro", row.document)
            assertEquals("Impresso", row.status)
            assertEquals("10/11/2026 12:00", row.createdAt)
        }

    @Test
    fun unknownPrinterShowsRemoved() =
        runTest {
            val page = PrintJobPage(listOf(printJob(1, printerId(9))), null)
            val source = FakePrintingSource(jobPages = mapOf(null to page))
            assertEquals("Impressora removida", state(source).rows.single().printerName)
        }

    @Test
    fun filtersReachTheSource() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            state.chooseStatus(PrintJobStatus.FAILED)
            runCurrent()
            state.choosePrinter(printerId(2))
            runCurrent()
            assertEquals(Triple(PrintJobStatus.FAILED, printerId(2), null), source.jobCalls.last())
            state.chooseStatus(null)
            runCurrent()
            assertEquals(Triple(null, printerId(2), null), source.jobCalls.last())
        }

    @Test
    fun pendingSaysItWaitsForTheAgent() =
        runTest {
            val page = PrintJobPage(listOf(printJob(1, status = "PENDING")), null)
            val source = FakePrintingSource(jobPages = mapOf(null to page))
            val state = state(source)
            assertEquals("Pendente", state.rows.single().status)
            assertEquals("Aguardando o agente de impressão", state.rows.single().detail)
            assertEquals(null, state.error)
        }

    @Test
    fun failedShowsTheCodeInPortugueseOrFallback() =
        runTest {
            val jobs =
                listOf(
                    printJob(1, status = "FAILED", failureCode = "PRINTER_INACTIVE"),
                    printJob(2, status = "FAILED", failureCode = "XPTO_NOVO"),
                )
            val state = state(FakePrintingSource(jobPages = mapOf(null to PrintJobPage(jobs, null))))
            assertEquals("A impressora está desativada.", state.rows[0].detail)
            assertEquals("Falhou (XPTO_NOVO)", state.rows[1].detail)
        }

    @Test
    fun unknownStatusShowsOther() =
        runTest {
            val page = PrintJobPage(listOf(printJob(1, status = "HELD")), null)
            val source = FakePrintingSource(jobPages = mapOf(null to page))
            assertEquals("Outro (HELD)", state(source).rows.single().status)
        }

    @Test
    fun loadMoreUsesTheCursor() =
        runTest {
            val source =
                FakePrintingSource(
                    jobPages =
                        mapOf(
                            null to PrintJobPage(listOf(printJob(1)), "c1"),
                            "c1" to PrintJobPage(listOf(printJob(2)), null),
                        ),
                )
            val state = state(source)
            assertTrue(state.hasMore)
            state.loadMore()
            runCurrent()
            assertEquals(2, state.rows.size)
            assertEquals("c1", source.jobCalls.last().third)
            assertFalse(state.hasMore)
        }

    @Test
    fun readFailureShowsPortuguese() =
        runTest {
            val source = FakePrintingSource()
            source.jobsFailure = ApiError.Problem(403, "FORBIDDEN", null, emptyList())
            assertNotNull(state(source).error)
        }

    @Test
    fun reloadRereadsTheFirstPageWithTheCurrentFilters() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            state.chooseStatus(PrintJobStatus.PENDING)
            runCurrent()
            val calls = source.jobCalls.size
            state.reload()
            runCurrent()
            assertEquals(calls + 1, source.jobCalls.size)
            assertEquals(Triple(PrintJobStatus.PENDING, null, null), source.jobCalls.last())
        }
}
