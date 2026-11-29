package com.zeny.desktop.app.maintenance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.files.ChosenFile
import com.zeny.desktop.app.files.Refusal
import com.zeny.desktop.app.files.decodeImage
import com.zeny.desktop.app.files.readSafely
import com.zeny.desktop.app.guests.GuestAttachmentViewer
import com.zeny.desktop.app.guests.GuestFileTools
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AttachmentIntent
import com.zeny.desktop.core.facade.WorkOrderFilePurpose
import com.zeny.desktop.core.facade.WorkOrderUpload
import com.zeny.desktop.design.pdf.PdfActions
import com.zeny.desktop.design.pdf.PdfDocumentState
import com.zeny.desktop.design.pdf.PrintDialog
import com.zeny.desktop.design.pdf.PrintOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.util.Locale

private const val MAX_UPLOAD_BYTES = 10L * 1024 * 1024
private const val PDF = "pdf"
private const val PDF_TYPE = "application/pdf"
private val IMAGE_TYPES = setOf("image/png", "image/jpeg")
private val EXTENSIONS = setOf("jpg", "jpeg", "png", PDF)

/** O anexo não oferece "Imprimir": o visualizador recebe esta impressão, que nunca é chamada. */
private val NO_PRINT = PrintDialog { PrintOutcome.CANCELLED }

/** Um anexo da ordem, como a tela o mostra: o id do arquivo e o rótulo da finalidade. */
data class AttachmentLine(
    val id: String,
    val label: String,
    val purpose: String,
)

/** Um envio já lido do disco, à espera do servidor: a nova tentativa reusa a [intent] e os bytes. */
private class PendingUpload(
    val input: WorkOrderUpload,
    val intent: AttachmentIntent,
)

/**
 * Os anexos da ordem aberta: a lista vem da própria ordem (anexar e retirar não mudam o `ETag`). Com
 * `maintenance.workorders.manage` e as [files] (o seletor), "Anexar arquivo" escolhe uma foto (`jpg`, `jpeg`, `png`)
 * ou um PDF no disco, confere (extensão, só arquivo regular, até 10 MB, nada vazio), lê no despachante de E/S e envia
 * com uma intenção nova; a finalidade vem da extensão. Um envio que falha guarda a intenção e os bytes para "Tentar de
 * novo" (o mesmo `clientFileId`). Retirar pede confirmação. "Abrir" baixa o anexo e o mostra em memória; ir ao disco só
 * pelo "Salvar como…". Toda escrita passa pela trava do [WorkOrderDetailState] (a recusa fica no aviso dele). O
 * `toString` não mostra arquivo nem bytes.
 */
