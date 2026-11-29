package com.zeny.desktop.app.maintenance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.LocalValidationException
import com.zeny.desktop.core.facade.WorkOrderCategory
import com.zeny.desktop.core.facade.WorkOrderLocation
import com.zeny.desktop.core.facade.WorkOrderOpenInput
import com.zeny.desktop.core.facade.WorkOrderOrigin
import com.zeny.desktop.core.facade.WorkOrderPriority
import com.zeny.desktop.core.facade.WorkOrderVersion
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

private const val MANAGE = "maintenance.workorders.manage"
private const val ASSIGNMENTS_MANAGE = "housekeeping.assignments.manage"
private const val MAX_DESCRIPTION = 2000
private val TIME_SHAPE = Regex("""^\d{2}:\d{2}$""")

internal const val DESCRIPTION_FIELD = "description"
internal const val DUE_FIELD = "due"

/** A origem padrão da abertura: quem gere, a Manutenção; a governanta, a Governança; os demais, a Recepção. */
fun defaultOrigin(permissions: Set<String>): WorkOrderOrigin =
    when {
        MANAGE in permissions -> WorkOrderOrigin.MAINTENANCE
        ASSIGNMENTS_MANAGE in permissions -> WorkOrderOrigin.HOUSEKEEPING
        else -> WorkOrderOrigin.RECEPTION
    }

/**
 * O formulário "Nova OS": o local (uma UH **ou** uma área, entre as que o perfil lê), a categoria, a prioridade (padrão
 * `NORMAL`), a descrição (aparada, obrigatória, até 2000), o prazo opcional (data `dd/mm/aaaa` e hora `hh:mm` no fuso
 * do hotel, os dois juntos ou nenhum) e a origem (padrão por [defaultOrigin]; `CHECKLIST` nunca é oferecida). Cada
 * campo é conferido sem ir à rede. [submit] manda um pedido por clique (o contrato não tem `Idempotency-Key`); a ordem
 * criada vai a [onCreated] e o formulário fecha; a recusa definitiva mostra a mensagem do catálogo; o resultado
 * desconhecido mostra o aviso fixo e chama [onUnknownOutcome] (a lista relê), sem repetir. A descrição fica fora do
 * `toString`. As mutações correm no escopo da UI; [close] cancela o que voa.
 */
@Suppress("TooManyFunctions", "LongParameterList") // os controles do formulário e as entradas da assinatura do plano
class WorkOrderOpenFormState(
    private val source: MaintenanceSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val labels: WorkOrderLabels,
    private val onCreated: (WorkOrderVersion) -> Unit,
    private val onUnknownOutcome: () -> Unit = {},
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val defaultOrigin = defaultOrigin(permissions)
    private var closed = false

    var visible by mutableStateOf(false)
        private set
    var roomId by mutableStateOf<String?>(null)
        private set
    var areaId by mutableStateOf<String?>(null)
        private set
    var category by mutableStateOf<WorkOrderCategory?>(null)
    var priority by mutableStateOf(WorkOrderPriority.NORMAL)
    var description by mutableStateOf("")
    var dueDate by mutableStateOf("")
    var dueTime by mutableStateOf("")
    var origin by mutableStateOf(defaultOrigin)
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var sending by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    val roomOptions get() = labels.roomOptions
    val areaOptions get() = labels.areaOptions

    /** A origem pode ser trocada entre as três que o contrato aceita na abertura. */
    val origins: List<WorkOrderOrigin> = WorkOrderOrigin.entries

    val canSubmit: Boolean
        get() =
            visible && !sending && (roomId != null || areaId != null) && category != null && description.isNotBlank()

    fun open() {
        if (closed || visible) return
        roomId = null
        areaId = null
        category = null
        priority = WorkOrderPriority.NORMAL
        description = ""
        dueDate = ""
        dueTime = ""
        origin = defaultOrigin
        fieldErrors = emptyMap()
        error = null
        visible = true
    }

    /** A UH [id]; a área escolhida sai. */
    fun chooseRoom(id: String) {
        if (sending) return
        roomId = id
        areaId = null
    }

    /** A área [id]; a UH escolhida sai. */
    fun chooseArea(id: String) {
        if (sending) return
        areaId = id
        roomId = null
    }

    /** Fecha sem abrir a OS; com o pedido em voo, não fecha. */
    fun cancel() {
        if (!sending) visible = false
    }

    fun submit() {
        if (closed || !canSubmit) return
        val input = checked() ?: return
        sending = true
        error = null
        ownScope.launch {
            try {
                val created = source.open(input)
                currentCoroutineContext().ensureActive()
                visible = false
                onCreated(created)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                refused(e)
            } finally {
                sending = false
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String =
        "WorkOrderOpenFormState(visible=$visible, roomId=$roomId, areaId=$areaId, sending=$sending)"

    private fun checked(): WorkOrderOpenInput? {
        val text = description.trim()
        val errors = mutableMapOf<String, String>()
        if (text.length > MAX_DESCRIPTION) errors[DESCRIPTION_FIELD] = MaintenanceText.DESCRIPTION_TOO_LONG
        val due = dueInstant(dueDate, dueTime, labels.zone, errors)
        fieldErrors = errors
        val location =
            roomId?.let { WorkOrderLocation.Room(it) } ?: areaId?.let { WorkOrderLocation.Area(it) }
        val kind = category
        return if (errors.isEmpty() && location != null && kind != null) {
            WorkOrderOpenInput(location, kind, priority, text, due, origin)
        } else {
            null
        }
    }

    private fun refused(e: Exception) {
        val api = e as? ApiError
        when {
            e is LocalValidationException -> {
                error = MaintenanceText.INVALID
            }

            api == null || classifyWriteFailure(api) != WriteFailure.DEFINITIVE -> {
                error = MaintenanceText.UNKNOWN_OUTCOME
                onUnknownOutcome()
            }

            else -> {
                error = api.userMessage
            }
        }
    }
}

/**
 * O prazo local do hotel como instante; data e hora andam juntas, e sem o fuso lido não há prazo. Os dois em branco
 * são "sem prazo" (nulo, sem recusa); a recusa vai a [errors] em [DUE_FIELD].
 */
internal fun dueInstant(
    dateText: String,
    timeText: String,
    zone: ZoneId?,
    errors: MutableMap<String, String>,
): Instant? {
    val dateTrimmed = dateText.trim()
    val timeTrimmed = timeText.trim()
    if (dateTrimmed.isEmpty() && timeTrimmed.isEmpty()) return null
    val date = DateInput.parse(dateTrimmed)
    val time = parseTime(timeTrimmed)
    return when {
        dateTrimmed.isEmpty() || timeTrimmed.isEmpty() -> {
            errors[DUE_FIELD] = MaintenanceText.DUE_INCOMPLETE
            null
        }

        date is InputResult.Invalid -> {
            errors[DUE_FIELD] = date.message
            null
        }

        time == null -> {
            errors[DUE_FIELD] = MaintenanceText.INVALID_TIME
            null
        }

        zone == null -> {
            errors[DUE_FIELD] = MaintenanceText.NO_ZONE
            null
        }

        date is InputResult.Valid -> {
            LocalDateTime.of(date.value.value, time).atZone(zone).toInstant()
        }

        else -> {
            null
        }
    }
}

private fun parseTime(text: String): LocalTime? =
    if (TIME_SHAPE.matches(text)) {
        try {
            LocalTime.parse(text)
        } catch (_: DateTimeParseException) {
            null
        }
    } else {
        null
    }
