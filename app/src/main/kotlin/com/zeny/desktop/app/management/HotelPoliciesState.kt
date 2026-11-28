package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.folio.moneyOrNull
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.HotelVersion
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import com.zeny.desktop.sdk.model.ChildAgeBandDto
import com.zeny.desktop.sdk.model.EarlyLateDto
import com.zeny.desktop.sdk.model.PolicySettingsDto
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal const val CHECK_IN_TIME = "checkInTime"
internal const val CHECK_OUT_TIME = "checkOutTime"
internal const val CLEANING_WINDOW = "cleaningWindowMinutes"
internal const val EARLY_LIMIT = "earlyCheckIn.limitTime"
internal const val EARLY_FEE = "earlyCheckIn.fee"
internal const val LATE_LIMIT = "lateCheckOut.limitTime"
internal const val LATE_FEE = "lateCheckOut.fee"
internal const val CHILD_MAX_AGE = "childMaxAge"
internal const val CHILD_AGE_BANDS = "childAgeBands"
internal const val STAY_TEXT = "stayPolicyText"
internal const val ADDITIONAL_TEXT = "additionalPolicyText"

private val POLICY_FIELDS =
    setOf(
        CHECK_IN_TIME,
        CHECK_OUT_TIME,
        CLEANING_WINDOW,
        EARLY_LIMIT,
        EARLY_FEE,
        LATE_LIMIT,
        LATE_FEE,
        CHILD_MAX_AGE,
        CHILD_AGE_BANDS,
        STAY_TEXT,
        ADDITIONAL_TEXT,
    )
private val HOUR_MINUTE = Regex("""^([01]\d|2[0-3]):[0-5]\d$""")
private val WITH_SECONDS = Regex("""^(\d{2}:\d{2}):00$""")
private val WHOLE_NUMBER = Regex("""^\d{1,9}$""")
private const val CHILD_AGES_INVALID = "CHILD_AGES_INVALID"

/** Uma faixa etária de criança como a pessoa a digita (texto). */
class BandRow(
    label: String = "",
    minAge: String = "",
    maxAge: String = "",
) {
    var label by mutableStateOf(label)
    var minAge by mutableStateOf(minAge)
    var maxAge by mutableStateOf(maxAge)
}

/**
 * A aba "Políticas" da seção "Hotel": a política inteira lida com o `ETag` e editada por substituição (ADR 0016).
 * Horários em `HH:mm`, preço do early e do late em reais com vírgula (`MoneyInput`, sem `Double`), early e late
 * ligáveis (desligado vai `null` explícito) e as faixas de criança como digitadas, sem reordenar nem corrigir. O que
 * a tela confere falha no campo sem ir à rede; a recusa do servidor mostra a mensagem do catálogo e mantém o digitado.
 * O `412` oferece "Recarregar" ([reload]) e não regrava. Sem `hotel.settings.manage`, só leitura. [close] cancela o
 * que voa.
 */
