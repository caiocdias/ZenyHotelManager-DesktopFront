package com.zeny.desktop.app.reception

import com.zeny.desktop.app.management.PRINTING_JOBS_READ
import com.zeny.desktop.app.management.printerId
import com.zeny.desktop.app.management.printerOf
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.Printer
import com.zeny.desktop.core.facade.StatementAudience
import com.zeny.desktop.core.http.Intent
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

private val READER = setOf(PRINTING_JOBS_READ)

private class FakeDocumentPrintSource(
    var printers: List<Printer> = listOf(printerOf(1), printerOf(2, kind = "A4_PDF")),
) : DocumentPrintSource {
    var printersFailure: Exception? = null
    var sendFailure: Exception? = null
    var gate: CompletableDeferred<Unit>? = null
    var reads = 0
    val sent = mutableListOf<Triple<DocumentTarget, String, String>>()

    override suspend fun printers(): List<Printer> {
        reads++
        printersFailure?.let { throw it }
        return printers
    }

    override suspend fun send(
        target: DocumentTarget,
        printerId: String,
        intent: Intent,
    ): String {
        sent += Triple(target, printerId, intent.key)
        gate?.await()
        sendFailure?.let { throw it }
        return "job-${sent.size}"
    }
}

private fun problem(code: String) = ApiError.Problem(409, code, "detalhe do servidor", emptyList())

/** O envio do documento à impressora do hotel: visibilidade, chave de idempotência e erros em pt-BR. */
@OptIn(ExperimentalCoroutinesApi::class)
class DocumentPrintStateTest {
    private val target = DocumentTarget.Registration("res-1")

    private fun TestScope.state(
        source: FakeDocumentPrintSource,
        permissions: Set<String> = READER,
        target: DocumentTarget = this@DocumentPrintStateTest.target,
    ) = DocumentPrintState(source, backgroundScope, permissions, target).also {
        it.start()
        runCurrent()
    }

    @Test
    fun hiddenWithoutPermission() =
        runTest {
            val source = FakeDocumentPrintSource()
            val state = state(source, permissions = emptySet())
            assertFalse(state.visible)
            assertEquals(0, source.reads)
        }

    @Test
    fun hiddenWithoutActivePrinters() =
        runTest {
            val state = state(FakeDocumentPrintSource(printers = emptyList()))
            assertFalse(state.visible)
        }

    @Test
    fun inactivePrintersAreNotOffered() =
        runTest {
            val source = FakeDocumentPrintSource(printers = listOf(printerOf(1).copy(active = false), printerOf(2)))
            val state = state(source)
            assertTrue(state.visible)
            assertEquals(listOf(printerId(2)), state.options.map { it.id })
            assertEquals("Impressora 2 — Térmica (ESC/POS)", state.options.single().label)
        }

    @Test
    fun printersReadFailureDisablesWithReason() =
        runTest {
            val source = FakeDocumentPrintSource().apply { printersFailure = ApiError.Network(IOException("x")) }
            val state = state(source)
            assertTrue(state.visible)
            assertFalse(state.enabled)
            val reason = state.disabledReason
            assertTrue(reason != null && reason.isNotBlank() && !reason.contains("IOException"))
        }

    @Test
    fun successSaysQueuedAndPending() =
        runTest {
            val source = FakeDocumentPrintSource()
            val state = state(source)
            state.choose(printerId(2))
            state.send()
            runCurrent()
            assertEquals(
                "Enviado à fila da impressora Impressora 2. Sem agente conectado, o trabalho fica pendente.",
                state.message,
            )
            assertNull(state.error)
        }

    @Test
    fun retryAfterNetworkErrorReusesTheKey() =
        runTest {
            val source = FakeDocumentPrintSource().apply { sendFailure = ApiError.Network(IOException("x")) }
            val state = state(source)
            state.choose(printerId(1))
            state.send()
            runCurrent()
            assertNull(state.message)
            assertTrue(state.error != null)
            source.sendFailure = null
            state.send()
            runCurrent()
            assertEquals(2, source.sent.size)
            assertEquals(source.sent[0].third, source.sent[1].third)
        }

    @Test
    fun gatewayTimeoutKeepsTheKey() =
        runTest {
            val source = FakeDocumentPrintSource().apply { sendFailure = ApiError.Unexpected(504) }
            val state = state(source)
            state.choose(printerId(1))
            state.send()
            runCurrent()
            source.sendFailure = null
            state.send()
            runCurrent()
            assertEquals(2, source.sent.size)
            assertEquals(source.sent[0].third, source.sent[1].third)
        }

