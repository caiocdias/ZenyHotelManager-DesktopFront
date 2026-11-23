package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.FilesApi
import com.zeny.desktop.sdk.client.GuestsApi
import com.zeny.desktop.sdk.model.AttachGuestFileRequest
import com.zeny.desktop.sdk.model.GuestAttachmentResponse
import de.quati.ogen.client.ktor.FileUpload
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Teto do conteúdo baixado: o PNG regravado pelo servidor pode passar dos 10 MB do envio. */
private const val MAX_CONTENT_BYTES = 20L * 1024 * 1024

/** As finalidades de anexo de hóspede que o servidor aceita no vínculo. */
private val GUEST_PURPOSES =
    setOf("guests.id-document-photo", "guests.minor-authorization-photo", "guests.document-pdf")

/** Extensão aceita → tipo declarado no multipart (o servidor detecta o tipo pelo conteúdo). */
private val EXTENSION_TYPES =
    mapOf("jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "pdf" to "application/pdf")

private const val TOKEN_PARAMETER = "token="

/** Um arquivo a enviar: a finalidade (uma das três de hóspede), a extensão e os bytes. Sem bytes no `toString`. */
class AttachmentUpload(
    val purpose: String,
    val extension: String,
    val bytes: ByteArray,
) {
    override fun toString(): String = "AttachmentUpload(${bytes.size} bytes)"
}

/**
 * A intenção de um envio ("Enviar" de um arquivo escolhido): o `clientFileId` UUIDv7, reusado na nova tentativa da
 * mesma intenção e descartado por quem chama com o sucesso do envio. Sem o id no `toString`.
 */
class AttachmentIntent {
    // O gerador v7 da stdlib (RFC 9562, monotônico) ainda pede opt-in no Kotlin 2.4.
    @OptIn(ExperimentalUuidApi::class)
    val clientFileId: String = Uuid.generateV7().toString()

    override fun toString(): String = "AttachmentIntent"
}

/** O conteúdo baixado de um anexo, só em memória. Sem bytes no `toString`. */
class AttachmentContent(
    val bytes: ByteArray,
    val contentType: String?,
) {
    override fun toString(): String = "AttachmentContent(${bytes.size} bytes)"
}

/**
 * Anexos do hóspede: lista, envio (o `POST /api/v1/files` e o vínculo), retirada e download. Um `id` que não é UUID,
 * uma finalidade fora das três de hóspede e uma extensão fora de `jpg`/`jpeg`/`png`/`pdf` lançam
 * `IllegalArgumentException` antes da rede, sem o valor na mensagem. O nome do arquivo do usuário nunca vai ao
 * servidor: o multipart leva `anexo.<extensão>`.
 */
class GuestAttachmentsFacade internal constructor(
    private val guests: GuestsApi,
    private val files: FilesApi,
    private val executor: ApiExecutor,
) {
    /** Os anexos do perfil, em ordem de vínculo; `purpose` e `contentType` são texto do servidor. */
    suspend fun attachments(guestId: String): List<GuestAttachmentResponse> {
        val id = guestUuid(guestId)
        return executor.execute { guests.listGuestAttachments(id, it.headers) }.value.items
    }

    /**
     * Envia [input] com o `clientFileId` de [intent] e o vincula ao perfil. Repetir a mesma intenção depois de uma
     * falha (no envio ou no vínculo) não duplica o anexo: o servidor devolve o já gravado e o vínculo é idempotente.
     */
    suspend fun upload(
        guestId: String,
        input: AttachmentUpload,
        intent: AttachmentIntent,
    ): GuestAttachmentResponse {
        val id = guestUuid(guestId)
        require(input.purpose in GUEST_PURPOSES) { "finalidade inválida" }
        val extension = input.extension.lowercase()
        val contentType = EXTENSION_TYPES[extension] ?: throw IllegalArgumentException("extensão inválida")
        val file = FileUpload("anexo.$extension", input.bytes, contentType)
        val uploaded =
            executor.execute { files.uploadFile(intent.clientFileId, file, input.purpose, it.headers) }.value
        return executor.execute { guests.attachGuestFile(id, AttachGuestFileRequest(uploaded.id), it.headers) }.value
    }

    /** Retira o anexo (o servidor o apaga do armazenamento). Não vinculado: `404 GUEST_ATTACHMENT_NOT_FOUND`. */
    suspend fun remove(
        guestId: String,
        fileId: String,
    ) {
        val id = guestUuid(guestId)
        val file = fileUuid(fileId)
        executor.execute { guests.removeGuestAttachment(id, file, it.headers) }
    }

    /**
     * Baixa o conteúdo pela URL assinada sem segui-la: tira dela o `token` (decodificado uma vez) e pede o conteúdo
     * ao servidor configurado. URL sem `token`, de outro anexo ou malformada, e corpo acima de 20 MB, são
     * `IncompatibleResponse`, sem a URL nem o token na mensagem ou na causa.
     */
    suspend fun download(fileId: String): AttachmentContent {
        val id = fileUuid(fileId)
        val signed = executor.execute { files.getFileDownloadUrl(id, it.headers) }.value
        val token = tokenFor(signed.url, id) ?: throw incompatibleUrl()
        val response =
            executor.executeBytes(MAX_CONTENT_BYTES) {
                files.prepareDownloadFileContent(id, token, null, it.headers)
            }
        return AttachmentContent(response.bytes, response.contentType)
    }

    private fun guestUuid(id: String): Uuid =
        Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id de hóspede inválido")

    private fun fileUuid(id: String): Uuid =
        Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id de anexo inválido")

    private fun incompatibleUrl(): ApiError =
        ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("URL de download incompatível")))
}

/**
 * O `token` de uma URL `…/files/{id}/content?token=…` do anexo [id], decodificado uma vez (`+` é literal: o servidor
 * codifica tudo que não é reservado); `null` se a URL é malformada, de outro anexo ou sem `token`.
 */
private fun tokenFor(
    url: String,
    id: Uuid,
): String? {
    val uri =
        try {
            URI(url)
        } catch (_: URISyntaxException) {
            return null
        }
    val segments = uri.rawPath?.split('/').orEmpty()
    val forThisFile =
        segments.size >= 3 &&
            segments[segments.size - 1] == "content" &&
            segments[segments.size - 3] == "files" &&
            Uuid.parseOrNull(segments[segments.size - 2]) == id
    val raw =
        uri.rawQuery
            ?.split('&')
            ?.firstOrNull { it.startsWith(TOKEN_PARAMETER) }
            ?.removePrefix(TOKEN_PARAMETER)
    return if (forThisFile && !raw.isNullOrEmpty()) decodeOnce(raw) else null
}

private fun decodeOnce(raw: String): String? =
    try {
        URLDecoder.decode(raw.replace("+", "%2B"), Charsets.UTF_8).takeIf { it.isNotEmpty() }
    } catch (_: IllegalArgumentException) {
        null
    }
