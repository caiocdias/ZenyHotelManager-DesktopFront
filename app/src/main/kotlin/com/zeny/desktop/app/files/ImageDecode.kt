package com.zeny.desktop.app.files

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data

/** O teto da imagem aberta: 8192 px de lado e 40 megapixels (o PNG regravado pelo servidor vai até 2048 px). */
private const val MAX_IMAGE_SIDE = 8192L
private const val MAX_IMAGE_PIXELS = 40_000_000L

/**
 * Decodifica a imagem pelo Skia, em memória; nula se o conteúdo não for imagem legível ou se o cabeçalho declarar mais
 * que [MAX_IMAGE_SIDE] px de lado ou [MAX_IMAGE_PIXELS] pixels (lido antes de alocar o raster).
 */
internal fun decodeImage(bytes: ByteArray): ImageBitmap? =
    try {
        if (fitsTheLimits(bytes)) {
            org.jetbrains.skia.Image
                .makeFromEncoded(bytes)
                .use { it.toComposeImageBitmap() }
        } else {
            null
        }
    } catch (
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
    ) {
        null
    }

/** Só as dimensões do cabeçalho, sem decodificar os pixels. */
private fun fitsTheLimits(bytes: ByteArray): Boolean =
    Data.makeFromBytes(bytes).use { data ->
        Codec.makeFromData(data).use { codec ->
            val width = codec.width.toLong()
            val height = codec.height.toLong()
            width in 1..MAX_IMAGE_SIDE && height in 1..MAX_IMAGE_SIDE && width * height <= MAX_IMAGE_PIXELS
        }
    }
