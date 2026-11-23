package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AttachmentContent
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.pdf.OpenFileChooser
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.design.pdf.SaveResult
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ATAQUE_ALL_READ = "guests.profiles.read"
private const val ATAQUE_ATTACH_READ = "guests.attachments.read"
private const val ATAQUE_ATTACH_MANAGE = "guests.attachments.manage"
private const val ATAQUE_PHOTO = "guests.id-document-photo"
private const val ATAQUE_PDF = "guests.document-pdf"
private const val ATAQUE_TEN_MEGABYTES = 10L * 1024 * 1024
private val ATAQUE_PERMISSIONS = setOf(ATAQUE_ALL_READ, ATAQUE_ATTACH_READ, ATAQUE_ATTACH_MANAGE)

/**
 * Ataque à aba Anexos e ao visualizador: o tipo baixado ausente ou trocado, o conteúdo que não casa com o tipo, o PDF
 * fechado com o visualizador, fechar durante o salvar, abrir durante a retirada, o seletor que falha ou é cancelado,
 * nomes de arquivo hostis, o teto de 10 MB na borda e a nova tentativa depois de o perfil deixar de ser `ACTIVE`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestAttachmentsAtaqueTest {
    private val folder: Path = createTempDirectory("anexos-ataque")
    private val chosen = ArrayDeque<Path?>()
    private var chooserFailure: Exception? = null
    private val opener =
        OpenFileChooser { _ ->
            chooserFailure?.let { failure ->
                chooserFailure = null
                throw failure
            }
            chosen.removeFirstOrNull()
        }
    private var saveAnswer: () -> Path? = { null }
    private val saver = SaveLocationChooser { saveAnswer() }
    private val active = GuestVersion(guest(), "\"1\"")
    private val guestId = active.guest.id.toString()

    @AfterTest
    @OptIn(ExperimentalPathApi::class)
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun TestScope.profile(
        source: FakeGuestSource,
        version: GuestVersion = active,
    ): GuestProfileState {
        source.profiles[version.guest.id.toString()] = version
        val tools =
            GuestFileTools(opener, saver, StandardTestDispatcher(testScheduler), StandardTestDispatcher(testScheduler))
        return GuestProfileState(source, version.guest.id.toString(), ATAQUE_PERMISSIONS, backgroundScope, tools)
            .also {
                runCurrent()
                it.selectTab(GuestTab.ATTACHMENTS)
                runCurrent()
            }
    }

    /** Um anexo na lista com o tipo [listed] e o download com os [bytes] e o tipo [downloaded]. */
    private fun FakeGuestSource.stored(
        purpose: String,
        listed: String,
        bytes: ByteArray,
        downloaded: String?,
    ): String {
        val item = attachment(active.guest.id, purpose, bytes.size.toLong(), listed)
        attachmentLists.getOrPut(guestId) { mutableListOf() } += item
        contents[item.fileId.toString()] = AttachmentContent(bytes, downloaded)
        return item.fileId.toString()
    }

    private fun TestScope.open(
        state: GuestProfileState,
        fileId: String,
    ) {
        state.attachments.openAttachment(fileId)
        runCurrent()
    }

    private fun TestScope.send(
        state: GuestProfileState,
        path: Path?,
        purpose: String = ATAQUE_PHOTO,
    ) {
        state.attachments.uploadPurpose = purpose
        chosen.addLast(path)
        state.attachments.upload()
        runCurrent()
    }

    private fun file(
        name: String,
        bytes: ByteArray = byteArrayOf(1, 2, 3),
    ): Path = folder.resolve(name).also { it.writeBytes(bytes) }

    @Test
    fun missingDownloadedTypeFallsBackToTheListedPdf() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(ATAQUE_PDF, "application/pdf", samplePdf(), null)
            val state = profile(source)

            open(state, fileId)

            val document = assertIs<GuestAttachmentViewer.Document>(state.attachments.viewer)
            assertEquals("anexo-documento.pdf", document.suggestedName)
            assertTrue(document.document.open(), "o PDF real abre pelo visualizador do design")
        }

    @Test
    fun pdfTypeWithParametersAndUppercaseStillOpensAsPdf() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(ATAQUE_PDF, "application/pdf", samplePdf(), "Application/PDF; charset=binary")
            val state = profile(source)

            open(state, fileId)

            val document = assertIs<GuestAttachmentViewer.Document>(state.attachments.viewer)
            assertTrue(document.document.open())
        }

    @Test
    fun typeAndContentSwappedShowTheMessageWithoutBreaking() =
        runTest {
            val source = FakeGuestSource()
            val pdfAsPng = source.stored(ATAQUE_PHOTO, "image/png", samplePdf(), "image/png")
            val pngAsPdf = source.stored(ATAQUE_PDF, "application/pdf", samplePng(), "application/pdf")
            val state = profile(source)

            open(state, pdfAsPng)
            val picture = assertIs<GuestAttachmentViewer.Picture>(state.attachments.viewer)
            assertNull(picture.image)
            assertEquals(GuestText.ATTACHMENT_NOT_OPENED, picture.message)

            state.attachments.closeViewer()
            open(state, pngAsPdf)
            val document = assertIs<GuestAttachmentViewer.Document>(state.attachments.viewer)
            assertFalse(document.document.open())
            assertEquals(GuestText.ATTACHMENT_NOT_OPENED, document.document.error)
        }

    /**
     * Review Focus 4: conteúdo de "tipo diferente do declarado" mostra a mensagem. Um PNG declarado como `text/html`
     * (nem imagem, nem PDF) não deve ser decodificado e mostrado como imagem.
     */
    @Test
    fun contentDeclaredAsNeitherImageNorPdfIsNotShownAsAnImage() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(ATAQUE_PHOTO, "image/png", samplePng(), "text/html")
            val state = profile(source)

            open(state, fileId)

            val picture = assertIs<GuestAttachmentViewer.Picture>(state.attachments.viewer)
            assertNull(picture.image, "um conteúdo declarado como text/html foi decodificado como imagem")
            assertEquals(GuestText.ATTACHMENT_NOT_OPENED, picture.message)
        }

    @Test
    fun hidingTheViewerClosesThePdfDocumentEveryWay() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(ATAQUE_PDF, "application/pdf", samplePdf(), "application/pdf")
            val state = profile(source)
            val ways =
                listOf<Pair<String, () -> Unit>>(
                    "fechar o visualizador" to { state.attachments.closeViewer() },
                    "trocar de aba" to {
                        state.selectTab(GuestTab.DATA)
                        state.selectTab(GuestTab.ATTACHMENTS)
                    },
                    "reler o perfil" to { state.reload() },
                    "fechar o perfil" to { state.close() },
                )
            for ((way, hide) in ways) {
                open(state, fileId)
                val document = assertIs<GuestAttachmentViewer.Document>(state.attachments.viewer, way)
                hide()
                runCurrent()
                assertNull(state.attachments.viewer, way)
                assertFalse(document.document.open(), "o documento ficou aberto depois de $way")
            }
        }

    @Test
    fun closingTheViewerDuringThePictureSaveStillWritesTheWholeFile() =
        runTest {
            val source = FakeGuestSource()
            val png = samplePng()
            val fileId = source.stored(ATAQUE_PHOTO, "image/png", png, "image/png")
            val state = profile(source)
            open(state, fileId)
            val picture = assertIs<GuestAttachmentViewer.Picture>(state.attachments.viewer)
            val target = folder.resolve("escolhido.png")
            saveAnswer = {
                state.attachments.closeViewer()
                target
            }

            val saved = async { picture.save() }
            runCurrent()

            assertEquals(SaveResult.Saved, saved.await())
            assertNull(state.attachments.viewer)
            assertContentEquals(png, Files.readAllBytes(target))
        }

    @Test
    fun closingTheViewerDuringThePdfSaveStillWritesTheWholeFile() =
        runTest {
            val source = FakeGuestSource()
            val pdf = samplePdf()
            val fileId = source.stored(ATAQUE_PDF, "application/pdf", pdf, "application/pdf")
            val state = profile(source)
            open(state, fileId)
            val document = assertIs<GuestAttachmentViewer.Document>(state.attachments.viewer)
            val target = folder.resolve("escolhido.pdf")
            saveAnswer = {
                state.attachments.closeViewer()
                target
            }

            val saved = async { document.actions.save() }
            runCurrent()

            assertEquals(SaveResult.Saved, saved.await())
            assertContentEquals(pdf, Files.readAllBytes(target))
        }

    @Test
    fun openingWhileTheSameAttachmentIsBeingRemovedShowsTheMessageAndTheListEmpties() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(ATAQUE_PHOTO, "image/png", samplePng(), "image/png")
            val state = profile(source)
            val gate = CompletableDeferred<Unit>()
            source.attachmentGate = gate
            state.attachments.remove(fileId)
            state.attachments.confirmRemoval()
            runCurrent()
            source.downloadFailure = ApiError.Problem(404, "FILE_NOT_FOUND", null, emptyList())

            open(state, fileId)

            assertNull(state.attachments.viewer)
            assertEquals("O arquivo não foi encontrado.", state.attachments.error)
            assertTrue(state.writeBusy, "a retirada segue com a trava")
            gate.complete(Unit)
            runCurrent()
            assertFalse(state.writeBusy)
            assertTrue(state.attachments.items.isEmpty())
            assertNull(state.attachments.opening)
        }

    @Test
    fun anonymizedProfileOffersRemoveButNotUpload() =
        runTest {
            val source = FakeGuestSource()
            val anonymized = GuestVersion(guest(status = GuestResponse.Status.ANONYMIZED), "\"3\"")
            val item = attachment(anonymized.guest.id)
            source.attachmentLists[anonymized.guest.id.toString()] = mutableListOf(item)
            val state = profile(source, anonymized)

            assertFalse(state.attachments.canUpload)
            assertTrue(state.attachments.canRemove)
            state.attachments.remove(item.fileId.toString())
            state.attachments.confirmRemoval()
            runCurrent()

            val expected = anonymized.guest.id.toString() to item.fileId.toString()
            assertEquals(listOf(expected), source.removeAttachmentCalls)
        }

    @Test
    fun aChooserThatThrowsReleasesTheLockAndSaysWhy() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            chooserFailure = IllegalStateException("sem tela")

            send(state, null)

            assertEquals(GuestText.ATTACHMENT_UNREADABLE, state.attachments.error)
            assertFalse(state.writeBusy, "a trava ficou presa depois do seletor falhar")
            assertFalse(state.attachments.busy)
            assertTrue(source.uploadCalls.isEmpty())
            assertTrue(state.attachments.canUpload)
        }

    @Test
    fun cancellingTheChooserAfterAFailureDiscardsTheIntent() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            val photo = file("foto.png")
            source.uploadFailure = ApiError.Problem(422, "GUEST_ATTACHMENT_INVALID", null, emptyList())
            send(state, photo)
            assertTrue(state.attachments.canRetry)

            send(state, null)

            assertFalse(state.attachments.canRetry, "o seletor cancelado deixou o \"Tentar de novo\" velho")
            assertFalse(state.writeBusy)
            send(state, photo)
            assertEquals(2, source.uploadCalls.size)
            assertNotEquals(source.uploadCalls[0].clientFileId, source.uploadCalls[1].clientFileId)
        }

    @Test
    fun hostileFileNamesAreRefusedByTheExtensionAndTheAcceptedOneGoesLowercase() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            val photoRefused = listOf("foto.png.exe", ".png", "foto.png.", "documento.pdf", "foto")
            for (name in photoRefused) {
                send(state, file(name))
                assertEquals(GuestText.ATTACHMENT_PHOTO_EXTENSION, state.attachments.error, name)
            }
            send(state, file("foto.jpg.pdf"), ATAQUE_PHOTO)
            assertEquals(GuestText.ATTACHMENT_PHOTO_EXTENSION, state.attachments.error)
            send(state, file("termo.pdf.png"), ATAQUE_PDF)
            assertEquals(GuestText.ATTACHMENT_PDF_EXTENSION, state.attachments.error)
            assertTrue(source.uploadCalls.isEmpty())

            send(state, file("TERMO.PDF"), ATAQUE_PDF)
            send(state, file("Foto.PnG"), ATAQUE_PHOTO)

            assertEquals(listOf("pdf", "png"), source.uploadCalls.map { it.extension })
            assertNull(state.attachments.error)
        }

    @Test
    fun exactlyTenMegabytesIsSentAndOneByteMoreIsRefused() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            val limit = folder.resolve("limite.png")
            RandomAccessFile(limit.toFile(), "rw").use { it.setLength(ATAQUE_TEN_MEGABYTES) }
            val over = folder.resolve("acima.png")
            RandomAccessFile(over.toFile(), "rw").use { it.setLength(ATAQUE_TEN_MEGABYTES + 1) }

            send(state, over)
            assertEquals(GuestText.ATTACHMENT_TOO_LARGE, state.attachments.error)
            assertTrue(source.uploadCalls.isEmpty())

            send(state, limit)
            val sent = source.uploadCalls.single()
            assertEquals(ATAQUE_TEN_MEGABYTES.toInt(), sent.bytes.size)
            assertEquals(GuestText.ATTACHMENT_SENT, state.attachments.notice)
        }

    @Test
    fun theProfileCannotBeDismissedWhileAnUploadOrARemovalIsInFlight() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(ATAQUE_PHOTO, "image/png", samplePng(), "image/png")
            val state = profile(source)
            val gate = CompletableDeferred<Unit>()
            source.attachmentGate = gate

            send(state, file("foto.png"))
            assertEquals(1, source.uploadCalls.size)
            assertFalse(state.canDismiss, "o perfil fecharia com o envio em voo")
            gate.complete(Unit)
            runCurrent()
            assertTrue(state.canDismiss)

            val second = CompletableDeferred<Unit>()
            source.attachmentGate = second
            state.attachments.remove(fileId)
            state.attachments.confirmRemoval()
            runCurrent()
            assertEquals(1, source.removeAttachmentCalls.size)
            assertFalse(state.canDismiss, "o perfil fecharia com a retirada em voo")
            second.complete(Unit)
            runCurrent()
            assertTrue(state.canDismiss)
        }

    @Test
    fun retryIsRefusedAfterTheRereadProfileIsNoLongerActive() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            source.uploadFailure = ApiError.Problem(422, "GUEST_ATTACHMENT_INVALID", null, emptyList())
            send(state, file("foto.png"))
            assertTrue(state.attachments.canRetry)

            val merged = guest(id = active.guest.id, status = GuestResponse.Status.MERGED)
            source.profiles[guestId] = GuestVersion(merged, "\"2\"")
            state.reload()
            runCurrent()
            assertEquals(GuestResponse.Status.MERGED, assertNotNull(state.version).guest.status)

            assertFalse(state.attachments.canRetry)
            state.attachments.retry()
            runCurrent()
            assertEquals(1, source.uploadCalls.size, "a nova tentativa foi ao servidor num perfil MERGED")
            assertFalse(state.writeBusy)
        }
}
