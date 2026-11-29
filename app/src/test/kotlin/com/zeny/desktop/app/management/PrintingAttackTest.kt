package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.Printer
import com.zeny.desktop.core.facade.PrinterKind
import com.zeny.desktop.core.facade.RegistryVersion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val MANAGE = setOf(PRINTING_AGENTS_MANAGE, PRINTING_JOBS_READ)

/** A leitura de uma impressora que só responde quando o teste libera (uma resposta lenta). */
private class SlowPrinterRead(
    private val base: FakePrintingSource,
) : PrintingSource by base {
    val gates = mutableMapOf<String, CompletableDeferred<Unit>>()

    override suspend fun printer(id: String): RegistryVersion<Printer> {
        val read = base.printer(id)
        gates[id]?.await()
        return read
    }
}

/** Ataques da revisão de etapa à impressão: bordas de validação, corrida e segredo. */
@OptIn(ExperimentalCoroutinesApi::class)
class PrintingAttackTest {
    private fun TestScope.agents(source: FakePrintingSource) =
        PrintAgentsState(source, backgroundScope, MANAGE).also { runCurrent() }

    private fun TestScope.printers(source: PrintingSource) =
        PrintersState(source, backgroundScope, MANAGE).also { runCurrent() }

    @Test
    fun agentNameBoundariesAreEnforcedBeforeTheNetwork() =
        runTest {
            val source = FakePrintingSource()
            val state = agents(source)
            for (bad in listOf("   ", "a".repeat(101), "a\tb", "")) {
                state.name = bad
                state.create()
                runCurrent()
            }
            assertTrue(source.created.isEmpty(), "nenhum nome inválido deve chegar à rede: ${source.created}")
            state.name = "a".repeat(100)
            state.create()
            runCurrent()
            assertEquals(listOf("a".repeat(100)), source.created)
        }

    @Test
    fun closingWhileCreateIsInFlightNeverShowsTheToken() =
        runTest {
            val source = FakePrintingSource().also { it.gate = CompletableDeferred() }
            val state = agents(source)
            state.name = "Balcão"
            state.create()
            runCurrent()
            state.close()
            source.gate!!.complete(Unit)
            runCurrent()
            assertNull(state.token, "o token não pode reaparecer depois de fechar a aba")
        }

    @Test
    fun rotateNetworkFailureDoesNotRetryAndKeepsNoToken() =
        runTest {
            val source = FakePrintingSource().also { it.writeFailure = ApiError.Network(IOException("caiu")) }
            val state = agents(source)
            state.requestRotate(printAgentId(1))
            state.confirmRotate()
            runCurrent()
            runCurrent()
            assertEquals(1, source.rotated.size)
            assertNull(state.token)
        }

    @Test
    fun errorMessagesNeverCarryTheToken() =
        runTest {
            val source = FakePrintingSource()
            val state = agents(source)
            state.name = "Balcão"
            state.create()
            runCurrent()
            val shown = listOf(state.message, state.error, state.toString(), state.token.toString())
            assertTrue(shown.none { it?.contains(PRINT_TOKEN) == true }, shown.toString())
        }

    @Test
    fun withoutManageCreateAndRotateSendNothing() =
        runTest {
            val source = FakePrintingSource()
            val state = PrintAgentsState(source, backgroundScope, setOf(PRINTING_JOBS_READ)).also { runCurrent() }
            state.name = "Balcão"
            state.create()
            state.requestRotate(printAgentId(1))
            state.confirmRotate()
            runCurrent()
            assertTrue(source.created.isEmpty() && source.rotated.isEmpty())
        }

    @Test
    fun printerAddressBoundaries() =
        runTest {
            val source = FakePrintingSource()
            val state = printers(source)

            fun attempt(address: String): Int {
                val before = source.createdPrinters.size
                state.startCreate()
                state.name = "Balcão"
                state.address = address
                state.agentId = printAgentId(1)
                state.save()
                runCurrent()
                return source.createdPrinters.size - before
            }
            assertEquals(1, attempt("t".repeat(255)), "255 caracteres é aceito")
            assertEquals(0, attempt("t".repeat(256)), "256 caracteres é recusado")
            assertEquals(0, attempt("tcp://10.0.0.5 :9100"), "espaço no meio é recusado")
            assertEquals(0, attempt("tcp://10.0.0.5\n"), "controle é recusado")
        }

