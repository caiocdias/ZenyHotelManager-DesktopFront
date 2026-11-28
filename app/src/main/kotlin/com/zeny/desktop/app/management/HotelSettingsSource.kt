package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.HotelInput
import com.zeny.desktop.core.facade.HotelVersion
import com.zeny.desktop.core.facade.LogoUpload
import com.zeny.desktop.sdk.model.HotelResponse
import com.zeny.desktop.sdk.model.OperationalSettingsDto
import com.zeny.desktop.sdk.model.PolicySettingsDto
import com.zeny.desktop.sdk.model.TaxSettingsDto

/**
 * O que a área "Gestão", seção "Hotel", usa do servidor: os dados do hotel, as políticas, os parâmetros operacionais e
 * as taxas (cada leitura com o `ETag`, que a alteração devolve no `If-Match`) e o logotipo. Os erros vêm como
 * `ApiError`.
 */
@Suppress("TooManyFunctions") // um par ler/alterar por recurso do hotel mais o logotipo
interface HotelSettingsSource {
    suspend fun hotel(): HotelVersion<HotelResponse>

    suspend fun updateHotel(
        input: HotelInput,
        etag: String,
    ): HotelVersion<HotelResponse>

    suspend fun operationalSettings(): HotelVersion<OperationalSettingsDto>

    suspend fun updateOperationalSettings(
        value: OperationalSettingsDto,
        etag: String,
    ): HotelVersion<OperationalSettingsDto>

    suspend fun policies(): HotelVersion<PolicySettingsDto>

    suspend fun updatePolicies(
        value: PolicySettingsDto,
        etag: String,
    ): HotelVersion<PolicySettingsDto>

    suspend fun taxSettings(): HotelVersion<TaxSettingsDto>

    suspend fun updateTaxSettings(
        value: TaxSettingsDto,
        etag: String,
    ): HotelVersion<TaxSettingsDto>

    suspend fun uploadLogo(
        input: LogoUpload,
        clientFileId: String,
    ): String

    suspend fun downloadLogo(fileId: String): ByteArray
}
