package com.zeny.desktop.app.reception

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.management.PRINTING_JOBS_READ
import com.zeny.desktop.app.management.printerOf
import com.zeny.desktop.core.facade.PdfDocument
import com.zeny.desktop.core.facade.Printer
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.design.pdf.PdfActions
import com.zeny.desktop.design.pdf.PdfDocumentState
import com.zeny.desktop.design.pdf.PrintOutcome
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.test.Test

private val DIALOG_PDF: ByteArray =
    (
        "%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n" +
            "2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n" +
            "3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]>>endobj\n" +
            "trailer<</Root 1 0 R/Size 4>>\n%%EOF\n"
    ).toByteArray(Charsets.ISO_8859_1)

private class PrintersOnly(
    val printers: List<Printer>,
) : DocumentPrintSource {
    override suspend fun printers() = printers

    override suspend fun send(
        target: DocumentTarget,
        printerId: String,
        intent: Intent,
    ) = "job"
}

/** O botão "Enviar à impressora do hotel" do diálogo do documento. */
@OptIn(ExperimentalTestApi::class)
class RegistrationCardDialogPrintTest {
    private fun cardState(
        scope: kotlinx.coroutines.CoroutineScope,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
        print: DocumentPrintState?,
    ) = RegistrationCardState(
        source = { PdfDocument(DIALOG_PDF, "ficha.pdf") },
        scope = scope,
        reservationId = "res-1",
        reservationCode = "R-1",
        newDocument = { bytes, documentScope -> PdfDocumentState(bytes, documentScope, dispatcher) },
        newActions = { bytes, name ->
            PdfActions(bytes, name, { null }, { PrintOutcome.CANCELLED }, dispatcher, dispatcher)
        },
        hotelPrint = print,
    )

    private fun run(
        printers: List<Printer>,
        permissions: Set<String>,
        check: androidx.compose.ui.test.ComposeUiTest.() -> Unit,
    ) = runComposeUiTest {
        val dispatcher = UnconfinedTestDispatcher()
        val scope = kotlinx.coroutines.CoroutineScope(dispatcher)
        val print =
            DocumentPrintState(PrintersOnly(printers), scope, permissions, DocumentTarget.Registration("res-1"))
        val state = cardState(scope, dispatcher, print)
        setContent { ZenyTheme { RegistrationCardDialog(state, onClose = {}) } }
        waitForIdle()
        check()
        state.close()
    }

    @Test
    fun buttonPresentWithActivePrinter() =
        run(listOf(printerOf(1)), setOf(PRINTING_JOBS_READ)) {
            onNodeWithTag("document-print-hotel").assertIsDisplayed()
        }

    @Test
    fun buttonAbsentWithoutActivePrinter() =
        run(listOf(printerOf(1).copy(active = false)), setOf(PRINTING_JOBS_READ)) {
            onNodeWithTag("document-print-hotel").assertDoesNotExist()
        }

    @Test
    fun buttonAbsentWithoutPermission() =
        run(listOf(printerOf(1)), emptySet()) {
            onNodeWithTag("document-print-hotel").assertDoesNotExist()
        }
}
