package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.HotelVersion
import com.zeny.desktop.sdk.model.OperationalSettingsDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal const val END_OF_DAY_TIME = "endOfDayTime"
internal const val LOST_AND_FOUND_DAYS = "lostAndFoundRetentionDays"
internal const val ALERT_LEAD_HOURS = "preReservationAlertLeadHours"
internal const val EXPIRY_HOURS = "preReservationExpiryHours"

private val OPERATIONAL_FIELDS = setOf(END_OF_DAY_TIME, LOST_AND_FOUND_DAYS, ALERT_LEAD_HOURS, EXPIRY_HOURS)

/**
 * A aba "Parâmetros" da seção "Hotel": os parâmetros operacionais lidos com o `ETag` e editados por substituição
 * (ADR 0016). O horário do fechamento do dia vai em `HH:mm`; os prazos são inteiros sem sinal. O que a tela confere
 * falha no campo sem ir à rede; a recusa do servidor (`OPERATIONAL_SETTING_INVALID`, com o campo em `errors[]`) marca
 * o campo e mantém o digitado. O `412` oferece "Recarregar" ([reload]) e não regrava. Sem `hotel.settings.manage`,
 * só leitura. [close] cancela o que voa.
 */
class HotelOperationalState(
    private val source: HotelSettingsSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var job: Job? = null
    private var version by mutableStateOf<HotelVersion<OperationalSettingsDto>?>(null)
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

    var endOfDayTime by mutableStateOf("")
    var retentionDays by mutableStateOf("")
    var alertLeadHours by mutableStateOf("")
    var expiryHours by mutableStateOf("")

    val canSave: Boolean
        get() = canEdit && !loading && !saving && !staleOffered && version != null

    init {
        reload()
    }

    /** Relê os parâmetros e a versão; a edição, a recusa e o `412` somem. A leitura anterior em voo é cancelada. */
    fun reload() {
        if (closed) return
        job?.cancel()
        loading = true
        error = null
        job =
            ownScope.launch {
                try {
                    show(source.operationalSettings())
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
                val saved = source.updateOperationalSettings(value, read.etag)
                currentCoroutineContext().ensureActive()
                show(saved)
                message = HotelSettingsText.OPERATIONAL_SAVED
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

    override fun toString(): String = "HotelOperationalState(loading=$loading, saving=$saving)"

    private fun show(fresh: HotelVersion<OperationalSettingsDto>) {
        val settings = fresh.value
        endOfDayTime = hourMinute(settings.endOfDayTime)
        retentionDays = settings.lostAndFoundRetentionDays.toString()
        alertLeadHours = settings.preReservationAlertLeadHours.toString()
        expiryHours = settings.preReservationExpiryHours.toString()
        fieldErrors = emptyMap()
        message = null
        staleOffered = false
        version = fresh
    }

    private fun fail(failure: ApiError) {
        when (val outcome = saveFailureOf(failure, OPERATIONAL_FIELDS)) {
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
    private fun checked(): OperationalSettingsDto? {
        val errors = mutableMapOf<String, String>()
        val endOfDay = typedTime(END_OF_DAY_TIME, endOfDayTime, errors)
        val retention = typedWhole(LOST_AND_FOUND_DAYS, retentionDays, errors)
        val lead = typedWhole(ALERT_LEAD_HOURS, alertLeadHours, errors)
        val expiry = typedWhole(EXPIRY_HOURS, expiryHours, errors)
        fieldErrors = errors
        if (errors.isNotEmpty()) return null
        return OperationalSettingsDto(
            endOfDayTime = checkNotNull(endOfDay),
            lostAndFoundRetentionDays = checkNotNull(retention),
            preReservationAlertLeadHours = checkNotNull(lead),
            preReservationExpiryHours = checkNotNull(expiry),
        )
    }
}
