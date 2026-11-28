package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.HotelInput
import com.zeny.desktop.core.facade.HotelVersion
import com.zeny.desktop.sdk.model.AddressDto
import com.zeny.desktop.sdk.model.HotelRequest
import com.zeny.desktop.sdk.model.HotelResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val TRADE_NAME = "tradeName"
private const val LEGAL_NAME = "legalName"
private const val CNPJ = "cnpj"
private const val CADASTUR = "cadastur"
private const val MUNICIPAL_REGISTRATION = "municipalRegistration"
private const val TAX_REGIME = "taxRegime"
private const val TIMEZONE = "timezone"
private const val STREET = "address.street"
private const val NUMBER = "address.number"
private const val COMPLEMENT = "address.complement"
private const val DISTRICT = "address.district"
private const val CITY = "address.city"
private const val STATE = "address.state"
private const val POSTAL_CODE = "address.postalCode"
private const val IBGE_CITY_CODE = "address.ibgeCityCode"

private val REQUIRED_TEXTS = listOf(TRADE_NAME, LEGAL_NAME, CNPJ, TIMEZONE, STREET, NUMBER, DISTRICT, CITY)
private val FIELDS =
    REQUIRED_TEXTS.toSet() +
        setOf(CADASTUR, MUNICIPAL_REGISTRATION, TAX_REGIME, COMPLEMENT, STATE, POSTAL_CODE, IBGE_CITY_CODE)
private val CNPJ_PUNCTUATION = Regex("""[.\-/\s]""")
private val NON_DIGITS = Regex("""\D""")

/**
 * A aba "Dados" da seção "Hotel": os dados do hotel lidos com o `ETag` e editados por substituição (ADR 0016). Lê ao
 * nascer; "Recarregar" ([reload]) relê e descarta a edição. Opcional apagado vai `null`, nunca `""`; o CNPJ vai sem
 * pontuação e o CEP só com os dígitos. Os obrigatórios em branco ficam marcados no campo, sem ir à rede; a recusa do
 * servidor (`errors[]` do `400`) marca o campo e mantém o que foi digitado. O `412` mostra a mensagem e oferece
 * "Recarregar", sem regravar sozinho. Sem `hotel.settings.manage`, a aba é só leitura. O logotipo escolhido é enviado
 * na hora ([chooseLogo], com a `clientFileId` da escolha) e o id vai no próximo [save]; depois de salvar, [onHotelChanged]
 * avisa a casca para reler o topo. [close] cancela o que voa.
 */
