package com.zeny.desktop.app.guests

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import java.io.ByteArrayOutputStream

internal const val SAMPLE_WIDTH = 12
internal const val SAMPLE_HEIGHT = 8
private const val JPEG_QUALITY = 90

/** Uma imagem real, gerada pelo Skia só em memória (nenhum codificador com cache de arquivo). */
private fun sampleImage(format: EncodedImageFormat): ByteArray =
    Surface.makeRasterN32Premul(SAMPLE_WIDTH, SAMPLE_HEIGHT).use { surface ->
        surface.canvas.clear(Color.makeRGB(40, 120, 200))
        surface.makeImageSnapshot().use { image ->
            checkNotNull(image.encodeToData(format, JPEG_QUALITY)) { "o Skia não codificou $format" }.bytes
        }
    }

internal fun samplePng(): ByteArray = sampleImage(EncodedImageFormat.PNG)

internal fun sampleJpeg(): ByteArray = sampleImage(EncodedImageFormat.JPEG)

/** Um PDF real de uma página, montado pelo PDFBox em memória. */
internal fun samplePdf(): ByteArray =
    PDDocument().use { document ->
        document.addPage(PDPage())
        ByteArrayOutputStream().also(document::save).toByteArray()
    }
