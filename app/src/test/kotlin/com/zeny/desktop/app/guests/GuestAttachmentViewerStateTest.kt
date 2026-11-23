package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AttachmentContent
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.design.pdf.SaveResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val READ = "guests.profiles.read"
private const val ATTACH_READ = "guests.attachments.read"
private const val PHOTO = "guests.id-document-photo"
private const val MINOR = "guests.minor-authorization-photo"
private const val PDF = "guests.document-pdf"
private const val NOT_OPENED = "Não foi possível abrir o arquivo."

/** O seletor de salvar falso: devolve os destinos preparados, na ordem, e guarda os nomes sugeridos. */
private class FakeSaveChooser : SaveLocationChooser {
    val names = mutableListOf<String>()
    val answers = ArrayDeque<Path?>()

    override fun choose(suggestedName: String): Path? {
        names += suggestedName
        return answers.removeFirstOrNull()
    }
}

/**
 * "Abrir" um anexo: o download pela porta, a imagem decodificada pelo Skia em memória, o PDF pelo visualizador do
 * `design` sem "Imprimir", o conteúdo que não abre, o link vencido e os bytes que somem com o visualizador.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestAttachmentViewerStateTest {
    private val folder: Path = createTempDirectory("anexos-abrir")
    private val saver = FakeSaveChooser()
    private val active = GuestVersion(guest(), "\"1\"")
    private val guestId = active.guest.id.toString()

    @AfterTest
    @OptIn(ExperimentalPathApi::class)
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun TestScope.tools() =
        GuestFileTools(
            { null },
            saver,
            StandardTestDispatcher(testScheduler),
            StandardTestDispatcher(testScheduler),
        )

    /** Um anexo na lista, com o conteúdo que o download devolve. */
    private fun FakeGuestSource.stored(
        purpose: String,
        bytes: ByteArray,
        contentType: String?,
    ): String {
        val item = attachment(active.guest.id, purpose, bytes.size.toLong(), contentType ?: "image/png")
        attachmentLists.getOrPut(guestId) { mutableListOf() } += item
        contents[item.fileId.toString()] = AttachmentContent(bytes, contentType)
        return item.fileId.toString()
    }

    private fun TestScope.profile(
        source: FakeGuestSource,
        files: GuestFileTools? = tools(),
    ): GuestProfileState {
        source.profiles[guestId] = active
        return GuestProfileState(source, guestId, setOf(READ, ATTACH_READ), backgroundScope, files).also {
            runCurrent()
            it.selectTab(GuestTab.ATTACHMENTS)
            runCurrent()
        }
    }

    private fun TestScope.open(
        state: GuestProfileState,
        fileId: String,
    ) {
        state.attachments.openAttachment(fileId)
        runCurrent()
    }

    @Test
    fun openDownloadsAndShowsThePngDecodedInMemory() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(PHOTO, samplePng(), "image/png")
            val state = profile(source)
            assertTrue(state.attachments.canOpen)

            open(state, fileId)

            assertEquals(listOf(fileId), source.downloadCalls)
            val picture = assertIs<GuestAttachmentViewer.Picture>(state.attachments.viewer)
            val image = assertNotNull(picture.image, "o PNG não foi decodificado")
            assertEquals(SAMPLE_WIDTH, image.width)
            assertEquals(SAMPLE_HEIGHT, image.height)
            assertEquals("Foto de documento", picture.title)
            assertNull(state.attachments.opening)
            assertFalse(state.writeBusy, "abrir não é escrita do perfil")
        }

    @Test
    fun jpegIsDecodedToo() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(MINOR, sampleJpeg(), "image/jpeg")
            val state = profile(source)

            open(state, fileId)

            val picture = assertIs<GuestAttachmentViewer.Picture>(state.attachments.viewer)
            assertNotNull(picture.image)
            assertEquals("anexo-autorizacao-menor.jpg", picture.suggestedName)
        }

    @Test
    fun pdfOpensInThePdfViewerWithTheAttachmentMessage() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(PDF, "não é PDF".toByteArray(), "application/pdf")
            val state = profile(source)

            open(state, fileId)

            val document = assertIs<GuestAttachmentViewer.Document>(state.attachments.viewer)
            assertEquals("Documento em PDF", document.title)
            assertEquals("anexo-documento.pdf", document.suggestedName)
            assertFalse(document.document.open())
            assertEquals(NOT_OPENED, document.document.error)
        }

    @Test
    fun unreadableContentShowsTheMessageAndStillOffersSave() =
        runTest {
            val source = FakeGuestSource()
            val corrupt = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2)
            val fileId = source.stored(PHOTO, corrupt, "image/png")
            val unknown = source.stored(PHOTO, "texto".toByteArray(), "text/plain")
            val state = profile(source)

            open(state, fileId)
            val picture = assertIs<GuestAttachmentViewer.Picture>(state.attachments.viewer)
            assertNull(picture.image)
            assertEquals(NOT_OPENED, picture.message)
            val target = folder.resolve("salvo.png")
            saver.answers.addLast(target)
            val saved = async { picture.save() }
            runCurrent()
            assertEquals(SaveResult.Saved, saved.await())
            assertContentEquals(corrupt, Files.readAllBytes(target))

            state.attachments.closeViewer()
            open(state, unknown)
            val other = assertIs<GuestAttachmentViewer.Picture>(state.attachments.viewer)
            assertNull(other.image)
            assertEquals(NOT_OPENED, other.message)
            assertEquals("anexo-foto-documento.bin", other.suggestedName)
        }

    @Test
    fun saveWritesOnlyTheChosenPathAndCancelWritesNothing() =
        runTest {
            val source = FakeGuestSource()
            val png = samplePng()
            val fileId = source.stored(PHOTO, png, "image/png")
            val state = profile(source)
            open(state, fileId)
            val picture = assertIs<GuestAttachmentViewer.Picture>(state.attachments.viewer)

            saver.answers.addLast(null)
            val cancelled = async { picture.save() }
            runCurrent()
            assertEquals(SaveResult.Cancelled, cancelled.await())
            assertEquals(emptyList(), Files.list(folder).use { it.toList() })

            val target = folder.resolve("escolhido.png")
            saver.answers.addLast(target)
            val saved = async { picture.save() }
            runCurrent()
            assertEquals(SaveResult.Saved, saved.await())
            assertEquals(listOf("anexo-foto-documento.png", "anexo-foto-documento.png"), saver.names)
            assertContentEquals(png, Files.readAllBytes(target))
            assertEquals(listOf(target), Files.list(folder).use { it.toList() })
        }

    @Test
    fun saveFailureIsAMessageNotACrash() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(PHOTO, samplePng(), "image/png")
            val state = profile(source)
            open(state, fileId)
            val picture = assertIs<GuestAttachmentViewer.Picture>(state.attachments.viewer)

            saver.answers.addLast(folder.resolve("pasta-que-nao-existe").resolve("foto.png"))
            val failed = async { picture.save() }
            runCurrent()

            assertEquals(SaveResult.Failed("Não foi possível salvar o arquivo."), failed.await())
        }

    @Test
    fun pdfSaveSuggestsTheNeutralName() =
        runTest {
            val source = FakeGuestSource()
            val bytes = "%PDF-1.4 fictício".toByteArray()
            val fileId = source.stored(PDF, bytes, "application/pdf")
            val state = profile(source)
            open(state, fileId)
            val document = assertIs<GuestAttachmentViewer.Document>(state.attachments.viewer)

            val target = folder.resolve("documento.pdf")
            saver.answers.addLast(target)
            val saved = async { document.actions.save() }
            runCurrent()

            assertEquals(SaveResult.Saved, saved.await())
            assertEquals(listOf("anexo-documento.pdf"), saver.names)
            assertContentEquals(bytes, Files.readAllBytes(target))
        }

    @Test
    fun expiredDownloadShowsTheMessageAndOpenAsksForANewUrl() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(PHOTO, samplePng(), "image/png")
            val state = profile(source)
            source.downloadFailure = ApiError.Problem(403, "DOWNLOAD_URL_EXPIRED", "expirou", emptyList())

            open(state, fileId)

            assertEquals("O link de download expirou. Peça um novo.", state.attachments.error)
            assertNull(state.attachments.viewer)
            assertTrue(state.attachments.canOpen)

            open(state, fileId)

            assertEquals(listOf(fileId, fileId), source.downloadCalls, "a segunda abertura não pediu um link novo")
            assertNotNull(state.attachments.viewer)
            assertNull(state.attachments.error)
        }

    @Test
    fun onlyOneDownloadAtATime() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(PHOTO, samplePng(), "image/png")
            val state = profile(source)
            val gate = CompletableDeferred<Unit>()
            source.downloadGate = gate

            open(state, fileId)
            assertEquals(fileId, state.attachments.opening)
            assertFalse(state.attachments.canOpen)
            open(state, fileId)
            gate.complete(Unit)
            runCurrent()

            assertEquals(1, source.downloadCalls.size)
            assertNotNull(state.attachments.viewer)
        }

    @Test
    fun withoutFileToolsThereIsNoOpen() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(PHOTO, samplePng(), "image/png")
            val state = profile(source, files = null)

            assertFalse(state.attachments.canOpen)
            open(state, fileId)

            assertTrue(source.downloadCalls.isEmpty())
            assertNull(state.attachments.viewer)
        }

    @Test
    fun viewerClosesAndDropsTheBytes() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(PHOTO, samplePng(), "image/png")
            val pdfId = source.stored(PDF, "%PDF-1.4 fictício".toByteArray(), "application/pdf")
            val state = profile(source)
            val ways: List<Pair<String, () -> Unit>> =
                listOf(
                    "Fechar" to { state.attachments.closeViewer() },
                    "trocar de aba" to {
                        state.selectTab(GuestTab.DATA)
                        state.selectTab(GuestTab.ATTACHMENTS)
                    },
                    "reler" to { state.reload() },
                )
            for ((way, act) in ways) {
                for (id in listOf(fileId, pdfId)) {
                    open(state, id)
                    assertNotNull(state.attachments.viewer, "$way: não abriu")
                    act()
                    runCurrent()
                    assertNull(state.attachments.viewer, "$way: o visualizador guardou os bytes")
                }
            }

            // Um download em voo ao fechar o visualizador não o reabre ao chegar.
            val gate = CompletableDeferred<Unit>()
            source.downloadGate = gate
            open(state, fileId)
            state.selectTab(GuestTab.DATA)
            gate.complete(Unit)
            runCurrent()
            assertNull(state.attachments.viewer, "o download em voo abriu depois de trocar de aba")
            assertNull(state.attachments.opening)
            source.downloadGate = null

            // Fechar o perfil (e trocar de sessão, que fecha o perfil) solta os bytes.
            state.selectTab(GuestTab.ATTACHMENTS)
            open(state, fileId)
            assertNotNull(state.attachments.viewer)
            state.close()
            assertNull(state.attachments.viewer, "fechar o perfil guardou os bytes")
            assertFalse(state.attachments.canOpen)
        }

    @Test
    fun suggestedNamesAreNeutral() {
        assertEquals("anexo-foto-documento.png", GuestText.attachmentFileName(PHOTO, "image/png"))
        assertEquals("anexo-autorizacao-menor.jpg", GuestText.attachmentFileName(MINOR, "image/jpeg"))
        assertEquals("anexo-documento.pdf", GuestText.attachmentFileName(PDF, "application/pdf"))
        assertEquals("anexo-documento.pdf", GuestText.attachmentFileName(PDF, "Application/PDF; charset=x"))
        assertEquals("anexo.png", GuestText.attachmentFileName("hotel.logo", "image/png"))
        assertEquals("anexo-foto-documento.bin", GuestText.attachmentFileName(PHOTO, null))
    }

    @Test
    fun stateTextHidesTheContent() =
        runTest {
            val source = FakeGuestSource()
            val fileId = source.stored(PHOTO, samplePng(), "image/png")
            val state = profile(source)
            open(state, fileId)

            val texts = listOf(state.attachments.toString(), state.attachments.viewer.toString())
            for (text in texts) {
                assertFalse(fileId in text, "id no toString: $text")
                assertFalse("anexo-" in text, "nome no toString: $text")
                assertFalse(Uuid.parse(guestId).toString() in text, "hóspede no toString: $text")
            }
        }

    @Test
    fun imageOverTheSideLimitIsNotDecoded() {
        assertNotNull(decodeImage(wideImage(8192)), "8192 px de lado é aceito")
        assertNull(decodeImage(wideImage(8193)), "8193 px de lado foi decodificado")
    }

    @Test
    fun headerDeclaringHugeDimensionsIsRefusedWithoutDecoding() =
        runTest {
            val source = FakeGuestSource()
            val bomb = withDeclaredSize(samplePng(), 100_000, 100_000)
            val fileId = source.stored(PHOTO, bomb, "image/png")
            val state = profile(source)

            open(state, fileId)

            val picture = assertIs<GuestAttachmentViewer.Picture>(state.attachments.viewer)
            assertNull(picture.image)
            assertEquals(NOT_OPENED, picture.message)
            assertEquals("anexo-foto-documento.png", picture.suggestedName, "sem imagem, ainda oferece salvar")
        }

    /** Um PNG real de [width] x 1, pequeno em memória. */
    private fun wideImage(width: Int): ByteArray =
        org.jetbrains.skia.Surface.makeRasterN32Premul(width, 1).use { surface ->
            surface.makeImageSnapshot().use {
                checkNotNull(it.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)).bytes
            }
        }

    /** O [png] com o cabeçalho (IHDR) declarando [width] x [height], com o CRC refeito; os dados não mudam. */
    private fun withDeclaredSize(
        png: ByteArray,
        width: Int,
        height: Int,
    ): ByteArray {
        val bytes = png.copyOf()
        val buffer = java.nio.ByteBuffer.wrap(bytes)
        // Assinatura (8), tamanho (4) e "IHDR" (4): a largura começa no byte 16.
        buffer.putInt(IHDR_WIDTH_OFFSET, width)
        buffer.putInt(IHDR_WIDTH_OFFSET + Int.SIZE_BYTES, height)
        val crc = java.util.zip.CRC32()
        crc.update(bytes, IHDR_TYPE_OFFSET, IHDR_TYPE_AND_DATA_BYTES)
        buffer.putInt(IHDR_TYPE_OFFSET + IHDR_TYPE_AND_DATA_BYTES, crc.value.toInt())
        return bytes
    }
}

private const val IHDR_TYPE_OFFSET = 12
private const val IHDR_WIDTH_OFFSET = 16
private const val IHDR_TYPE_AND_DATA_BYTES = 17
