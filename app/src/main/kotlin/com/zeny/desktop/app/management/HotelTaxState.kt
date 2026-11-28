package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.HotelVersion
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import com.zeny.desktop.sdk.model.TaxSettingsDto
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.math.BigDecimal

internal const val SERVICE_CHARGE_RATE = "serviceChargeRate"
internal const val ISS_RATE = "issRate"
internal const val TOURISM_FEE = "tourismFeePerPersonNight"

private val TAX_FIELDS = setOf(SERVICE_CHARGE_RATE, ISS_RATE, TOURISM_FEE)

/** Até 3 dígitos inteiros e 4 decimais, com vírgula (o `%` final já saiu); a faixa quem confere é o servidor. */
private val PERCENT = Regex("""^\d{1,3}(,\d{1,4})?$""")

/**
 * A aba "Taxas" da seção "Hotel": taxa de serviço e ISS em percentual, e a taxa de turismo por pessoa-noite em reais
 * (vazia = não cobrada, `null` explícito). A escala é a do contrato: percentual em pontos (`10.0000` = 10%, não a
 * fração `0.10`); a tela mostra `10` ou `2,5`, aceita `10,5` e `10,5%` e envia o mesmo decimal (`BigDecimal`, sem
 * `Double`). Vazio ou ilegível no percentual é erro local; fora da faixa vai ao servidor e a recusa aparece no campo
 * (ou como mensagem). O `412` oferece "Recarregar" ([reload]) e não regrava. Sem `hotel.settings.manage`, só leitura.
 */
class HotelTaxState(
    private val source: HotelSettingsSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var job: Job? = null
    private var version by mutableStateOf<HotelVersion<TaxSettingsDto>?>(null)
    private var closed = false

    val canEdit = HOTEL_SETTINGS_MANAGE in permissions

    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<ApiError?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var staleOffered by mutableStateOf(false)
        private set
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    var serviceChargeRate by mutableStateOf("")
    var issRate by mutableStateOf("")
    var tourismFee by mutableStateOf("")

    val canSave: Boolean
        get() = canEdit && !loading && !saving && !staleOffered && version != null

    init {
        reload()
    }

    /** Relê as taxas e a versão; a edição, a recusa e o `412` somem. A leitura anterior em voo é cancelada. */
    fun reload() {
        if (closed) return
        job?.cancel()
        loading = true
        error = null
        job =
            ownScope.launch {
                try {
                    show(source.taxSettings())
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
        val value = checked() ?: return
        message = null
        saving = true
        ownScope.launch {
            try {
                val saved = source.updateTaxSettings(value, read.etag)
                currentCoroutineContext().ensureActive()
                show(saved)
                message = HotelSettingsText.TAXES_SAVED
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

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "HotelTaxState(loading=$loading, saving=$saving)"

    private fun show(fresh: HotelVersion<TaxSettingsDto>) {
        val taxes = fresh.value
        serviceChargeRate = percentText(taxes.serviceChargeRate)
        issRate = percentText(taxes.issRate)
        tourismFee = (taxes.tourismFeePerPersonNight as? Option.Some)?.value?.let(::moneyText).orEmpty()
        fieldErrors = emptyMap()
        message = null
        staleOffered = false
        version = fresh
    }

    /** O percentual do contrato (`10.0000`) como a tela mostra (`10`, `2,5`); ilegível, o texto como veio. */
    private fun percentText(rate: String): String =
        rate
            .trim()
            .toBigDecimalOrNull()
            ?.stripTrailingZeros()
            ?.toPlainString()
            ?.replace('.', ',') ?: rate

    private fun fail(failure: ApiError) {
        when (val outcome = saveFailureOf(failure, TAX_FIELDS)) {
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

    /** Confere o que a tela sabe conferir sem ir à rede; com alguma recusa, ela fica no campo e devolve `null`. */
    private fun checked(): TaxSettingsDto? {
        val errors = mutableMapOf<String, String>()
        val service = percent(SERVICE_CHARGE_RATE, serviceChargeRate, errors)
        val iss = percent(ISS_RATE, issRate, errors)
        val tourism = tourismFee(errors)
        fieldErrors = errors
        if (errors.isNotEmpty()) return null
        return TaxSettingsDto(
            issRate = checkNotNull(iss),
            serviceChargeRate = checkNotNull(service),
            tourismFeePerPersonNight = Option.Some(tourism),
        )
    }

    /** O percentual digitado (`10`, `10,5`, `10,5%`) como decimal do contrato, na mesma escala; sem mudar o valor. */
    private fun percent(
        field: String,
        text: String,
        errors: MutableMap<String, String>,
    ): String? {
        val typed = text.trim().removeSuffix("%").trim()
        if (PERCENT.matches(typed)) return BigDecimal(typed.replace(',', '.')).toPlainString()
        errors[field] = HotelSettingsText.INVALID_PERCENT
        return null
    }

    /** Vazio é "não cobrada" (`null`); o valor positivo ou não, o servidor confere. */
    private fun tourismFee(errors: MutableMap<String, String>): String? =
        when (val parsed = MoneyInput.parse(tourismFee)) {
            InputResult.Empty -> {
                null
            }

            is InputResult.Invalid -> {
                errors[TOURISM_FEE] = parsed.message
                null
            }

            is InputResult.Valid -> {
                parsed.value.toApi()
            }
        }
}
