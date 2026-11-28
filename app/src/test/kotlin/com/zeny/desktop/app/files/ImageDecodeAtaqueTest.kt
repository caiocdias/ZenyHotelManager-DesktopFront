package com.zeny.desktop.app.files

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Ataque aos bytes do logotipo baixados do armazenamento: lixo e dimensões gigantes viram `null`, nunca exceção. */
class ImageDecodeAtaqueTest {
    private fun png(
        width: Int,
        height: Int,
    ) = ByteArrayOutputStream()
        .also { ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", it) }
        .toByteArray()

    /** Um PNG de 1x1 válido cujo IHDR declara [width] x [height] (CRC refeito). */
    private fun hugePng(
        width: Int,
        height: Int,
    ): ByteArray {
        val out = png(1, 1)
        // IHDR: assinatura (8) + tamanho (4) + tipo (4); largura e altura em 16..23; CRC em 29..32.
        ByteBuffer.wrap(out).putInt(16, width).putInt(20, height)
        val crc = CRC32().apply { update(out, 12, 17) }.value
        ByteBuffer.wrap(out).putInt(29, crc.toInt())
        return out
    }

    @Test
    fun validPngIsDecoded() {
        assertEquals(4, assertNotNull(decodeImage(png(4, 3))).width)
    }

    @Test
    fun garbageEmptyAndTruncatedBytesAreNull() {
        assertNull(decodeImage(ByteArray(0)))
        assertNull(decodeImage(ByteArray(1024) { (it * 31).toByte() }))
        assertNull(decodeImage("<html>404 Not Found</html>".toByteArray()))
        assertNull(decodeImage("%PDF-1.7".toByteArray()))
        val whole = png(50, 50)
        decodeImage(whole.copyOf(whole.size / 2)) // o Skia decodifica o que há; o que importa é não lançar
        assertNull(decodeImage(whole.copyOf(20)))
    }

    @Test
    fun hugeDeclaredDimensionsAreRefusedBeforeAllocating() {
        assertNull(decodeImage(hugePng(100_000, 100_000)), "10 gigapixels")
        assertNull(decodeImage(hugePng(8193, 1)), "lado acima do teto")
        assertNull(decodeImage(hugePng(8192, 8192)), "67 megapixels")
        assertNull(decodeImage(hugePng(Int.MAX_VALUE, Int.MAX_VALUE)))
    }
}
