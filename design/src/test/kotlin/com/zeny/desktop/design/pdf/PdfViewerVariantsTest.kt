package com.zeny.desktop.design.pdf

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

private const val NOTICE = "O arquivo contém dados pessoais do hóspede. Guarde-o só em local protegido."
private const val FILE_UNREADABLE = "Não foi possível abrir o arquivo."
private const val CARD_UNREADABLE = "Não foi possível abrir a ficha."

/** As variantes do visualizador (sem "Imprimir", aviso antes de salvar, mensagem de ilegível) e os padrões. */
@OptIn(ExperimentalTestApi::class)
class PdfViewerVariantsTest {
    private val docExecutor = Executors.newSingleThreadExecutor { Thread(it, "variants-doc") }
    private val uiExecutor = Executors.newSingleThreadExecutor { Thread(it, "variants-ui") }
    private val ioExecutor = Executors.newSingleThreadExecutor { Thread(it, "variants-io") }
    private val scope = CoroutineScope(SupervisorJob())
    private val bytes = SamplePdf.threePages()
    private val folder: Path = Files.createTempDirectory("pdf-viewer-variants")
    private val chooserCalls = AtomicInteger()
    private val printCalls = AtomicInteger()
    private val printGate = CountDownLatch(0).let { AtomicReference(it) }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        docExecutor.shutdownNow()
        uiExecutor.shutdownNow()
        ioExecutor.shutdownNow()
        folder.toFile().deleteRecursively()
    }

    private fun state(content: ByteArray = bytes) =
        PdfDocumentState(content, scope, docExecutor.asCoroutineDispatcher())

    private fun actions() =
        PdfActions(
            bytes,
            "anexo.pdf",
            {
                chooserCalls.incrementAndGet()
                folder.resolve(it)
            },
            {
                printCalls.incrementAndGet()
                printGate.get().await()
                PrintOutcome.PRINTED
            },
            uiExecutor.asCoroutineDispatcher(),
            ioExecutor.asCoroutineDispatcher(),
        )

    private fun ComposeUiTest.show(
        document: PdfDocumentState,
        printable: Boolean = true,
        saveNotice: String? = null,
    ) = showViewer(document) {
        PdfViewer("Anexo", document, actions(), {}, printable = printable, saveNotice = saveNotice)
    }

    /** Mostra o [viewer] e espera a primeira renderização (ou o erro), como nos testes de impressão. */
    private fun ComposeUiTest.showViewer(
        document: PdfDocumentState,
        viewer: @Composable () -> Unit,
    ) {
        setContent { ZenyTheme { viewer() } }
        waitUntil(timeoutMillis = TIMEOUT_MS) { document.image != null || document.error != null }
        waitForIdle()
    }

    private fun files() = Files.list(folder).use { it.count() }

    @Test
    fun defaultsKeepPrintAndSaveWithoutNotice() =
        runComposeUiTest {
            // Sem printable nem saveNotice: prova os padrões de quem já chama (ficha, confirmação, extrato).
            val document = state()
            showViewer(document) { PdfViewer("Ficha de registro", document, actions(), {}) }
            onNodeWithTag("pdf-print").assertExists()
            onNodeWithTag("pdf-save").performClick()
            waitUntil(timeoutMillis = TIMEOUT_MS) { onAllStatus("Arquivo salvo.") }
            onNodeWithTag("pdf-save-notice").assertDoesNotExist()
            assertEquals(1, chooserCalls.get())
            assertEquals(1L, files())
        }

    @Test
    fun notPrintableHidesPrint() =
        runComposeUiTest {
            show(state(), printable = false)
            onNodeWithTag("pdf-print").assertDoesNotExist()
            onNodeWithText("Imprimir").assertDoesNotExist()
            onNodeWithTag("pdf-save").assertExists()
            assertEquals(0, printCalls.get())
        }

    @Test
    fun saveNoticeIsShownBeforeWritingAndConfirmSaves() =
        runComposeUiTest {
            show(state(), saveNotice = NOTICE)
            onNodeWithTag("pdf-save").performClick()
            waitForIdle()
            onNodeWithTag("pdf-save-notice").assertIsDisplayed()
            onNodeWithText(NOTICE).assertIsDisplayed()
            assertEquals(0, chooserCalls.get(), "o aviso vem antes do diálogo de salvar")
            assertEquals(0L, files())
            onNodeWithTag("pdf-save-notice-confirm").performClick()
            waitUntil(timeoutMillis = TIMEOUT_MS) { onAllStatus("Arquivo salvo.") }
            onNodeWithTag("pdf-save-notice").assertDoesNotExist()
            assertEquals(1, chooserCalls.get())
            assertEquals(1L, files())
        }

    @Test
    fun saveNoticeCannotContinueWhilePrinting() =
        runComposeUiTest {
            val release = CountDownLatch(1)
            printGate.set(release)
            show(state(), saveNotice = NOTICE)
            onNodeWithTag("pdf-save").performClick()
            waitForIdle()
            onNodeWithTag("pdf-print").performClick()
            waitUntil(timeoutMillis = TIMEOUT_MS) { printCalls.get() == 1 }
            onNodeWithTag("pdf-save-notice-confirm").assertIsNotEnabled()
            release.countDown()
            waitUntil(timeoutMillis = TIMEOUT_MS) { onAllStatus("Enviado para a impressora.") }
            onNodeWithTag("pdf-save-notice-confirm").assertIsEnabled()
            assertEquals(0, chooserCalls.get())
        }

    @Test
    fun cancellingTheSaveNoticeWritesNothing() =
        runComposeUiTest {
            show(state(), saveNotice = NOTICE)
            onNodeWithTag("pdf-save").performClick()
            waitForIdle()
            onNodeWithTag("pdf-save-notice-cancel").performClick()
            waitForIdle()
            onNodeWithTag("pdf-save-notice").assertDoesNotExist()
            assertEquals(0, chooserCalls.get())
            assertEquals(0L, files())
        }

    @Test
    fun unreadableMessageDefaultsToTheRegistrationCard() {
        val broken = state(byteArrayOf(1, 2, 3))
        assertFalse(runBlocking { broken.open() })
        assertEquals(CARD_UNREADABLE, broken.error)
        broken.close()
    }

    @Test
    fun unreadableMessageIsConfigurableAndSaveIsStillOffered() =
        runComposeUiTest {
            val broken =
                PdfDocumentState(
                    byteArrayOf(1, 2, 3),
                    scope,
                    docExecutor.asCoroutineDispatcher(),
                    unreadableMessage = FILE_UNREADABLE,
                )
            show(broken, printable = false, saveNotice = NOTICE)
            onNodeWithText(FILE_UNREADABLE).assertIsDisplayed()
            onNodeWithText(CARD_UNREADABLE).assertDoesNotExist()
            onNodeWithTag("pdf-save").performClick()
            waitForIdle()
            onNodeWithTag("pdf-save-notice-confirm").performClick()
            waitUntil(timeoutMillis = TIMEOUT_MS) { onAllStatus("Arquivo salvo.") }
            assertEquals(1L, files())
        }

    private fun ComposeUiTest.onAllStatus(text: String) = onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private companion object {
        const val TIMEOUT_MS = 15_000L
    }
}
