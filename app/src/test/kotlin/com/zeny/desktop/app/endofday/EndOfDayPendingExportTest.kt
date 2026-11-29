package com.zeny.desktop.app.endofday

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.design.export.FileExport
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.Dispatchers
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** "Salvar CSV" e "Salvar XLSX" da aba "Pendências": pedem a exportação, abrem o "Salvar como…" e avisam onde ficou. */
@Suppress("InjectDispatcher") // o "Salvar como…" do teste roda no Unconfined, sem relógio virtual
@OptIn(ExperimentalTestApi::class)
class EndOfDayPendingExportTest {
    private val source = FakeEndOfDaySource()
    private val folder: Path = Files.createTempDirectory("eod-export-test")
    private val suggested = mutableListOf<String>()
    private var choice: Path? = folder.resolve("saida")

    private val chooser =
        SaveLocationChooser {
            suggested += it
            choice
        }

    private fun ComposeUiTest.screen() {
        setContent {
            val scope = rememberCoroutineScope()
            val state =
                remember {
                    EndOfDayPendingState(
                        source,
                        scope,
                        MANAGER,
                        SessionUser(ME_ID, "Ana Souza"),
                        FileExport(chooser, Dispatchers.Unconfined, Dispatchers.IO),
                    )
                }
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme { EndOfDayPendingScreen(state, null, null) {} }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    @Test
    fun savingCsvWritesTheServerBytesAndShowsTheMessage() =
        runComposeUiTest {
            source.exportBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 65)
            screen()
            click("eod-pending-save-csv")

            assertEquals(listOf(ExportFormat.CSV), source.exports)
            assertEquals(listOf("pendencias-do-fechamento.csv"), suggested)
            assertContentEquals(source.exportBytes, Files.readAllBytes(folder.resolve("saida")))
            onNodeWithTag("eod-pending-saved")
                .assertTextEquals(
                    "Arquivo salvo em $folder. Ele fica fora do controle do app: guarde-o em local seguro.",
                )
        }

    @Test
    fun savingXlsxAsksForTheXlsxName() =
        runComposeUiTest {
            screen()
            click("eod-pending-save-xlsx")

            assertEquals(listOf(ExportFormat.XLSX), source.exports)
            assertEquals(listOf("pendencias-do-fechamento.xlsx"), suggested)
        }

    @Test
    fun withoutTheActionNothingIsRequestedOrWritten() =
        runComposeUiTest {
            screen()

            assertEquals(emptyList(), source.exports)
            assertEquals(emptyList(), suggested)
            onNodeWithTag("eod-pending-saved").assertDoesNotExist()
            assertEquals(emptyList(), Files.list(folder).use { it.toList() })
        }

    @Test
    fun cancellingTheDialogWritesNothingAndShowsNoMessage() =
        runComposeUiTest {
            choice = null
            screen()
            click("eod-pending-save-csv")

            assertEquals(listOf(ExportFormat.CSV), source.exports)
            onNodeWithTag("eod-pending-saved").assertDoesNotExist()
            assertEquals(emptyList(), Files.list(folder).use { it.toList() })
        }

    @Test
    fun exportErrorShowsPortugueseMessageAndNeverOpensTheDialog() =
        runComposeUiTest {
            val failure = ApiError.Network(IOException("falha"))
            source.exportFailure = failure
            screen()
            click("eod-pending-save-csv")

            onNodeWithTag("eod-pending-export-error").assertTextEquals(failure.userMessage)
            assertEquals(emptyList(), suggested)
            onNodeWithTag("eod-pending-saved").assertDoesNotExist()
        }

    @Test
    fun writeFailureShowsTheSaveError() =
        runComposeUiTest {
            choice = folder.resolve("nao-existe").resolve("x")
            screen()
            click("eod-pending-save-xlsx")

            onNodeWithTag("eod-pending-export-error").assertTextEquals("Não foi possível salvar o arquivo.")
            onNodeWithTag("eod-pending-saved").assertDoesNotExist()
        }
}
