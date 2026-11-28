package com.zeny.desktop.app.management

import com.zeny.desktop.app.files.ChosenFile
import com.zeny.desktop.app.files.Refusal
import com.zeny.desktop.app.files.readSafely
import com.zeny.desktop.core.facade.LogoUpload
import com.zeny.desktop.design.pdf.OpenFileChooser
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** O teto do envio do logotipo no servidor (2 MB). */
private const val MAX_LOGO_BYTES = 2L * 1024 * 1024

private val LOGO_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")
private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
private val JPEG_SIGNATURE = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
private val RIFF = "RIFF".toByteArray(Charsets.US_ASCII)
private val WEBP = "WEBP".toByteArray(Charsets.US_ASCII)
private const val WEBP_OFFSET = 8

/** O resultado da escolha do logotipo: lido do disco, recusado (o texto vai à aba) ou cancelado. */
sealed interface LogoPick {
    data class Picked(
        val logo: LogoUpload,
    ) : LogoPick

    data class Refused(
        val message: String,
    ) : LogoPick

    data object Cancelled : LogoPick
}

/**
 * Escolhe o logotipo pelo [chooser] no contexto de UI ([ui]) e o lê no de E/S ([io]) pela leitura segura: só `png`,
 * `jpg`, `jpeg` ou `webp`, só arquivo regular sem seguir link, até 2 MB, nada vazio e conteúdo com a assinatura de uma
 * dessas imagens (um PDF renomeado é recusado). A extensão enviada vem do conteúdo (o nome pode mentir). Sem cópia
 * nem temporário. A falha do seletor ou do acesso ao arquivo vira recusa.
 */
internal suspend fun pickLogoFrom(
    chooser: OpenFileChooser,
    ui: CoroutineContext,
    io: CoroutineContext,
): LogoPick =
    try {
        val path = withContext(ui) { chooser.choose(LOGO_EXTENSIONS) }
        if (path == null) {
            LogoPick.Cancelled
        } else {
            when (val chosen = withContext(io) { readSafely(path, MAX_LOGO_BYTES, LOGO_EXTENSIONS) }) {
                is ChosenFile.Refused -> LogoPick.Refused(messageOf(chosen.reason))
                is ChosenFile.Read -> logoOf(chosen)
            }
        }
    } catch (
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
    ) {
        currentCoroutineContext().ensureActive()
        LogoPick.Refused(HotelSettingsText.LOGO_UNREADABLE)
    }

private fun logoOf(chosen: ChosenFile.Read): LogoPick {
    val bytes = chosen.bytes
    val extension =
        when {
            bytes.startsWith(PNG_SIGNATURE) -> "png"
            bytes.startsWith(JPEG_SIGNATURE) -> "jpg"
            bytes.startsWith(RIFF) && bytes.startsWith(WEBP, WEBP_OFFSET) -> "webp"
            else -> null
        }
    return extension?.let { LogoPick.Picked(LogoUpload(bytes, it)) }
        ?: LogoPick.Refused(HotelSettingsText.LOGO_NOT_IMAGE)
}

private fun ByteArray.startsWith(
    prefix: ByteArray,
    offset: Int = 0,
): Boolean = size >= offset + prefix.size && prefix.indices.all { this[offset + it] == prefix[it] }

private fun messageOf(reason: Refusal): String =
    when (reason) {
        Refusal.EXTENSION -> HotelSettingsText.LOGO_EXTENSION
        Refusal.UNREADABLE -> HotelSettingsText.LOGO_UNREADABLE
        Refusal.TOO_LARGE -> HotelSettingsText.LOGO_TOO_LARGE
        Refusal.EMPTY -> HotelSettingsText.LOGO_EMPTY
    }
