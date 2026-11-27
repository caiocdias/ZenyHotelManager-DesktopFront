package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.files.ChosenFile
import com.zeny.desktop.app.files.Refusal
import com.zeny.desktop.app.files.readSafely
import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.design.pdf.OpenFileChooser
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** O teto do envio da foto no servidor (10 MB). */
private const val MAX_PHOTO_BYTES = 10L * 1024 * 1024

private val PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png")
private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
private val JPEG_SIGNATURE = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

/** O resultado da escolha da foto: lida do disco, recusada (o texto vai ao item) ou cancelada. */
sealed interface PhotoPick {
    data class Picked(
        val photo: PhotoUpload,
    ) : PhotoPick

    data class Refused(
        val message: String,
    ) : PhotoPick

    data object Cancelled : PhotoPick
}

/**
 * A foto dos itens do checklist: a escolha no disco ([pick], o seletor nativo e a leitura segura), o envio com a
 * `clientFileId` da escolha ([upload], devolve o `fileId`) e o download em memória ([download]).
 */
interface PhotoPort {
    suspend fun pick(): PhotoPick

    suspend fun upload(
        photo: PhotoUpload,
        clientFileId: String,
    ): String

    suspend fun download(fileId: String): ByteArray
}

/**
 * Escolhe a foto pelo [chooser] no contexto de UI ([ui]) e a lê no de E/S ([io]) pela leitura segura: só `jpg`,
 * `jpeg` ou `png`, só arquivo regular sem seguir link, até 10 MB, nada vazio e conteúdo com a assinatura de PNG ou
 * JPEG (um PDF renomeado é recusado). Sem cópia nem temporário: os bytes ficam só em memória. A falha do seletor ou do
 * acesso ao arquivo vira recusa.
 */
suspend fun pickPhotoFrom(
    chooser: OpenFileChooser,
    ui: CoroutineContext,
    io: CoroutineContext,
): PhotoPick =
    try {
        val path = withContext(ui) { chooser.choose(PHOTO_EXTENSIONS) }
        if (path == null) {
            PhotoPick.Cancelled
        } else {
            when (val chosen = withContext(io) { readSafely(path, MAX_PHOTO_BYTES, PHOTO_EXTENSIONS) }) {
                is ChosenFile.Refused -> PhotoPick.Refused(messageOf(chosen.reason))
                is ChosenFile.Read -> photoOf(chosen)
            }
        }
    } catch (
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
    ) {
        // O seletor ou o acesso ao arquivo (sem tela, caminho inválido, link sem suporte): não é falha de rede.
        currentCoroutineContext().ensureActive()
        PhotoPick.Refused(ChecklistText.PHOTO_UNREADABLE)
    }

/** A extensão enviada vem da assinatura do conteúdo (o nome do arquivo pode mentir). */
private fun photoOf(chosen: ChosenFile.Read): PhotoPick =
    when {
        chosen.bytes.startsWith(PNG_SIGNATURE) -> PhotoPick.Picked(PhotoUpload(chosen.bytes, "png"))
        chosen.bytes.startsWith(JPEG_SIGNATURE) -> PhotoPick.Picked(PhotoUpload(chosen.bytes, "jpg"))
        else -> PhotoPick.Refused(ChecklistText.PHOTO_NOT_IMAGE)
    }

private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
    size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

private fun messageOf(reason: Refusal): String =
    when (reason) {
        Refusal.EXTENSION -> ChecklistText.PHOTO_EXTENSION
        Refusal.UNREADABLE -> ChecklistText.PHOTO_UNREADABLE
        Refusal.TOO_LARGE -> ChecklistText.PHOTO_TOO_LARGE
        Refusal.EMPTY -> ChecklistText.PHOTO_EMPTY
    }