@Suppress("TooManyFunctions") // ler, salvar, faixas e a conferência dos campos
class HotelPoliciesState(
    private val source: HotelSettingsSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var job: Job? = null
    private var version by mutableStateOf<HotelVersion<PolicySettingsDto>?>(null)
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

    var checkInTime by mutableStateOf("")
    var checkOutTime by mutableStateOf("")
    var cleaningWindow by mutableStateOf("")
    var earlyOn by mutableStateOf(false)
    var earlyLimit by mutableStateOf("")
    var earlyFee by mutableStateOf("")
    var lateOn by mutableStateOf(false)
    var lateLimit by mutableStateOf("")
    var lateFee by mutableStateOf("")
    var childMaxAge by mutableStateOf("")
    val bands = mutableStateListOf<BandRow>()
    var stayText by mutableStateOf("")
    var additionalText by mutableStateOf("")

    val canSave: Boolean
        get() = canEdit && !loading && !saving && !staleOffered && version != null

    init {
        reload()
    }

    /** Relê a política e a versão; a edição, a recusa e o `412` somem. A leitura anterior em voo é cancelada. */
    fun reload() {
        if (closed) return
        job?.cancel()
        loading = true
        error = null
        job =
            ownScope.launch {
                try {
                    show(source.policies())
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    error = e.asApiError()
                }
                loading = false
            }
    }

    fun addBand() {
        if (canEdit) bands += BandRow()
    }

    fun removeBand(index: Int) {
        if (canEdit && index in bands.indices) bands.removeAt(index)
    }

    fun save() {
        if (closed || !canSave) return
        val read = checkNotNull(version)
        val value = checked() ?: return
        message = null
        saving = true
        ownScope.launch {
            try {
                val saved = source.updatePolicies(value, read.etag)
                currentCoroutineContext().ensureActive()
                show(saved)
                message = HotelSettingsText.POLICIES_SAVED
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

    override fun toString(): String = "HotelPoliciesState(loading=$loading, saving=$saving)"

    private fun show(fresh: HotelVersion<PolicySettingsDto>) {
        val policy = fresh.value
        checkInTime = hourMinute(policy.checkInTime)
        checkOutTime = hourMinute(policy.checkOutTime)
        cleaningWindow = policy.cleaningWindowMinutes.toString()
        val early = (policy.earlyCheckIn as? Option.Some)?.value
        earlyOn = early != null
        earlyLimit = early?.let { hourMinute(it.limitTime) }.orEmpty()
        earlyFee = early?.let { feeText(it.fee) }.orEmpty()
        val late = (policy.lateCheckOut as? Option.Some)?.value
        lateOn = late != null
        lateLimit = late?.let { hourMinute(it.limitTime) }.orEmpty()
        lateFee = late?.let { feeText(it.fee) }.orEmpty()
        childMaxAge = policy.childMaxAge.toString()
        bands.clear()
        bands += policy.childAgeBands.map { BandRow(it.label, it.minAge.toString(), it.maxAge.toString()) }
        stayText = policy.stayPolicyText
        additionalText = (policy.additionalPolicyText as? Option.Some)?.value.orEmpty()
        fieldErrors = emptyMap()
        message = null
        staleOffered = false
        version = fresh
    }

    private fun hourMinute(time: String): String = WITH_SECONDS.matchEntire(time)?.groupValues?.get(1) ?: time

    /** O preço do contrato em reais com vírgula; fora do formato, o texto como veio (salvar o recusa). */
    private fun feeText(fee: String): String =
        moneyOrNull(fee.trim())?.amount?.toPlainString()?.replace('.', ',') ?: fee

    private fun fail(failure: ApiError) {
        if ((failure as? ApiError.Problem)?.code == CHILD_AGES_INVALID) {
            fieldErrors = mapOf(CHILD_AGE_BANDS to failure.userMessage)
            return
        }
        when (val outcome = saveFailureOf(failure, POLICY_FIELDS)) {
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
    private fun checked(): PolicySettingsDto? {
        val errors = mutableMapOf<String, String>()
        val checkIn = time(CHECK_IN_TIME, checkInTime, errors)
        val checkOut = time(CHECK_OUT_TIME, checkOutTime, errors)
        val cleaning = whole(CLEANING_WINDOW, cleaningWindow, errors)
        val childMax = whole(CHILD_MAX_AGE, childMaxAge, errors)
        val early = if (earlyOn) earlyLate(EARLY_LIMIT, earlyLimit, EARLY_FEE, earlyFee, errors) else null
        val late = if (lateOn) earlyLate(LATE_LIMIT, lateLimit, LATE_FEE, lateFee, errors) else null
        val typedBands = bands.mapIndexed { index, row -> band(index, row, errors) }
        fieldErrors = errors
        if (errors.isNotEmpty()) return null
        return PolicySettingsDto(
            additionalPolicyText = Option.Some(additionalText.trim().ifEmpty { null }),
            checkInTime = checkNotNull(checkIn),
            checkOutTime = checkNotNull(checkOut),
            childAgeBands = typedBands.filterNotNull(),
            childMaxAge = checkNotNull(childMax),
            cleaningWindowMinutes = checkNotNull(cleaning),
            earlyCheckIn = Option.Some(early),
            lateCheckOut = Option.Some(late),
            stayPolicyText = stayText,
        )
    }

    private fun time(
        field: String,
        text: String,
        errors: MutableMap<String, String>,
    ): String? {
        val typed = text.trim()
        if (HOUR_MINUTE.matches(typed)) return typed
        errors[field] = HotelSettingsText.INVALID_TIME
        return null
    }

    private fun whole(
        field: String,
        text: String,
        errors: MutableMap<String, String>,
    ): Int? {
        val typed = text.trim()
        if (WHOLE_NUMBER.matches(typed)) return typed.toInt()
        errors[field] = HotelSettingsText.INVALID_NUMBER
        return null
    }

    @Suppress("LongParameterList") // o horário e o preço, cada um com o nome do campo e o texto
    private fun earlyLate(
        limitField: String,
        limitText: String,
        feeField: String,
        feeText: String,
        errors: MutableMap<String, String>,
    ): EarlyLateDto? {
        val limit = time(limitField, limitText, errors)
        val fee =
            when (val parsed = MoneyInput.parse(feeText)) {
                InputResult.Empty -> {
                    errors[feeField] = HotelSettingsText.REQUIRED
                    null
                }

                is InputResult.Invalid -> {
                    errors[feeField] = parsed.message
                    null
                }

                is InputResult.Valid -> {
                    if (parsed.value.amount.signum() < 0) {
                        errors[feeField] = HotelSettingsText.NEGATIVE_FEE
                        null
                    } else {
                        parsed.value.toApi()
                    }
                }
            }
        return if (limit == null || fee == null) null else EarlyLateDto(fee = fee, limitTime = limit)
    }

    private fun band(
        index: Int,
        row: BandRow,
        errors: MutableMap<String, String>,
    ): ChildAgeBandDto? {
        val min =
            row.minAge
                .trim()
                .takeIf { WHOLE_NUMBER.matches(it) }
                ?.toInt()
        val max =
            row.maxAge
                .trim()
                .takeIf { WHOLE_NUMBER.matches(it) }
                ?.toInt()
        if (min == null || max == null) {
            errors["$CHILD_AGE_BANDS[$index]"] = HotelSettingsText.INVALID_NUMBER
            return null
        }
        return ChildAgeBandDto(label = row.label.trim(), maxAge = max, minAge = min)
    }
}
