package com.zeny.desktop.app.endofday

import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ExportFile
import com.zeny.desktop.core.facade.ExportFormat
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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A exportação das pendências espera o [gate] antes de devolver os bytes da [base]. */
private class GatedPendingSource(
    val base: FakeEndOfDaySource,
) : EndOfDaySource by base {
    val gates = ArrayDeque<CompletableDeferred<Unit>>()

    override suspend fun exportPending(format: ExportFormat): ExportFile {
        val file = base.exportPending(format)
        gates.removeFirstOrNull()?.await()
        return file
    }
}

/** Ataques do testador à exportação das pendências (M6 E13): duplo clique, fechar em voo e o `403`. */
@Suppress("InjectDispatcher") // o "Salvar como…" do teste roda no Unconfined, sem relógio virtual
@OptIn(ExperimentalCoroutinesApi::class)
class EndOfDayPendingExportAtaqueTest {
    private val fake = FakeEndOfDaySource()
    private val source = GatedPendingSource(fake)
    private val folder: Path = Files.createTempDirectory("eod-export-ataque")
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

    private fun TestScope.state() =
        EndOfDayPendingState(source, backgroundScope, MANAGER, SessionUser(ME_ID, "Ana Souza"), export)
            .also { runCurrent() }

    @Test
    fun secondSaveWhileTheFirstIsInFlightIsIgnored() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            source.gates += gate
            val state = state()
            state.save(ExportFormat.CSV)
            runCurrent()
            state.save(ExportFormat.XLSX)
            runCurrent()
            assertTrue(state.saving)
            gate.complete(Unit)
            runCurrent()

            assertEquals(listOf(ExportFormat.CSV), fake.exports)
            assertEquals(listOf("pendencias-do-fechamento.csv"), files())
            assertFalse(state.saving)
        }

    @Test
    fun closingWithTheExportInFlightWritesNothing() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            source.gates += gate
            val state = state()
            state.save(ExportFormat.XLSX)
            runCurrent()
            state.close()
            gate.complete(Unit)
            runCurrent()

            assertTrue(suggested.isEmpty())
            assertTrue(files().isEmpty())
            assertNull(state.savedMessage)
            state.save(ExportFormat.CSV)
            runCurrent()
            assertEquals(listOf(ExportFormat.XLSX), fake.exports)
        }

    @Test
    fun forbiddenExportShowsPortugueseMessageWithoutTheCode() =
        runTest {
            val forbidden = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())
            fake.exportFailure = forbidden
            val state = state()
            state.save(ExportFormat.CSV)
            runCurrent()

            assertEquals(forbidden.userMessage, state.exportError)
            assertFalse("PERMISSION_DENIED" in state.exportError.orEmpty())
            assertTrue(suggested.isEmpty())
            assertTrue(files().isEmpty())
            assertFalse(state.saving)
        }
}