    @Test
    fun keyInUseKeepsTheKey() =
        runTest {
            val source = FakeDocumentPrintSource().apply { sendFailure = problem("IDEMPOTENCY_KEY_IN_USE") }
            val state = state(source)
            state.choose(printerId(1))
            state.send()
            runCurrent()
            source.sendFailure = null
            state.send()
            runCurrent()
            assertEquals(source.sent[0].third, source.sent[1].third)
        }

    @Test
    fun storedServerErrorAsksToCheckTheQueue() =
        runTest {
            val source =
                FakeDocumentPrintSource().apply {
                    sendFailure =
                        ApiError.Problem(500, "INTERNAL", null, emptyList())
                }
            val state = state(source)
            state.choose(printerId(1))
            state.send()
            runCurrent()
            assertEquals(com.zeny.desktop.app.management.PrintingText.SEND_UNCERTAIN, state.error)
        }

    @Test
    fun retryRereadsPrintersAfterAFailedRead() =
        runTest {
            val source = FakeDocumentPrintSource().apply { printersFailure = ApiError.Network(IOException("x")) }
            val state = state(source)
            assertFalse(state.enabled)
            source.printersFailure = null
            state.retry()
            runCurrent()
            assertTrue(state.enabled)
            assertNull(state.disabledReason)
        }

    @Test
    fun newSendAfterSuccessUsesNewKey() =
        runTest {
            val source = FakeDocumentPrintSource()
            val state = state(source)
            state.choose(printerId(1))
            state.send()
            runCurrent()
            state.send()
            runCurrent()
            assertEquals(2, source.sent.size)
            assertNotEquals(source.sent[0].third, source.sent[1].third)
        }

    @Test
    fun anotherPrinterUsesNewKey() =
        runTest {
            val source = FakeDocumentPrintSource().apply { sendFailure = ApiError.Network(IOException("x")) }
            val state = state(source)
            state.choose(printerId(1))
            state.send()
            runCurrent()
            state.choose(printerId(2))
            state.send()
            runCurrent()
            assertNotEquals(source.sent[0].third, source.sent[1].third)
        }

    @Test
    fun doubleClickSendsOnce() =
        runTest {
            val source = FakeDocumentPrintSource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.choose(printerId(1))
            state.send()
            state.send()
            runCurrent()
            assertEquals(1, source.sent.size)
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.sent.size)
        }

    @Test
    fun unknownOrInactivePrinterShowsPortugueseAndRereads() =
        runTest {
            val cases = listOf("PRINTER_INACTIVE" to "A impressora está desativada.", "UNKNOWN_PRINTER" to null)
            cases.forEach { (code, text) ->
                val source = FakeDocumentPrintSource().apply { sendFailure = problem(code) }
                val state = state(source)
                state.choose(printerId(1))
                val before = source.reads
                state.send()
                runCurrent()
                val shown = state.error.orEmpty()
                assertFalse(shown.contains(code), shown)
                assertFalse(shown.contains("detalhe do servidor"), shown)
                if (text != null) assertEquals(text, shown)
                assertTrue(shown.isNotBlank())
                assertEquals(before + 1, source.reads)
            }
        }

    @Test
    fun withoutChoiceNothingIsSent() =
        runTest {
            val source = FakeDocumentPrintSource()
            val state = state(source)
            state.send()
            runCurrent()
            assertTrue(source.sent.isEmpty())
        }

    @Test
    fun eachKindCallsItsOperation() =
        runTest {
            val targets =
                listOf(
                    DocumentTarget.Registration("r"),
                    DocumentTarget.Confirmation("c"),
                    DocumentTarget.Statement("f", StatementAudience.INTERNAL),
                )
            val source = FakeDocumentPrintSource()
            targets.forEach {
                val state = state(source, target = it)
                state.choose(printerId(1))
                state.send()
                runCurrent()
            }
            assertEquals(targets, source.sent.map { it.first })
        }

    @Test
    fun toStringHidesNothingSensitiveButStaysShort() =
        runTest {
            val shown = state(FakeDocumentPrintSource()).toString()
            assertEquals("DocumentPrintState(options=2, busy=false)", shown)
            assertFalse(shown.contains("Impressora"))
        }
}
