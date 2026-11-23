package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.facade.AttachmentContent
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val ATTACH_READ = "guests.attachments.read"
private const val PHOTO = "guests.id-document-photo"
private const val PDF = "guests.document-pdf"
private const val NOTICE = "O arquivo contém dados pessoais do hóspede. Guarde-o só em local protegido."
private const val RENDER_TIMEOUT_MILLIS = 30_000L

/** O visualizador do anexo na aba: a imagem ou o PDF (sem "Imprimir"), o aviso antes de salvar e o "Fechar". */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class GuestAttachmentViewerTest {
    private val folder: Path = createTempDirectory("anexos-visualizador")
    private val maria = guest(fullName = "Maria Teste")
    private val guestId = maria.id.toString()
    private val targets = ArrayDeque<Path?>()
    private val names = mutableListOf<String>()
    private val saver =
        SaveLocationChooser {
            names += it
            targets.removeFirstOrNull()
        }

    // Despachantes imediatos: o salvar termina dentro do clique, sem relógio de teste.
    private val tools = GuestFileTools({ null }, saver, UnconfinedTestDispatcher(), UnconfinedTestDispatcher())

    @AfterTest
    @OptIn(ExperimentalPathApi::class)
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun source(
        purpose: String,
        bytes: ByteArray,
        contentType: String,
    ): Pair<FakeGuestSource, String> {
        val item = attachment(maria.id, purpose, bytes.size.toLong(), contentType)
        val source =
            FakeGuestSource().apply {
                profiles[guestId] = GuestVersion(maria, "\"1\"")
                attachmentLists[guestId] = mutableListOf(item)
                contents[item.fileId.toString()] = AttachmentContent(bytes, contentType)
            }
        return source to item.fileId.toString()
    }

    private fun ComposeUiTest.openAttachment(
        source: FakeGuestSource,
        fileId: String,
    ) {
        setContent { ZenyTheme { GuestProfileDialog(source, guestId, setOf(READ, ATTACH_READ), files = tools) {} } }
        waitForIdle()
        click("guest-tab-attachments")
        click("guest-attachment-open-$fileId")
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.press(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun written(): List<Path> = Files.list(folder).use { it.toList() }

    @Test
    fun imageOpensAndSaveWarnsBeforeWritingOnlyTheChosenPath() =
        runComposeUiTest {
            val png = samplePng()
            val (source, fileId) = source(PHOTO, png, "image/png")
            openAttachment(source, fileId)

            onNodeWithTag("guest-attachment-image").assertExists()
            assertEquals(listOf(fileId), source.downloadCalls)

            press("guest-attachment-save")
            onNodeWithText(NOTICE).assertExists()
            assertTrue(names.isEmpty(), "o diálogo de salvar abriu antes do aviso")
            press("guest-attachment-save-notice-cancel")
            assertTrue(names.isEmpty() && written().isEmpty(), "cancelar o aviso gravou")

            targets.addLast(null)
            press("guest-attachment-save")
            press("guest-attachment-save-notice-confirm")
            assertTrue(written().isEmpty(), "cancelar o diálogo gravou")

            val target = folder.resolve("escolhido.png")
            targets.addLast(target)
            press("guest-attachment-save")
            press("guest-attachment-save-notice-confirm")
            onNodeWithText("Arquivo salvo.").assertExists()
            assertEquals(listOf(target), written())
            assertContentEquals(png, Files.readAllBytes(target))
            assertEquals(List(2) { "anexo-foto-documento.png" }, names)

            press("guest-attachment-close")
            assertFalse(exists("guest-attachment-viewer"), "o visualizador não fechou")
        }

    @Test
    fun pdfOpensWithoutPrintAndWarnsBeforeSaving() =
        runComposeUiTest {
            val pdf = samplePdf()
            val (source, fileId) = source(PDF, pdf, "application/pdf")
            openAttachment(source, fileId)

            waitUntil(timeoutMillis = RENDER_TIMEOUT_MILLIS) { exists("pdf-page") }
            assertFalse(exists("pdf-print"), "o anexo oferece Imprimir")

            val target = folder.resolve("documento.pdf")
            targets.addLast(target)
            press("pdf-save")
            onNodeWithText(NOTICE).assertExists()
            assertTrue(names.isEmpty(), "o diálogo de salvar abriu antes do aviso")
            press("pdf-save-notice-confirm")
            waitUntil(timeoutMillis = RENDER_TIMEOUT_MILLIS) { exists("pdf-status") }

            assertEquals(listOf("anexo-documento.pdf"), names)
            assertContentEquals(pdf, Files.readAllBytes(target))
            assertEquals(listOf(target), written())

            press("pdf-close")
            assertFalse(exists("guest-attachment-viewer"))
        }

    @Test
    fun unreadableImageShowsTheMessageAndStillOffersSave() =
        runComposeUiTest {
            val (source, fileId) = source(PHOTO, "não é imagem".toByteArray(), "image/png")
            openAttachment(source, fileId)

            onNodeWithText("Não foi possível abrir o arquivo.").assertExists()
            assertFalse(exists("guest-attachment-image"))
            onNodeWithTag("guest-attachment-save").assertExists()
        }

    @Test
    fun unreadablePdfShowsTheAttachmentMessageAndStillOffersSave() =
        runComposeUiTest {
            val (source, fileId) = source(PDF, "não é PDF".toByteArray(), "application/pdf")
            openAttachment(source, fileId)

            waitUntil(timeoutMillis = RENDER_TIMEOUT_MILLIS) {
                onAllNodesWithText("Não foi possível abrir o arquivo.").fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag("pdf-save").assertExists()
        }

    @Test
    fun closingTheProfileClosesTheViewer() =
        runComposeUiTest {
            val (source, fileId) = source(PHOTO, samplePng(), "image/png")
            var open by mutableStateOf(true)
            setContent {
                ZenyTheme {
                    if (open) GuestProfileDialog(source, guestId, setOf(READ, ATTACH_READ), files = tools) {}
                }
            }
            waitForIdle()
            click("guest-tab-attachments")
            click("guest-attachment-open-$fileId")
            onNodeWithTag("guest-attachment-image").assertExists()

            open = false
            waitForIdle()

            assertFalse(exists("guest-attachment-viewer"))
        }
}
