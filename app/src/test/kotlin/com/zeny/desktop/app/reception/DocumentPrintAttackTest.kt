package com.zeny.desktop.app.reception

import com.zeny.desktop.app.management.PRINTING_JOBS_READ
import com.zeny.desktop.app.management.printerId
import com.zeny.desktop.app.management.printerOf
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.Printer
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
import kotlin.test.assertTrue

private class RecordingSource(
    var printers: List<Printer> = listOf(printerOf(1), printerOf(2, kind = "A4_PDF")),
) : DocumentPrintSource {
    var failure: Exception? = null
    var gate: CompletableDeferred<Unit>? = null
    val keys = mutableListOf<Pair<String, String>>()

    override suspend fun printers() = printers

    override suspend fun send(
        target: DocumentTarget,
        printerId: String,
        intent: Intent,
    ): String {
        keys += printerId to intent.key
        gate?.await()
        failure?.let { throw it }
        return "job"
    }
}

/** Ataques da revisão de etapa ao envio do documento: chave de idempotência e visibilidade. */
@OptIn(ExperimentalCoroutinesApi::class)
class DocumentPrintAttackTest {
    private fun TestScope.state(source: RecordingSource) =
        DocumentPrintState(
            source,
            backgroundScope,
            setOf(PRINTING_JOBS_READ),
            DocumentTarget.Confirmation("res-1"),
        ).also {
            it.start()
            runCurrent()
        }

    @Test
    fun networkErrorThenRetryThenSuccessThenNewSendUsesThreeKeysInTheRightOrder() =
        runTest {
            val source = RecordingSource().also { it.failure = ApiError.Network(IOException("caiu")) }
            val state = state(source)
            state.choose(printerId(1))
            state.send()
            runCurrent()
            state.send()
            runCurrent()
            source.failure = null
            state.send()
            runCurrent()
            state.send()
            runCurrent()
            val keys = source.keys.map { it.second }
            assertEquals(1, keys.take(3).toSet().size, "as três primeiras tentativas dividem a chave: $keys")
            assertNotEquals(keys[2], keys[3], "o envio depois do sucesso é outra intenção")
        }

    @Test
    fun serverRejectionThenRetryUsesNewKey() =
        runTest {
            val source =
                RecordingSource().also { it.failure = ApiError.Problem(422, "VALIDATION_FAILED", null, emptyList()) }
            val state = state(source)
            state.choose(printerId(1))
            state.send()
            runCurrent()
            state.send()
            runCurrent()
            assertNotEquals(source.keys[0].second, source.keys[1].second)
        }

    @Test
    fun choosingTheSamePrinterAgainDuringNetworkErrorKeepsTheKey() =
        runTest {
            val source = RecordingSource().also { it.failure = ApiError.Network(IOException("caiu")) }
            val state = state(source)
            state.choose(printerId(1))
            state.send()
            runCurrent()
            state.choose(printerId(1))
            state.send()
            runCurrent()
            assertEquals(source.keys[0].second, source.keys[1].second)
        }

    @Test
    fun backToTheFirstPrinterAfterAnotherUsesNewKey() =
        runTest {
            val source = RecordingSource().also { it.failure = ApiError.Network(IOException("caiu")) }
            val state = state(source)
            state.choose(printerId(1))
            state.send()
            runCurrent()
            state.choose(printerId(2))
            state.choose(printerId(1))
            state.send()
            runCurrent()
            assertNotEquals(source.keys[0].second, source.keys[1].second)
        }

    @Test
    fun choosingWhileSendIsInFlightDoesNotRetargetTheRequest() =
        runTest {
            val source = RecordingSource().also { it.gate = CompletableDeferred() }
            val state = state(source)
            state.choose(printerId(1))
            state.send()
            runCurrent()
            state.choose(printerId(2))
            assertEquals(printerId(1), state.selectedId)
            source.gate!!.complete(Unit)
            runCurrent()
            assertEquals(1, source.keys.size)
        }

    @Test
    fun notVisibleWhileNothingWasRead() =
        runTest {
            val state =
                DocumentPrintState(
                    RecordingSource(),
                    backgroundScope,
                    setOf(PRINTING_JOBS_READ),
                    DocumentTarget.Registration("r"),
                )
            assertFalse(state.visible)
            assertFalse(state.enabled)
            assertTrue(state.options.isEmpty())
        }
}
