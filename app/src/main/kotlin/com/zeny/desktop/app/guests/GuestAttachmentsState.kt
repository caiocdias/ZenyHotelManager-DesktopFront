package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AttachmentIntent
import com.zeny.desktop.core.facade.AttachmentUpload
import com.zeny.desktop.design.pdf.hasAllowedExtension
import com.zeny.desktop.sdk.model.GuestAttachmentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.time.ZoneId

private const val READ = "guests.attachments.read"
private const val MANAGE = "guests.attachments.manage"

/** O teto do servidor para o anexo de hóspede (`MAX_SIZE_BYTES`). */
private const val MAX_UPLOAD_BYTES = 10L * 1024 * 1024

private val PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png")
private const val PDF_PURPOSE = "guests.document-pdf"

/** As extensões aceitas por finalidade: foto só `jpg`/`jpeg`/`png`, documento só `pdf`. */
private fun extensionsOf(purpose: String): Set<String> = if (purpose == PDF_PURPOSE) setOf("pdf") else PHOTO_EXTENSIONS

/** Um envio já lido do disco, à espera do servidor: a nova tentativa reusa a [intent] e os bytes. */
private class PendingUpload(
    val guestId: String,
    val input: AttachmentUpload,
    val intent: AttachmentIntent,
)

/** O arquivo escolhido lido do disco, ou o porquê da recusa. */
private sealed interface ChosenFile {
    class Read(
        val extension: String,
        val bytes: ByteArray,
    ) : ChosenFile

    class Refused(
        val message: String,
    ) : ChosenFile
}

/**
 * A aba Anexos do [profile]: a lista é lida ao abrir a aba pela primeira vez ([open]) e de novo depois de reler o
 * perfil, de enviar e de retirar. Com `guests.attachments.manage`, envia (a finalidade escolhida e um arquivo do disco
 * pelo seletor das [files], só no perfil `ACTIVE`) e retira (com confirmação, em qualquer situação do perfil: o
 * contrato não a recusa). Cada escrita passa pela trava única do perfil e, como não muda a versão, só relê a lista.
 *
 * O arquivo escolhido é conferido antes da rede: a extensão pela finalidade, só arquivo regular (nem pasta, nem link,
 * nem FIFO ou dispositivo), o tamanho pelo sistema de arquivos antes de ler (até 10 MB) e nada vazio. A leitura roda no
 * despachante de E/S. Um envio que falha guarda a intenção e os bytes para "Tentar de novo"; eles somem com o sucesso,
 * ao escolher outro arquivo ou outra finalidade e ao fechar o perfil. O `toString` não mostra arquivo nem bytes.
 *
 * Nasce com o [GuestProfileState], que o fecha.
 */
