package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PrinterKind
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

private val BOTH = setOf(PRINTING_AGENTS_MANAGE, PRINTING_JOBS_READ)

/** A aba "Impressoras": cadastro, alteração com `If-Match`, desativação e os textos em pt-BR. */
@OptIn(ExperimentalCoroutinesApi::class)
class PrintersStateTest {
    private fun TestScope.state(
        source: FakePrintingSource,
        permissions: Set<String> = BOTH,
    ) = PrintersState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.fillAndSave(
        state: PrintersState,
        address: String = "tcp://10.0.0.5:9100",
        agentId: String = printAgentId(1),
    ) {
        state.startCreate()
        state.name = "Balcão"
        state.address = address
        state.agentId = agentId
        state.chooseKind(PrinterKind.A4_PDF)
        state.save()
        runCurrent()
    }

    @Test
    fun listShowsKindAgentAndSituation() =
        runTest {
            val state = state(FakePrintingSource())
            val first = state.rows.first()
            assertEquals("Térmica (ESC/POS)", first.kind)
            assertEquals("Recepção", first.agentName)
            assertEquals("Ativa", first.situation)
            assertEquals("A4 (PDF)", state.rows[1].kind)
        }

    @Test
    fun createdPrinterAppearsActive() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            fillAndSave(state)
            val sent = listOf<Any>("Balcão", PrinterKind.A4_PDF, "tcp://10.0.0.5:9100", printAgentId(1))
            assertEquals(sent, source.createdPrinters.single())
            val created = state.rows.first { it.name == "Balcão" }
            assertEquals("Ativa", created.situation)
            assertFalse(state.formOpen)
        }

    @Test
    fun invalidAddressIsRefusedInTheField() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            fillAndSave(state, address = "tcp://10.0.0.5 :9100")
            assertEquals(PrintingText.ADDRESS_INVALID, state.addressError)
            assertTrue(source.createdPrinters.isEmpty())
            assertTrue(state.formOpen)
        }

    @Test
    fun onlyActiveAgentsAreOffered() =
        runTest {
            val source = FakePrintingSource(agents = listOf(printAgent(1, "Recepção"), printAgent(2, active = false)))
            val state = state(source)
            state.startCreate()
            assertEquals(listOf(printAgentId(1)), state.agentChoices.map { it.id })
            state.save()
            runCurrent()
            assertEquals(PrintingText.AGENT_REQUIRED, state.agentError)
        }

    @Test
    fun inactiveAgentShowsPortuguese() =
        runTest {
            val source = FakePrintingSource()
            source.printerWriteFailure = ApiError.Problem(409, "PRINT_AGENT_INACTIVE", null, emptyList())
            val state = state(source)
            fillAndSave(state)
            assertEquals("O agente de impressão está desativado.", state.message)
            assertTrue(state.formOpen)
        }

    @Test
    fun unknownAgentShowsPortuguese() =
        runTest {
            val source = FakePrintingSource()
            source.printerWriteFailure = ApiError.Problem(422, "UNKNOWN_PRINT_AGENT", null, emptyList())
            val state = state(source)
            fillAndSave(state)
            assertEquals("O agente de impressão informado não existe.", state.message)
        }

    @Test
    fun updateSendsIfMatchAndReadValues() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            state.startEdit(printerId(1))
            runCurrent()
            assertEquals("Impressora 1", state.name)
            state.name = "Cozinha"
            state.save()
            runCurrent()
            assertEquals(
                listOf(printerId(1), "Cozinha", "tcp://10.0.0.1:9100", printAgentId(1), "\"p1\""),
                source.updatedPrinters.single(),
            )
            assertEquals("Cozinha", state.rows.first().name)
            assertFalse(state.formOpen)
        }

    @Test
    fun preconditionFailedRereadsAndWarns() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            state.startEdit(printerId(1))
            runCurrent()
            source.printerEtag = "\"p9\""
            source.printers = source.printers.map { if (it.id == printerId(1)) it.copy(name = "Do outro") else it }
            state.name = "Meu"
            state.save()
            runCurrent()
            assertEquals(PrintingText.PRINTER_CHANGED, state.message)
            assertEquals("Do outro", state.name)
            assertTrue(state.formOpen)
            state.save()
            runCurrent()
            assertEquals("\"p9\"", source.updatedPrinters.last().last())
        }

    @Test
    fun kindIsReadOnlyOnEdit() =
        runTest {
            val state = state(FakePrintingSource())
            state.startEdit(printerId(1))
            runCurrent()
            assertTrue(state.kindReadOnly)
            state.chooseKind(PrinterKind.A4_PDF)
            assertEquals("Térmica (ESC/POS)", state.kindLabel)
        }

    @Test
    fun inactivePrinterOnUpdateShowsPortuguese() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            state.startEdit(printerId(1))
            runCurrent()
            source.printerWriteFailure = ApiError.Problem(409, "PRINTER_INACTIVE", null, emptyList())
            state.save()
            runCurrent()
            assertEquals("A impressora está desativada.", state.message)
        }

    @Test
    fun deactivateAsksConfirmation() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            state.requestDeactivate(printerId(1))
            assertNotNull(state.pendingDeactivate)
            state.cancel()
            runCurrent()
            assertTrue(source.deactivatedPrinters.isEmpty())
            state.requestDeactivate(printerId(1))
            state.confirmDeactivate()
            runCurrent()
            assertEquals(listOf(printerId(1)), source.deactivatedPrinters)
            assertEquals("Desativada", state.rows.first().situation)
            assertNull(state.pendingDeactivate)
        }

    @Test
    fun unknownKindShowsOther() =
        runTest {
            val state = state(FakePrintingSource(printers = listOf(printerOf(1, kind = "LASER"))))
            assertEquals("Outro (LASER)", state.rows.single().kind)
        }

    @Test
    fun withoutManageThereAreNoActions() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source, setOf(PRINTING_JOBS_READ))
            assertFalse(state.canManage)
            state.startCreate()
            state.requestDeactivate(printerId(1))
            assertFalse(state.formOpen)
            assertNull(state.pendingDeactivate)
        }

    @Test
    fun doubleSaveSendsOneRequest() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            state.startCreate()
            state.name = "Balcão"
            state.address = "tcp://10.0.0.5:9100"
            state.agentId = printAgentId(1)
            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.createdPrinters.size)
        }

    @Test
    fun gatewayErrorOnCreateShowsUnconfirmed() =
        runTest {
            val source = FakePrintingSource().apply { printerWriteFailure = ApiError.Unexpected(504) }
            val state = state(source)
            fillAndSave(state)
            assertEquals(PrintingText.CREATE_UNCONFIRMED, state.message)
        }

    @Test
    fun failedAgentsReadSaysSoInTheField() =
        runTest {
            val source = FakePrintingSource().apply { readFailure = ApiError.Network(java.io.IOException("x")) }
            val state = state(source)
            state.startCreate()
            state.save()
            runCurrent()
            assertEquals(PrintingText.AGENTS_UNAVAILABLE, state.agentError)
        }
}