@Suppress("TooManyFunctions") // ler, salvar, escolher o logotipo e a conferência dos campos
class HotelDataState(
    private val source: HotelSettingsSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val pickLogo: suspend () -> LogoPick,
    private val onHotelChanged: () -> Unit,
    private val newClientFileId: () -> String,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var job: Job? = null
    private var version by mutableStateOf<HotelVersion<HotelResponse>?>(null)
    private var chosenLogoId by mutableStateOf<String?>(null)
    private var closed = false

    /** Pode editar: tem `hotel.settings.manage`. */
    val canEdit = HOTEL_SETTINGS_MANAGE in permissions

    var loading by mutableStateOf(true)
        private set

    /** A leitura falhou e a aba não tem os dados: "Tentar de novo". */
    var error by mutableStateOf<ApiError?>(null)
        private set
    var saving by mutableStateOf(false)
        private set

    /** O resultado da última escrita ou escolha, já em pt-BR. */
    var message by mutableStateOf<String?>(null)
        private set

    /** `412`: a aba oferece "Recarregar" e não regrava. */
    var staleOffered by mutableStateOf(false)
        private set

    /** A recusa de cada campo (local ou do `errors[]`), pelo nome do campo do contrato. */
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    var tradeName by mutableStateOf("")
    var legalName by mutableStateOf("")
    var cnpj by mutableStateOf("")
    var cadastur by mutableStateOf("")
    var municipalRegistration by mutableStateOf("")
    var taxRegime by mutableStateOf<HotelRequest.TaxRegime?>(null)
    var timezone by mutableStateOf("")
    var street by mutableStateOf("")
    var number by mutableStateOf("")
    var complement by mutableStateOf("")
    var district by mutableStateOf("")
    var city by mutableStateOf("")
    var uf by mutableStateOf("")
    var postalCode by mutableStateOf("")
    var ibgeCityCode by mutableStateOf("")

    /** Aberta, com os dados lidos, fora de leitura, escrita e `412`, e com permissão. */
    val canSave: Boolean
        get() = canEdit && !loading && !saving && !staleOffered && version != null

    private val canChooseLogo: Boolean
        get() = canEdit && !loading && !saving

    /** O que a aba diz do logotipo: o novo já enviado, o do hotel ou nenhum. */
    val logoText: String
        get() =
            when {
                chosenLogoId != null -> HotelSettingsText.LOGO_CHOSEN
                currentLogoId() != null -> HotelSettingsText.LOGO_CURRENT
                else -> HotelSettingsText.LOGO_NONE
            }

    init {
        reload()
    }

    /** Relê os dados e a versão; a edição, a recusa e o `412` somem. A leitura anterior em voo é cancelada. */
    fun reload() {
        if (closed) return
        job?.cancel()
        loading = true
        error = null
        job =
            ownScope.launch {
                try {
                    show(source.hotel())
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    error = e.asApiError()
                }
                loading = false
            }
    }

    fun save() {
        if (closed || !canSave) return
        val read = checkNotNull(version)
        val input = checked() ?: return
        message = null
        saving = true
        ownScope.launch {
            try {
                val saved = source.updateHotel(input, read.etag)
                currentCoroutineContext().ensureActive()
                show(saved)
                message = HotelSettingsText.SAVED
                onHotelChanged()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asApiError())
            } finally {
                saving = false
            }
        }
    }

    /**
     * Escolhe o logotipo no disco e o envia; o id fica para o próximo [save]. A recusa da leitura mostra a mensagem
     * sem chamar o servidor; a do envio (`422 LOGO_FILE_INVALID`) mantém o logotipo anterior.
     */
    fun chooseLogo() {
        if (closed || !canChooseLogo) return
        saving = true
        ownScope.launch {
            try {
                when (val pick = pickLogo()) {
                    LogoPick.Cancelled -> {
                        Unit
                    }

                    is LogoPick.Refused -> {
                        message = pick.message
                    }

                    is LogoPick.Picked -> {
                        message = null
                        chosenLogoId = source.uploadLogo(pick.logo, newClientFileId())
                    }
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = e.asApiError().userMessage
            } finally {
                saving = false
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "HotelDataState(loading=$loading, saving=$saving)"

    private fun currentLogoId(): String? = (version?.value?.logoFileId as? Option.Some)?.value?.toString()

    private fun show(fresh: HotelVersion<HotelResponse>) {
        val hotel = fresh.value
        val address = (hotel.address as? Option.Some)?.value
        tradeName = textOf(hotel.tradeName)
        legalName = textOf(hotel.legalName)
        cnpj = textOf(hotel.cnpj)
        cadastur = textOf(hotel.cadastur)
        municipalRegistration = textOf(hotel.municipalRegistration)
        taxRegime = (hotel.taxRegime as? Option.Some)?.value?.let { HotelRequest.TaxRegime.fromSerialOrNull(it.value) }
        timezone = hotel.timezone
        street = address?.street.orEmpty()
        number = address?.number.orEmpty()
        complement = address?.let { textOf(it.complement) }.orEmpty()
        district = address?.district.orEmpty()
        city = address?.city.orEmpty()
        uf = address?.state?.value.orEmpty()
        postalCode = address?.postalCode.orEmpty()
        ibgeCityCode = address?.ibgeCityCode.orEmpty()
        chosenLogoId = null
        fieldErrors = emptyMap()
        message = null
        staleOffered = false
        version = fresh
    }

    private fun textOf(option: Option<String?>): String = (option as? Option.Some)?.value.orEmpty()

    private fun fail(failure: ApiError) {
        when (val outcome = saveFailureOf(failure, FIELDS)) {
            is SaveFailure.Stale -> {
                staleOffered = true
                message = outcome.message
            }

            is SaveFailure.Refused -> {
                fieldErrors = outcome.fieldErrors
                message = outcome.message
            }
        }
    }

    /** Confere os obrigatórios sem ir à rede; com alguma recusa, ela fica no campo e devolve `null`. */
    private fun checked(): HotelInput? {
        val errors = mutableMapOf<String, String>()
        val texts =
            mapOf(
                TRADE_NAME to tradeName,
                LEGAL_NAME to legalName,
                CNPJ to cnpj,
                TIMEZONE to timezone,
                STREET to street,
                NUMBER to number,
                DISTRICT to district,
                CITY to city,
                POSTAL_CODE to postalCode,
                IBGE_CITY_CODE to ibgeCityCode,
            )
        texts.filterValues { it.isBlank() }.keys.forEach { errors[it] = HotelSettingsText.REQUIRED }
        val state = AddressDto.State.fromSerialOrNull(uf.trim().uppercase())
        if (state == null) errors[STATE] = HotelSettingsText.INVALID_STATE
        val regime = taxRegime
        if (regime == null) errors[TAX_REGIME] = HotelSettingsText.PICK_TAX_REGIME
        fieldErrors = errors
        if (errors.isNotEmpty() || state == null || regime == null) return null
        return HotelInput(
            tradeName = tradeName.trim(),
            legalName = legalName.trim(),
            cnpj = cnpj.replace(CNPJ_PUNCTUATION, "").uppercase(),
            cadastur = cadastur.trim().ifEmpty { null },
            municipalRegistration = municipalRegistration.trim().ifEmpty { null },
            taxRegime = regime,
            timezone = timezone.trim(),
            address =
                AddressDto(
                    city = city.trim(),
                    complement = Option.Some(complement.trim().ifEmpty { null }),
                    district = district.trim(),
                    ibgeCityCode = ibgeCityCode.trim(),
                    number = number.trim(),
                    postalCode = postalCode.replace(NON_DIGITS, ""),
                    state = state,
                    street = street.trim(),
                ),
            logoFileId = chosenLogoId ?: currentLogoId(),
        )
    }
}