@Suppress("TooManyFunctions") // carga, envio e nova tentativa, retirada com confirmação, a linha e fechar
class GuestAttachmentsState(
    private val profile: GuestProfileState,
    private val source: GuestSource,
    permissions: Set<String>,
    private val files: GuestFileTools?,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val mayManage = READ in permissions && MANAGE in permissions

    var items by mutableStateOf<List<GuestAttachmentResponse>>(emptyList())
        private set

    var loading by mutableStateOf(false)
        private set

    /** A falha da última leitura da lista, já em texto de pessoa. */
    var loadError by mutableStateOf<String?>(null)
        private set

    /** Uma escrita deste estado (envio ou retirada) em curso. */
    var busy by mutableStateOf(false)
        private set

    /** Um envio deste estado em curso (o seletor, a leitura ou a rede); a retirada não conta. */
    var uploading by mutableStateOf(false)
        private set

    /** A recusa da última ação, já em texto de pessoa. */
    var error by mutableStateOf<String?>(null)
        private set

    /** O aviso do último envio que deu certo. */
    var notice by mutableStateOf<String?>(null)
        private set

    private var chosenPurpose by mutableStateOf<String?>(null)

    /**
     * A finalidade do próximo envio (uma de [GuestText.ATTACHMENT_PURPOSES], ou nula); outro valor é ignorado. Trocá-la
     * descarta o envio que falhou, com a intenção e os bytes.
     */
    var uploadPurpose: String?
        get() = chosenPurpose
        set(value) {
            if (value != null && value !in GuestText.ATTACHMENT_PURPOSES) return
            if (value != chosenPurpose) pending = null
            chosenPurpose = value
        }

    /** O anexo que "Retirar" pediu para retirar, à espera da confirmação. */
    var pendingRemoval by mutableStateOf<GuestAttachmentResponse?>(null)
        private set

    private var pending by mutableStateOf<PendingUpload?>(null)
    private var zone by mutableStateOf<ZoneId?>(null)
    private var loadGeneration = 0
    private var loadedFor: String? = null
    private var closed = false

    private val free: Boolean get() = !closed && profile.edit == null && !profile.writeBusy

    val canUpload: Boolean
        get() = mayManage && files != null && free && profile.version?.guest?.status == GuestResponse.Status.ACTIVE

    val canRemove: Boolean get() = mayManage && free && profile.version != null

    /** Um envio que falhou guarda a intenção e os bytes: "Tentar de novo" os reusa. */
    val canRetry: Boolean get() = pending != null && canUpload

    internal val hasPendingUpload: Boolean get() = pending != null

    /** Por que enviar e retirar estão fora do ar: a edição dos Dados aberta ou outra escrita do perfil em voo. */
    val manageHint: String?
        get() =
            when {
                !mayManage -> null
                profile.edit != null -> GuestText.FINISH_EDIT_FIRST
                profile.writeBusy && !busy -> GuestText.WAIT_OTHER_WRITE
                else -> null
            }

    /** Lê a lista na primeira abertura da aba para o perfil mostrado; depois, só [reset] a faz ler de novo. */
    internal fun open() {
        if (closed || loadedFor == profile.guestId) return
        load(profile.guestId)
    }

    /** O perfil foi relido: a próxima abertura relê a lista; a de outro hóspede some, com o envio que falhou. */
    internal fun reset(guestId: String) {
        if (loadedFor != guestId) {
            items = emptyList()
            pending = null
        }
        loadedFor = null
        pendingRemoval = null
    }

    /** "Enviar arquivo": escolhe o arquivo, confere, lê fora da thread de UI e envia com uma intenção nova. */
    fun upload() {
        val purpose = uploadPurpose
        if (purpose == null) {
            if (canUpload) error = GuestText.CHOOSE_ATTACHMENT_PURPOSE
            return
        }
        val tools = files?.takeIf { canUpload && profile.tryBeginWrite() } ?: return
        pending = null
        val guestId = profile.guestId
        start(upload = true)
        ownScope.launch {
            var next: PendingUpload? = null
            try {
                val path = withContext(tools.ui) { tools.open.choose(extensionsOf(purpose)) }
                when (val chosen = path?.let { withContext(tools.io) { read(it, purpose) } }) {
                    null -> Unit
                    is ChosenFile.Refused -> error = chosen.message
                    is ChosenFile.Read -> next = PendingUpload(guestId, chosen.upload(purpose), AttachmentIntent())
                }
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                // O seletor ou o acesso ao arquivo (sem tela, caminho inválido, link sem suporte): não é falha de rede.
                currentCoroutineContext().ensureActive()
                if (!closed) error = GuestText.ATTACHMENT_UNREADABLE
            } finally {
                if (next == null) finish()
            }
            next?.let { send(it) }
        }
    }

    /** "Tentar de novo": reenvia os mesmos bytes com a mesma intenção. */
    fun retry() {
        val again = pending ?: return
        if (!canRetry || !profile.tryBeginWrite()) return
        start(upload = true)
        ownScope.launch { send(again) }
    }

    /** Pede para retirar o anexo: nada vai ao servidor antes de [confirmRemoval]. */
    fun remove(fileId: String) {
        if (!canRemove) return
        pendingRemoval = items.firstOrNull { it.fileId.toString() == fileId }
    }

    fun cancelRemoval() {
        pendingRemoval = null
    }

    /**
     * Retira o anexo pedido em [remove]. Com outra escrita começada depois do pedido, a confirmação fica aberta, com o
     * aviso de espera ([manageHint]), para o usuário confirmar de novo quando ela terminar.
     */
    fun confirmRemoval() {
        val fileId = pendingRemoval?.fileId?.toString() ?: return
        if (!canRemove || !profile.tryBeginWrite()) return
        pendingRemoval = null
        val guestId = profile.guestId
        start(upload = false)
        ownScope.launch {
            try {
                source.removeAttachment(guestId, fileId)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (!closed) error = (e as? ApiError ?: ApiError.Network(e)).userMessage
            } finally {
                finish()
                load(guestId)
            }
        }
    }

    /** O anexo em texto: a finalidade, o tamanho e quando foi vinculado, no fuso do hotel. */
    fun line(item: GuestAttachmentResponse): String {
        val attached = ReceptionText.instant(item.attachedAt, zone) ?: GuestText.NOT_FILLED
        return "${GuestText.attachmentPurpose(item.purpose)} · ${GuestText.size(item.sizeBytes)} · $attached"
    }

    internal fun close() {
        closed = true
        pending = null
        pendingRemoval = null
        jobs.cancel()
    }

    override fun toString(): String = "GuestAttachmentsState(items=${items.size}, busy=$busy)"

    private fun start(upload: Boolean) {
        error = null
        notice = null
        busy = true
        uploading = upload
    }

    private fun finish() {
        busy = false
        uploading = false
        profile.endWrite()
    }

    /** Envia sob a trava já reservada; a falha guarda o envio para a nova tentativa, o sucesso o descarta. */
    private suspend fun send(upload: PendingUpload) {
        var sent = false
        try {
            source.uploadAttachment(upload.guestId, upload.input, upload.intent)
            sent = true
            pending = null
            if (!closed) notice = GuestText.ATTACHMENT_SENT
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            if (!closed) {
                pending = upload
                error = (e as? ApiError ?: ApiError.Network(e)).userMessage
            }
        } finally {
            finish()
            if (sent) load(upload.guestId)
        }
    }

    /** Lê a lista de [guestId]; uma leitura superada é descartada. */
    private fun load(guestId: String) {
        if (closed) return
        val mine = ++loadGeneration
        if (loadedFor != guestId) items = emptyList()
        loadedFor = guestId
        loading = true
        loadError = null
        ownScope.launch {
            try {
                val read = source.attachments(guestId)
                if (mine == loadGeneration) items = read
                if (zone == null) zone = hotelZone()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == loadGeneration) loadError = (e as? ApiError ?: ApiError.Network(e)).userMessage
            } finally {
                if (mine == loadGeneration) loading = false
            }
        }
    }

    /** Sem o fuso, os instantes aparecem como "—"; a lista não falha por isso. */
    private suspend fun hotelZone(): ZoneId? =
        try {
            source.businessDay().zone
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }
}

