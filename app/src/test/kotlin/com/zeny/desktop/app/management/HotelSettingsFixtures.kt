package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.HotelInput
import com.zeny.desktop.core.facade.HotelVersion
import com.zeny.desktop.core.facade.LogoUpload
import com.zeny.desktop.sdk.model.AddressDto
import com.zeny.desktop.sdk.model.ChildAgeBandDto
import com.zeny.desktop.sdk.model.EarlyLateDto
import com.zeny.desktop.sdk.model.HotelResponse
import com.zeny.desktop.sdk.model.OperationalSettingsDto
import com.zeny.desktop.sdk.model.PolicySettingsDto
import com.zeny.desktop.sdk.model.TaxSettingsDto
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlin.uuid.Uuid

internal const val LOGO_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
internal const val NEW_LOGO_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"

internal val ADDRESS =
    AddressDto(
        city = "Gramado",
        district = "Centro",
        ibgeCityCode = "4309100",
        number = "10",
        postalCode = "95670000",
        state = AddressDto.State.RS,
        street = "Rua das Hortênsias",
    )

/** Um hotel já configurado, com [logo] (ou sem). */
internal fun configuredHotel(
    tradeName: String = "Hotel Teste",
    logo: String? = LOGO_ID,
) = HotelResponse(
    address = Option.Some(ADDRESS),
    cadastur = Option.Some(null),
    cnpj = Option.Some("11222333000181"),
    configured = true,
    id = Uuid.random(),
    legalName = Option.Some("Hotel Teste Ltda"),
    logoFileId = Option.Some(logo?.let { Uuid.parse(it) }),
    municipalRegistration = Option.Some("123"),
    taxRegime = Option.Some(HotelResponse.TaxRegime.SIMPLES_NACIONAL),
    timezone = "America/Sao_Paulo",
    tradeName = Option.Some(tradeName),
    updatedAt = "2026-11-27T10:00:00Z",
)

/** O hotel que ainda não foi configurado: só o fuso vem preenchido. */
internal fun unconfiguredHotel() =
    HotelResponse(
        configured = false,
        id = Uuid.random(),
        timezone = "America/Fortaleza",
        updatedAt = "2026-11-27T10:00:00Z",
    )

/** As políticas lidas: early e late ligados, duas faixas de criança e os dois textos. */
internal fun policySettings() =
    PolicySettingsDto(
        additionalPolicyText = Option.Some("Confirmação por e-mail."),
        checkInTime = "14:00",
        checkOutTime = "12:00",
        childAgeBands =
            listOf(
                ChildAgeBandDto(label = "Bebê", maxAge = 2, minAge = 0),
                ChildAgeBandDto(label = "Criança", maxAge = 11, minAge = 3),
            ),
        childMaxAge = 11,
        cleaningWindowMinutes = 90,
        earlyCheckIn = Option.Some(EarlyLateDto(fee = "50.00", limitTime = "08:00")),
        lateCheckOut = Option.Some(EarlyLateDto(fee = "80.00", limitTime = "18:00")),
        stayPolicyText = "Silêncio após as 22h.",
    )

/** Os parâmetros operacionais lidos (o horário do contrato vem com segundos). */
internal fun operationalValue() =
    OperationalSettingsDto(
        endOfDayTime = "03:00:00",
        lostAndFoundRetentionDays = 90,
        preReservationAlertLeadHours = 12,
        preReservationExpiryHours = 48,
    )

/** As taxas lidas, na escala do contrato: percentual em pontos (`10.0000` = 10%), com a taxa de turismo cobrada. */
internal fun taxValue() =
    TaxSettingsDto(
        issRate = "2.5000",
        serviceChargeRate = "10.0000",
        tourismFeePerPersonNight = Option.Some("3.50"),
    )

/** A fonte falsa dos dados do hotel; as leituras e as escritas são trocáveis e ficam registradas. */
internal class FakeHotelSettingsSource : HotelSettingsSource {
    var hotel: () -> HotelVersion<HotelResponse> = { HotelVersion(configuredHotel(), "\"1\"") }
    var update: (HotelInput, String) -> HotelVersion<HotelResponse> =
        { _, _ -> HotelVersion(configuredHotel(), "\"2\"") }
    var upload: () -> String = { NEW_LOGO_ID }
    var download: (String) -> ByteArray = { error("não usado") }
    val updates = mutableListOf<Pair<HotelInput, String>>()
    val uploads = mutableListOf<Pair<LogoUpload, String>>()
    val downloads = mutableListOf<String>()

    /** Com valor, o download espera por ele (para provar o que a tela mostra enquanto ele não volta). */
    var downloadGate: CompletableDeferred<Unit>? = null
    var reads = 0
    var readPolicies: () -> HotelVersion<PolicySettingsDto> = { HotelVersion(policySettings(), "\"p1\"") }
    var updatePolicies: (PolicySettingsDto, String) -> HotelVersion<PolicySettingsDto> =
        { value, _ -> HotelVersion(value, "\"p2\"") }
    val policyUpdates = mutableListOf<Pair<PolicySettingsDto, String>>()
    var policyReads = 0
    var readOperational: () -> HotelVersion<OperationalSettingsDto> = { HotelVersion(operationalValue(), "\"o1\"") }
    var updateOperational: (OperationalSettingsDto, String) -> HotelVersion<OperationalSettingsDto> =
        { value, _ -> HotelVersion(value, "\"o2\"") }
    val operationalUpdates = mutableListOf<Pair<OperationalSettingsDto, String>>()
    var readTaxes: () -> HotelVersion<TaxSettingsDto> = { HotelVersion(taxValue(), "\"t1\"") }
    var updateTaxes: (TaxSettingsDto, String) -> HotelVersion<TaxSettingsDto> =
        { value, _ -> HotelVersion(value, "\"t2\"") }
    val taxUpdates = mutableListOf<Pair<TaxSettingsDto, String>>()

    override suspend fun hotel(): HotelVersion<HotelResponse> {
        reads++
        return hotel.invoke()
    }

    override suspend fun updateHotel(
        input: HotelInput,
        etag: String,
    ): HotelVersion<HotelResponse> {
        updates += input to etag
        return update(input, etag)
    }

    override suspend fun uploadLogo(
        input: LogoUpload,
        clientFileId: String,
    ): String {
        uploads += input to clientFileId
        return upload()
    }

    override suspend fun downloadLogo(fileId: String): ByteArray {
        downloads += fileId
        downloadGate?.await()
        return download(fileId)
    }

    override suspend fun operationalSettings(): HotelVersion<OperationalSettingsDto> = readOperational()

    override suspend fun updateOperationalSettings(
        value: OperationalSettingsDto,
        etag: String,
    ): HotelVersion<OperationalSettingsDto> {
        operationalUpdates += value to etag
        return updateOperational.invoke(value, etag)
    }

    override suspend fun policies(): HotelVersion<PolicySettingsDto> {
        policyReads++
        return readPolicies()
    }

    override suspend fun updatePolicies(
        value: PolicySettingsDto,
        etag: String,
    ): HotelVersion<PolicySettingsDto> {
        policyUpdates += value to etag
        return updatePolicies.invoke(value, etag)
    }

    override suspend fun taxSettings(): HotelVersion<TaxSettingsDto> = readTaxes()

    override suspend fun updateTaxSettings(
        value: TaxSettingsDto,
        etag: String,
    ): HotelVersion<TaxSettingsDto> {
        taxUpdates += value to etag
        return updateTaxes.invoke(value, etag)
    }
}
