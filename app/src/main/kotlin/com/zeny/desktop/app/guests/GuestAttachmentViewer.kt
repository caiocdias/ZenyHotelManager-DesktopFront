package com.zeny.desktop.app.guests

import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeny.desktop.design.pdf.PdfActions
import com.zeny.desktop.design.pdf.PdfDocumentState
import com.zeny.desktop.design.pdf.PdfViewer
import com.zeny.desktop.design.pdf.PdfViewerOptions
import com.zeny.desktop.design.pdf.SaveResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import java.nio.file.Files

private const val DIALOG_FRACTION = 0.92f
private const val SAVED_MESSAGE = "Arquivo salvo."
private const val SAVE_ERROR = "Não foi possível salvar o arquivo."

/** O teto da imagem aberta: 8192 px de lado e 40 megapixels (o PNG regravado pelo servidor vai até 2048 px). */
private const val MAX_IMAGE_SIDE = 8192L
private const val MAX_IMAGE_PIXELS = 40_000_000L

/**
 * O anexo aberto por "Abrir", só em memória: a imagem decodificada ([Picture]) ou o PDF ([Document]). Os bytes vivem
 * só aqui; quem o abriu ([GuestAttachmentsState]) solta a referência ao fechar o visualizador, ao trocar de aba, ao
 * reler e ao fechar o perfil. O `toString` não mostra bytes, nome nem id.
 */
sealed interface GuestAttachmentViewer {
    /** O rótulo da finalidade. */
    val title: String

    /** O nome neutro oferecido ao "Salvar como…" (`anexo-<finalidade curta>.<ext>`). */
    val suggestedName: String

    /** A imagem; sem ela ([image] nulo, conteúdo que não decodifica), a [message] e ainda o "Salvar como…". */
    class Picture internal constructor(
        override val title: String,
        override val suggestedName: String,
        val image: ImageBitmap?,
        private val bytes: ByteArray,
        private val files: GuestFileTools,
    ) : GuestAttachmentViewer {
        val message: String? get() = GuestText.ATTACHMENT_NOT_OPENED.takeIf { image == null }

        /** O diálogo de salvar no despachante de UI e a gravação, só no caminho escolhido, no de E/S. */
        suspend fun save(): SaveResult =
            try {
                val target = withContext(files.ui) { files.save.choose(suggestedName) }
                if (target == null) {
                    SaveResult.Cancelled
                } else {
                    withContext(files.io) { Files.write(target, bytes) }
                    SaveResult.Saved
                }
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                SaveResult.Failed(SAVE_ERROR)
            }

        override fun toString(): String = "Picture(decoded=${image != null})"
    }

    /** O PDF, pelo visualizador do `design`, sem "Imprimir". */
    class Document internal constructor(
        override val title: String,
        override val suggestedName: String,
        val document: PdfDocumentState,
        val actions: PdfActions,
    ) : GuestAttachmentViewer {
        override fun toString(): String = "Document"
    }
}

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

/** O visualizador num diálogo grande: o PDF pelo `PdfViewer` (sem "Imprimir") ou a imagem; "Fechar" o solta. */
@Composable
internal fun GuestAttachmentViewerDialog(
    viewer: GuestAttachmentViewer,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.fillMaxSize(DIALOG_FRACTION).testTag("guest-attachment-viewer"),
            shape = MaterialTheme.shapes.medium,
        ) {
            when (viewer) {
                is GuestAttachmentViewer.Document -> {
                    PdfViewer(
                        viewer.title,
                        viewer.document,
                        viewer.actions,
                        onClose,
                        PdfViewerOptions(printable = false, saveNotice = GuestText.ATTACHMENT_SAVE_NOTICE),
                    )
                }

                is GuestAttachmentViewer.Picture -> {
                    PictureViewer(viewer, onClose)
                }
            }
        }
    }
}

/** A imagem com rolagem, "Salvar como…" (o aviso de dado pessoal antes do diálogo de salvar) e "Fechar". */
@Composable
private fun PictureViewer(
    picture: GuestAttachmentViewer.Picture,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var noticeOpen by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    fun save() {
        if (busy) return
        busy = true
        status = null
        scope.launch {
            try {
                status =
                    when (val result = picture.save()) {
                        SaveResult.Saved -> SAVED_MESSAGE
                        SaveResult.Cancelled -> null
                        is SaveResult.Failed -> result.message
                    }
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().testTag("guest-attachment-picture")) {
        FlowRow(
            Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(picture.title, style = MaterialTheme.typography.titleMedium)
            OutlinedButton(
                onClick = { noticeOpen = true },
                enabled = !busy,
                modifier = Modifier.testTag("guest-attachment-save"),
            ) { Text("Salvar como…") }
            Button(onClick = onClose, modifier = Modifier.testTag("guest-attachment-close")) { Text("Fechar") }
        }
        if (noticeOpen) {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp).testTag("guest-attachment-save-notice"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(GuestText.ATTACHMENT_SAVE_NOTICE)
                OutlinedButton(
                    onClick = { noticeOpen = false },
                    modifier = Modifier.testTag("guest-attachment-save-notice-cancel"),
                ) { Text("Cancelar") }
                Button(
                    onClick = {
                        noticeOpen = false
                        save()
                    },
                    enabled = !busy,
                    modifier = Modifier.testTag("guest-attachment-save-notice-confirm"),
                ) { Text("Continuar") }
            }
        }
        status?.let { Text(it, Modifier.padding(horizontal = 8.dp).testTag("guest-attachment-status")) }
        PictureArea(picture, Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun PictureArea(
    picture: GuestAttachmentViewer.Picture,
    modifier: Modifier,
) {
    val image = picture.image
    Box(modifier, contentAlignment = Alignment.Center) {
        if (image == null) {
            Text(
                picture.message.orEmpty(),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("guest-attachment-unreadable"),
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState()),
            ) {
                val density = LocalDensity.current
                Image(
                    bitmap = image,
                    contentDescription = picture.title,
                    modifier =
                        Modifier
                            .size(with(density) { image.width.toDp() }, with(density) { image.height.toDp() })
                            .testTag("guest-attachment-image"),
                )
            }
        }
    }
}
