package com.zeny.desktop.app.management

import com.zeny.desktop.design.pdf.OpenFileChooser
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Ataque ao logotipo escolhido no disco: o conteúdo manda, o nome e o caminho mentem. */
class LogoPickAtaqueTest {
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
    private val webp = "RIFF".toByteArray() + byteArrayOf(10, 0, 0, 0) + "WEBPVP8 ".toByteArray()
    private val limit = 2 * 1024 * 1024

    private fun pick(path: Path?): LogoPick =
        runBlocking { pickLogoFrom(OpenFileChooser { path }, EmptyCoroutineContext, EmptyCoroutineContext) }

    private fun file(
        name: String,
        bytes: ByteArray,
    ): Path {
        val dir = Files.createTempDirectory("logo-ataque")
        dir.toFile().deleteOnExit()
        return Files.write(dir.resolve(name), bytes).also { it.toFile().deleteOnExit() }
    }

    private fun padded(
        head: ByteArray,
        size: Int,
    ) = head + ByteArray(size - head.size)

    @Test
    fun extensionComesFromTheContentNotFromTheName() {
        assertEquals("png", (pick(file("a.jpg", png + 1)) as LogoPick.Picked).logo.extension)
        assertEquals("jpg", (pick(file("a.PNG", jpeg)) as LogoPick.Picked).logo.extension)
        assertEquals("webp", (pick(file("a.png", webp)) as LogoPick.Picked).logo.extension)
    }

    @Test
    fun riffThatIsNotWebpAndTruncatedHeadersAreRefused() {
        val wave = "RIFF".toByteArray() + byteArrayOf(10, 0, 0, 0) + "WAVEfmt ".toByteArray()
        val shortWebp = "RIFF".toByteArray() + byteArrayOf(1, 0, 0, 0) + "WEB".toByteArray()
        assertIs<LogoPick.Refused>(pick(file("a.webp", wave)))
        assertIs<LogoPick.Refused>(pick(file("b.webp", shortWebp)))
        assertIs<LogoPick.Refused>(pick(file("c.png", png.copyOf(7))))
        assertIs<LogoPick.Refused>(pick(file("d.jpg", byteArrayOf(0xFF.toByte(), 0xD8.toByte()))))
        assertIs<LogoPick.Refused>(pick(file("e.png", "%PDF-1.7".toByteArray())))
        assertIs<LogoPick.Refused>(pick(file("f.png", "GIF89a".toByteArray())))
    }

    @Test
    fun theTwoMegabyteBoundaryAndEmptyFile() {
        assertIs<LogoPick.Picked>(pick(file("ok.png", padded(png, limit))), "2 MB exatos cabem")
        assertEquals(
            HotelSettingsText.LOGO_TOO_LARGE,
            (pick(file("big.png", padded(png, limit + 1))) as LogoPick.Refused).message,
        )
        assertEquals(HotelSettingsText.LOGO_EMPTY, (pick(file("empty.png", ByteArray(0))) as LogoPick.Refused).message)
    }

    @Test
    fun extensionOutsideTheListIsRefusedEvenWithAnImageInside() {
        assertEquals(HotelSettingsText.LOGO_EXTENSION, (pick(file("a.gif", png)) as LogoPick.Refused).message)
        assertEquals(HotelSettingsText.LOGO_EXTENSION, (pick(file("semextensao", png)) as LogoPick.Refused).message)
        assertEquals(HotelSettingsText.LOGO_EXTENSION, (pick(file("a.png.exe", png)) as LogoPick.Refused).message)
    }

    @Test
    fun symlinkDirectoryMissingAndCancelledAreNotPicked() {
        val real = file("real.png", png + 1)
        val link = real.resolveSibling("link.png")
        Files.createSymbolicLink(link, real)
        link.toFile().deleteOnExit()
        assertIs<LogoPick.Refused>(pick(link), "link simbólico para um PNG válido não é seguido")

        val dir = Files.createTempDirectory("logo-ataque").resolve("pasta.png")
        Files.createDirectory(dir)
        assertIs<LogoPick.Refused>(pick(dir))
        assertIs<LogoPick.Cancelled>(pick(null))
        assertIs<LogoPick.Refused>(pick(real.resolveSibling("naoexiste.png")))
    }
}