    @Test
    fun createPrinterNetworkFailureDoesNotRetryAndRereads() =
        runTest {
            val source = FakePrintingSource().also { it.printerWriteFailure = ApiError.Network(IOException("caiu")) }
            val state = printers(source)
            val readsBefore = source.printerReads
            state.startCreate()
            state.name = "Balcão"
            state.address = "tcp://10.0.0.5:9100"
            state.agentId = printAgentId(1)
            state.save()
            runCurrent()
            runCurrent()
            assertEquals(1, source.createdPrinters.size)
            assertEquals(PrintingText.CREATE_UNCONFIRMED, state.message)
            assertTrue(source.printerReads > readsBefore, "relê a lista depois da falha")
        }

    @Test
    fun afterPreconditionFailedTheNextSaveUsesTheFreshEtag() =
        runTest {
            val source = FakePrintingSource()
            val state = printers(source)
            state.startEdit(printerId(1))
            runCurrent()
            source.printerEtag = "\"p9\""
            state.save()
            runCurrent()
            assertEquals(PrintingText.PRINTER_CHANGED, state.message)
            state.save()
            runCurrent()
            assertEquals("\"p9\"", source.updatedPrinters.last().last())
            assertEquals(2, source.updatedPrinters.size)
        }

    @Test
    fun updateNetworkFailureDoesNotRetryByItself() =
        runTest {
            val source = FakePrintingSource()
            val state = printers(source)
            state.startEdit(printerId(1))
            runCurrent()
            source.printerWriteFailure = ApiError.Network(IOException("caiu"))
            state.save()
            runCurrent()
            runCurrent()
            assertEquals(1, source.updatedPrinters.size)
        }

    @Test
    fun lateReadOfAbandonedEditDoesNotPrefillTheCreateForm() =
        runTest {
            val slow = SlowPrinterRead(FakePrintingSource())
            slow.gates[printerId(1)] = CompletableDeferred()
            val state = printers(slow)
            state.startEdit(printerId(1))
            runCurrent()
            state.cancelForm()
            state.startCreate()
            slow.gates.getValue(printerId(1)).complete(Unit)
            runCurrent()
            assertEquals("", state.name, "o cadastro novo não herda a impressora que a pessoa abandonou")
            assertEquals("", state.address)
            assertEquals("", state.agentId)
        }

    @Test
    fun lateReadOfFirstEditDoesNotOverwriteTheSecond() =
        runTest {
            val slow = SlowPrinterRead(FakePrintingSource())
            slow.gates[printerId(1)] = CompletableDeferred()
            val state = printers(slow)
            state.startEdit(printerId(1))
            runCurrent()
            state.startEdit(printerId(2))
            runCurrent()
            slow.gates.getValue(printerId(1)).complete(Unit)
            runCurrent()
            assertEquals(printerId(2), state.editing)
            assertEquals("Impressora 2", state.name, "valores da impressora 1 não podem cair no formulário da 2")
        }

    @Test
    fun createUsesTheExplicitKindChosen() =
        runTest {
            val source = FakePrintingSource()
            val state = printers(source)
            state.startCreate()
            state.chooseKind(PrinterKind.A4_PDF)
            state.name = "Balcão"
            state.address = "tcp://10.0.0.5:9100"
            state.agentId = printAgentId(1)
            state.save()
            runCurrent()
            assertEquals(PrinterKind.A4_PDF, source.createdPrinters.single()[1])
        }

    @Test
    fun jobsTabDoesNotClaimPrintersWereRemovedWhenThePrintersReadFailed() =
        runTest {
            val source = FakePrintingSource().also { it.printersFailure = ApiError.Network(IOException("caiu")) }
            val state = PrintJobsState(source, backgroundScope).also { runCurrent() }
            assertNotEquals(
                PrintingText.REMOVED_PRINTER,
                state.rows.single().printerName,
                "com a leitura das impressoras falha, 'Impressora removida' seria uma afirmação falsa",
            )
        }

    @Test
    fun unknownDocumentTypeAndStatusDoNotBreakTheRows() =
        runTest {
            val page =
                com.zeny.desktop.core.facade.PrintJobPage(
                    listOf(printJob(1, documentType = "x.novo", status = "WEIRD", failureCode = "ZZZ")),
                    null,
                )
            val source = FakePrintingSource(jobPages = mapOf(null to page))
            val row = PrintJobsState(source, backgroundScope).also { runCurrent() }.rows.single()
            assertEquals("Outro (x.novo)", row.document)
            assertEquals("Outro (WEIRD)", row.status)
            assertFalse(row.detail?.contains("{") == true)
        }
}