private fun ChosenFile.Read.upload(purpose: String) = AttachmentUpload(purpose, extension, bytes)

/**
 * Confere e lê o arquivo escolhido (no despachante de E/S): a extensão pela finalidade, só arquivo regular, sem seguir
 * link, e o tamanho pelo sistema de arquivos antes de ler; a leitura tem o teto, caso o arquivo cresça no meio.
 */
private fun read(
    path: Path,
    purpose: String,
): ChosenFile {
    val name = path.fileName?.toString().orEmpty()
    val extensions = extensionsOf(purpose)
    if (!hasAllowedExtension(name, extensions)) {
        val message =
            if (purpose == PDF_PURPOSE) GuestText.ATTACHMENT_PDF_EXTENSION else GuestText.ATTACHMENT_PHOTO_EXTENSION
        return ChosenFile.Refused(message)
    }
    return try {
        val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        when {
            !attributes.isRegularFile -> ChosenFile.Refused(GuestText.ATTACHMENT_UNREADABLE)
            attributes.size() > MAX_UPLOAD_BYTES -> ChosenFile.Refused(GuestText.ATTACHMENT_TOO_LARGE)
            attributes.size() == 0L -> ChosenFile.Refused(GuestText.ATTACHMENT_EMPTY)
            else -> readBounded(path, name.substringAfterLast('.').lowercase())
        }
    } catch (_: IOException) {
        ChosenFile.Refused(GuestText.ATTACHMENT_UNREADABLE)
    } catch (_: SecurityException) {
        ChosenFile.Refused(GuestText.ATTACHMENT_UNREADABLE)
    }
}

private fun readBounded(
    path: Path,
    extension: String,
): ChosenFile {
    val bytes =
        Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS).use { it.readNBytes(MAX_UPLOAD_BYTES.toInt() + 1) }
    return when {
        bytes.size > MAX_UPLOAD_BYTES -> ChosenFile.Refused(GuestText.ATTACHMENT_TOO_LARGE)
        bytes.isEmpty() -> ChosenFile.Refused(GuestText.ATTACHMENT_EMPTY)
        else -> ChosenFile.Read(extension, bytes)
    }
}
