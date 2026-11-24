package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.GuestsApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.uuid.Uuid

/** Teto do pacote exportado: o mesmo dos outros conteúdos baixados (PDF e anexo). */
private const val MAX_PACKAGE_BYTES = 20L * 1024 * 1024

private const val OK = 200

/**
 * O pacote de dados do titular, só em memória: [json] são os bytes que o servidor mandou, intactos (nunca o modelo
 * recodificado, que perderia campos fora do contrato). [hasAttachments] diz se o pacote lista anexos (o conteúdo deles
 * não vem no pacote). O `toString` não traz bytes nem ids.
 */
class GuestDataExport(
    val json: ByteArray,
    val hasAttachments: Boolean,
) {
    override fun toString(): String = "GuestDataExport(${json.size} bytes)"
}

/**
 * Os direitos do titular (LGPD): exportar os dados e anonimizar o perfil. As duas são ações que podem pedir aprovação
 * (`403 APPROVAL_REQUIRED` vira `ApiError.ApprovalRequired`; a repetição leva só o `X-Approval-Token`) e não levam
 * `Idempotency-Key`. Um `id` que não é UUID lança [LocalValidationException] antes da rede, sem o valor na mensagem.
 */
class GuestRightsFacade internal constructor(
    private val guests: GuestsApi,
    private val executor: ApiExecutor,
) {
    /**
     * Exporta os dados do titular (o perfil e os unificados a ele). O [GuestDataExport.json] é o corpo da resposta,
     * byte a byte; um corpo acima de 20 MB, que não é um objeto JSON ou sem `guestId` é `IncompatibleResponse`, sem o
     * conteúdo na causa.
     */
    fun export(guestId: String): ApprovableAction<GuestDataExport> {
        val id = guestUuid(guestId)
        return ApprovableAction { token ->
            val response =
                executor.executeBytes(MAX_PACKAGE_BYTES, token) {
                    guests.prepareExportGuestData(id, block = it.headers)
                }
            ApiResponse(parsePackage(response.bytes), null, OK)
        }
    }

    /** Anonimiza o perfil (irreversível); devolve a versão nova, com `etag` vazio se o servidor não mandou `ETag`. */
    fun anonymize(guestId: String): ApprovableAction<GuestVersion> {
        val id = guestUuid(guestId)
        val inner = executor.approvableWithoutKey { guests.anonymizeGuest(id, block = it.headers) }
        return ApprovableAction { token ->
            val response = inner.run(token)
            ApiResponse(GuestVersion(response.value, response.etag.orEmpty()), response.etag, response.status)
        }
    }

    private fun guestUuid(id: String): Uuid =
        Uuid.parseOrNull(id) ?: throw LocalValidationException("id de hóspede inválido")

    /** Confere só que o corpo é um objeto com `guestId`; nada é recodificado. */
    private fun parsePackage(bytes: ByteArray): GuestDataExport {
        val root =
            try {
                Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject
            } catch (e: SerializationException) {
                throw incompatible(e)
            }
        val guestId = (root?.get("guestId") as? JsonPrimitive)?.takeIf { it.isString }
        if (guestId == null) throw incompatible(IllegalStateException("pacote incompatível"))
        val attachments = root["attachments"] as? JsonArray
        return GuestDataExport(bytes, !attachments.isNullOrEmpty())
    }

    /** A mensagem do parser ecoa o corpo: a causa leva só o nome da classe. */
    private fun incompatible(cause: Exception): ApiError = ApiError.IncompatibleResponse(ResponseFormatException(cause))
}