@Suppress("TooManyFunctions") // anexar, tentar de novo, retirar com confirmação, abrir, fechar
class WorkOrderAttachmentsState internal constructor(
    private val detail: WorkOrderDetailState,
    private val source: MaintenanceSource,
    private val files: GuestFileTools?,
    private val scope: CoroutineScope,
) {
    private var pending by mutableStateOf<PendingUpload?>(null)
    private var openJob: Job? = null
    private var openGeneration = 0

    /** Escolhendo, lendo ou enviando um arquivo. */
    var choosing by mutableStateOf(false)
        private set

    /** A recusa do arquivo escolhido, já em texto de pessoa (a do servidor fica no aviso do detalhe). */
    var error by mutableStateOf<String?>(null)
        private set
    var pendingRemoval by mutableStateOf<String?>(null)
        private set

    /** O anexo aberto, só em memória; some ao fechar o visualizador. */
    var viewer by mutableStateOf<GuestAttachmentViewer?>(null)
        private set
    var opening by mutableStateOf<String?>(null)
        private set

    val items: List<AttachmentLine>
        get() =
            detail.version
                ?.order
                ?.attachments
                .orEmpty()
                .map { AttachmentLine(it.id.toString(), purposeLabel(it.purpose), it.purpose) }

    val canAttach: Boolean
        get() = detail.canManage && files != null && live && !detail.writing && !choosing

    val canRetry: Boolean get() = pending != null && canAttach

    val canRemove: Boolean get() = detail.canManage && live && !detail.writing

    /** A ordem lida está viva (situação conhecida e não final): em ordem final o servidor recusa anexar e retirar. */
    private val live: Boolean
        get() = detail.version?.let { actionsFor(it.order.status).isNotEmpty() } == true

    val canOpen: Boolean get() = files != null && opening == null

    /** "Anexar arquivo": escolhe, confere, lê fora da thread de UI e envia com uma intenção nova. */
    fun upload() {
        val tools = files?.takeIf { canAttach } ?: return
        pending = null
        error = null
        choosing = true
        scope.launch {
            var next: PendingUpload? = null
            try {
                val path = withContext(tools.ui) { tools.open.choose(EXTENSIONS) }
                when (val chosen = path?.let { withContext(tools.io) { read(it) } }) {
                    null -> Unit
                    is ChosenFile.Refused -> error = refusalMessage(chosen.reason)
                    is ChosenFile.Read -> next = PendingUpload(upload(chosen), AttachmentIntent())
                }
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                // O seletor ou o acesso ao arquivo (sem tela, caminho inválido): não é falha de rede.
                currentCoroutineContext().ensureActive()
                error = MaintenanceText.ATTACH_UNREADABLE
            } finally {
                if (next == null) choosing = false
            }
            next?.let { send(it) }
        }
    }

    /** "Tentar de novo": reenvia os mesmos bytes com a mesma intenção. */
    fun retry() {
        val again = pending ?: return
        if (!canRetry) return
        error = null
        choosing = true
        send(again)
    }

    /** Pede para retirar o anexo: nada vai ao servidor antes de [confirmRemoval]. */
    fun remove(fileId: String) {
        if (canRemove && items.any { it.id == fileId }) pendingRemoval = fileId
    }

    fun cancelRemoval() {
        pendingRemoval = null
    }

    fun confirmRemoval() {
        val fileId = pendingRemoval ?: return
        if (!canRemove) return
        pendingRemoval = null
        detail.send({ source.detach(it, fileId) })
    }

    /** "Abrir": baixa o anexo (cada abertura pede uma URL assinada nova) e o mostra em memória. */
    fun openAttachment(fileId: String) {
        val tools = files?.takeIf { canOpen } ?: return
        val item = items.firstOrNull { it.id == fileId } ?: return
        hideViewer()
        error = null
        opening = fileId
        val mine = openGeneration
        openJob =
            scope.launch {
                try {
                    val content = source.download(fileId, purposeOf(item.purpose))
                    val type =
                        content.contentType
                            ?.substringBefore(';')
                            ?.trim()
                            ?.lowercase(Locale.ROOT)
                    val shown = viewerOf(item.label, type, content.bytes, tools)
                    currentCoroutineContext().ensureActive()
                    if (mine == openGeneration) viewer = shown
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    if (mine == openGeneration) error = (e as? ApiError ?: ApiError.Network(e)).userMessage
                } finally {
                    if (mine == openGeneration) opening = null
                }
            }
    }

    /** "Fechar" do visualizador: os bytes saem da memória deste estado. */
    fun closeViewer() = hideViewer()

    internal fun close() {
        hideViewer()
        pending = null
    }

    override fun toString(): String = "WorkOrderAttachmentsState(items=${items.size}, choosing=$choosing)"

    private fun hideViewer() {
        openGeneration++
        openJob?.cancel()
        openJob = null
        opening = null
        (viewer as? GuestAttachmentViewer.Document)?.document?.close()
        viewer = null
    }

    /** Manda o envio pela trava do detalhe; o sucesso o descarta, a falha o guarda para a nova tentativa. */
    private fun send(upload: PendingUpload) {
        pending = upload
        val started = detail.send({ source.upload(it, upload.input, upload.intent) }) { pending = null }
        // A ordem relendo ou outra escrita em voo: o arquivo lido fica para "Tentar de novo", com o aviso.
        if (!started) error = MaintenanceText.ATTACH_BUSY
        choosing = false
    }

    private suspend fun viewerOf(
        title: String,
        type: String?,
        bytes: ByteArray,
        tools: GuestFileTools,
    ): GuestAttachmentViewer {
        if (type == PDF_TYPE) {
            val name = "anexo-documento.pdf"
            val document = PdfDocumentState(bytes, scope, unreadableMessage = MaintenanceText.ATTACH_NOT_OPENED)
            return GuestAttachmentViewer.Document(
                title,
                name,
                document,
                PdfActions(bytes, name, tools.save, NO_PRINT, tools.ui, tools.io),
            )
        }
        // Só PNG e JPEG vão ao decodificador: outro tipo declarado não é aberto como imagem, mesmo que o conteúdo seja.
        val image = if (type in IMAGE_TYPES) withContext(tools.io) { decodeImage(bytes) } else null
        val extension = if (type == "image/jpeg") "jpg" else "png"
        return GuestAttachmentViewer.Picture(title, "anexo-foto.$extension", image, bytes, tools)
    }
}

private fun upload(read: ChosenFile.Read): WorkOrderUpload {
    val purpose = if (read.extension == PDF) WorkOrderFilePurpose.DOCUMENT else WorkOrderFilePurpose.PHOTO
    return WorkOrderUpload(purpose, read.extension, read.bytes)
}

private fun read(path: Path): ChosenFile = readSafely(path, MAX_UPLOAD_BYTES, EXTENSIONS)

private fun purposeLabel(serial: String): String =
    when (serial) {
        WorkOrderFilePurpose.PHOTO.serial -> MaintenanceText.PHOTO
        WorkOrderFilePurpose.DOCUMENT.serial -> MaintenanceText.DOCUMENT
        else -> "Outro ($serial)"
    }

private fun refusalMessage(reason: Refusal): String =
    when (reason) {
        Refusal.EXTENSION -> MaintenanceText.ATTACH_EXTENSION
        Refusal.UNREADABLE -> MaintenanceText.ATTACH_UNREADABLE
        Refusal.TOO_LARGE -> MaintenanceText.ATTACH_TOO_LARGE
        Refusal.EMPTY -> MaintenanceText.ATTACH_EMPTY
    }

private fun purposeOf(serial: String): WorkOrderFilePurpose =
    WorkOrderFilePurpose.entries.firstOrNull { it.serial == serial } ?: WorkOrderFilePurpose.DOCUMENT
