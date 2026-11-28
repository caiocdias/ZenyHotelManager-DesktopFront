package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.FilesApi
import com.zeny.desktop.sdk.client.HotelApi
import com.zeny.desktop.sdk.model.AddressDto
import com.zeny.desktop.sdk.model.HotelRequest
import com.zeny.desktop.sdk.model.HotelResponse
import com.zeny.desktop.sdk.model.OperationalSettingsDto
import com.zeny.desktop.sdk.model.PolicySettingsDto
import com.zeny.desktop.sdk.model.TaxSettingsDto
import de.quati.kotlin.util.Option
import de.quati.ogen.client.ktor.FileUpload
import io.ktor.client.HttpClient
import kotlin.uuid.Uuid

private const val LOGO_PURPOSE = "hotel.logo"

/** O teto do envio do logotipo no servidor (2 MB). */
private const val MAX_LOGO_BYTES = 2L * 1024 * 1024

/** O teto do conteúdo baixado do logotipo (4 MB). */
private const val MAX_LOGO_CONTENT_BYTES = 4L * 1024 * 1024

/** Extensão aceita → tipo declarado no multipart (o servidor detecta o tipo pelo conteúdo). */
private val LOGO_TYPES =
    mapOf("png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "webp" to "image/webp")

/** Um recurso do hotel com o `ETag` da leitura, que a alteração devolve no `If-Match`. */
data class HotelVersion<T : Any>(
    val value: T,
    val etag: String,
)

/** O logotipo escolhido: os bytes e a extensão (`png`, `jpg`, `jpeg` ou `webp`). Sem bytes no `toString`. */
class LogoUpload(
    val bytes: ByteArray,
    val extension: String,
) {
    override fun toString(): String = "LogoUpload(${bytes.size} bytes)"
}

/**
 * Os dados do hotel que a tela envia; os opcionais vazios são `null` e vão `null` explícito. [logoFileId] é o lido,
 * ou o do logotipo recém-enviado.
 */
data class HotelInput(
    val tradeName: String,
    val legalName: String,
    val cnpj: String,
    val cadastur: String?,
    val municipalRegistration: String?,
    val taxRegime: HotelRequest.TaxRegime,
    val timezone: String,
    val address: AddressDto,
    val logoFileId: String?,
)

/**
 * Os dados e os parâmetros do hotel (`/hotel…`) e o logotipo (`/files`, finalidade `hotel.logo`). Toda leitura devolve
 * o valor com o `ETag` (sem ele, `IncompatibleResponse`); toda alteração manda o `If-Match` e devolve a nova versão.
 */
@Suppress("TooManyFunctions") // um par ler/alterar por recurso do hotel mais o logotipo
class HotelSettingsFacade internal constructor(
    private val hotel: HotelApi,
    private val files: FilesApi,
    private val executor: ApiExecutor,
    private val storage: HttpClient,
) {
    suspend fun hotel(): HotelVersion<HotelResponse> = versionOf(executor.execute { hotel.getHotel(it.headers) })

    suspend fun updateHotel(
        input: HotelInput,
        etag: String,
    ): HotelVersion<HotelResponse> {
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { hotel.updateHotel(etag, request, it.headers) })
    }

    suspend fun operationalSettings(): HotelVersion<OperationalSettingsDto> =
        versionOf(executor.execute { hotel.getHotelOperationalSettings(it.headers) })

    suspend fun updateOperationalSettings(
        value: OperationalSettingsDto,
        etag: String,
    ): HotelVersion<OperationalSettingsDto> {
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { hotel.updateHotelOperationalSettings(etag, value, it.headers) })
    }

    suspend fun policies(): HotelVersion<PolicySettingsDto> =
        versionOf(executor.execute { hotel.getHotelPolicies(it.headers) })

    suspend fun updatePolicies(
        value: PolicySettingsDto,
        etag: String,
    ): HotelVersion<PolicySettingsDto> {
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { hotel.updateHotelPolicies(etag, value, it.headers) })
    }

    suspend fun taxSettings(): HotelVersion<TaxSettingsDto> =
        versionOf(executor.execute { hotel.getHotelTaxSettings(it.headers) })

    suspend fun updateTaxSettings(
        value: TaxSettingsDto,
        etag: String,
    ): HotelVersion<TaxSettingsDto> {
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { hotel.updateHotelTaxSettings(etag, value, it.headers) })
    }

    /**
     * Envia o logotipo com a [clientFileId] da escolha e devolve o `fileId`. Extensão fora de `png`/`jpg`/`jpeg`/`webp`
     * e arquivo acima de 2 MB lançam `LocalValidationException` antes da rede. O multipart leva `logotipo.<extensão>`,
     * nunca o nome do arquivo do usuário.
     */
    suspend fun uploadLogo(
        input: LogoUpload,
        clientFileId: String,
    ): String {
        val extension = input.extension.lowercase()
        val contentType = LOGO_TYPES[extension] ?: throw LocalValidationException("extensão de logotipo inválida")
        if (input.bytes.size > MAX_LOGO_BYTES) throw LocalValidationException("logotipo acima de 2 MB")
        val file = FileUpload("logotipo.$extension", input.bytes, contentType)
        return executor
            .execute { files.uploadFile(clientFileId, file, LOGO_PURPOSE, it.headers) }
            .value.id
            .toString()
    }

    /** Baixa o logotipo em memória (teto de 4 MB). A URL, a assinatura e o `token` nunca vão a mensagem nem causa. */
    suspend fun downloadLogo(fileId: String): ByteArray =
        downloadSignedOrDirect(files, executor, storage, uuidOf(fileId), MAX_LOGO_CONTENT_BYTES).bytes

    private fun <T : Any> versionOf(response: ApiResponse<T>): HotelVersion<T> {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return HotelVersion(response.value, etag)
    }

    private fun requestOf(input: HotelInput): HotelRequest =
        HotelRequest(
            address = input.address,
            cadastur = Option.Some(input.cadastur),
            cnpj = input.cnpj,
            legalName = input.legalName,
            logoFileId = Option.Some(input.logoFileId?.let(::uuidOf)),
            municipalRegistration = Option.Some(input.municipalRegistration),
            taxRegime = input.taxRegime,
            timezone = input.timezone,
            tradeName = input.tradeName,
        )

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")
}
