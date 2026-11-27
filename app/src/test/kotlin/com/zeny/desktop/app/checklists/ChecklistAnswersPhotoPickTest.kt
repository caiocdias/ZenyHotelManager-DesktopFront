package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.guests.sampleJpeg
import com.zeny.desktop.app.guests.samplePdf
import com.zeny.desktop.app.guests.samplePng
import com.zeny.desktop.design.pdf.OpenFileChooser
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.awt.HeadlessException
import java.io.RandomAccessFile
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs

private const val TWELVE_MEGABYTES = 12L * 1024 * 1024

/** O seletor falso: devolve o caminho preparado (ou lança a falha) e guarda as extensões pedidas. */
private class OneShotChooser(
    private val answer: Path?,
    private val failure: Exception? = null,
) : OpenFileChooser {
    val requests = mutableListOf<Set<String>>()

    override fun choose(extensions: Set<String>): Path? {
        requests += extensions
        failure?.let { throw it }
        return answer
    }
}

/** A escolha da foto do item: o seletor nativo e a leitura segura, com a recusa em texto de pessoa, antes da rede. */
class ChecklistAnswersPhotoPickTest {
    private val folder: Path = createTempDirectory("checklist-foto")

    @AfterTest
    @OptIn(ExperimentalPathApi::class)
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun file(
        name: String,
        bytes: ByteArray,
    ): Path = folder.resolve(name).also { it.writeBytes(bytes) }

    private suspend fun pick(chooser: OpenFileChooser): PhotoPick =
        pickPhotoFrom(chooser, EmptyCoroutineContext, EmptyCoroutineContext)

    private suspend fun refusalOf(path: Path): String = assertIs<PhotoPick.Refused>(pick(OneShotChooser(path))).message

    @Test
    fun aPngIsReadWithItsExtension() =
        runTest {
            val png = samplePng()
            val chooser = OneShotChooser(file("Foto.PNG", png))

            val picked = assertIs<PhotoPick.Picked>(pick(chooser))

            assertContentEquals(png, picked.photo.bytes)
            assertEquals("png", picked.photo.extension)
            assertEquals(listOf(setOf("jpg", "jpeg", "png")), chooser.requests)
        }

    /** A extensão enviada vem da assinatura do conteúdo, não do nome do arquivo. */
    @Test
    fun theExtensionComesFromTheContent() =
        runTest {
            val pngNamedJpeg = assertIs<PhotoPick.Picked>(pick(OneShotChooser(file("foto.jpeg", samplePng()))))
            val jpegNamedPng = assertIs<PhotoPick.Picked>(pick(OneShotChooser(file("foto.png", sampleJpeg()))))

            assertEquals("png", pngNamedJpeg.photo.extension)
            assertEquals("jpg", jpegNamedPng.photo.extension)
        }

    @Test
    fun cancellingTheChooserIsCancelled() =
        runTest {
            assertEquals(PhotoPick.Cancelled, pick(OneShotChooser(null)))
        }

    @Test
    fun anotherExtensionIsRefused() =
        runTest {
            assertEquals(ChecklistText.PHOTO_EXTENSION, refusalOf(file("laudo.pdf", samplePdf())))
        }

    @Test
    fun aRenamedPdfIsRefusedByItsContent() =
        runTest {
            assertEquals(ChecklistText.PHOTO_NOT_IMAGE, refusalOf(file("laudo.jpg", samplePdf())))
        }

    @Test
    fun aPhotoOverTenMegabytesIsRefusedBeforeReading() =
        runTest {
            val big = folder.resolve("grande.png")
            RandomAccessFile(big.toFile(), "rw").use { it.setLength(TWELVE_MEGABYTES) }

            assertEquals(ChecklistText.PHOTO_TOO_LARGE, refusalOf(big))
        }

    @Test
    fun anEmptyFileIsRefused() =
        runTest {
            assertEquals(ChecklistText.PHOTO_EMPTY, refusalOf(file("vazia.png", ByteArray(0))))
        }

    @Test
    fun aSymbolicLinkIsNotFollowed() =
        runTest {
            assumeTrue("posix" in FileSystems.getDefault().supportedFileAttributeViews(), "sem links POSIX")
            val target = file("alvo.png", samplePng())
            val link = Files.createSymbolicLink(folder.resolve("link.png"), target)

            assertEquals(ChecklistText.PHOTO_UNREADABLE, refusalOf(link))
        }

    @Test
    fun aChooserFailureIsRefused() =
        runTest {
            val refused = pick(OneShotChooser(null, HeadlessException()))

            assertEquals(ChecklistText.PHOTO_UNREADABLE, assertIs<PhotoPick.Refused>(refused).message)
        }
}
