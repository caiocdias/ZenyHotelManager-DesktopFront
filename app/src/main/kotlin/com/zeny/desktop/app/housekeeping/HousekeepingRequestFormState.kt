package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.facade.LocalValidationException
import com.zeny.desktop.core.facade.TaskRequest
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

private const val TASKS_REQUEST = "housekeeping.tasks.request"
private const val CONFIG_READ = "housekeeping.config.read"
private const val REGISTRY_READ = "rooms.registry.read"
private const val STATUS_READ = "rooms.status.read"
private const val DAYS_AHEAD = 30L
private const val MAX_NOTES = 500
private val PT_BR = Locale.forLanguageTag("pt-BR")

/** Uma escolha do formulário: o id e o rótulo (o nome do tipo ou da área, "UH <número>"). */
data class RequestOption(
    val id: String,
    val label: String,
)

/**
 * O formulário "Nova tarefa avulsa" da aba "Tarefas". Ele existe ([offered]) com `housekeeping.tasks.request` **e**
 * `housekeeping.config.read` nas [permissions]; com a primeira sem a segunda, a aba mostra o [notice]. O botão vale da
 * data operacional (lida do servidor ao nascer; a falha fica em [businessDateError] e [reloadBusinessDate] tenta de
 * novo) até +30 dias ([offeredOn]); [open] abre na data da aba e lê as
 * opções: os tipos de limpeza ativos, por nome; as UHs pelo número, só com `rooms.status.read`; as áreas ativas, por
 * nome, só com `rooms.registry.read`. UH e área se excluem.
 *
 * [submit] manda um pedido por clique (desabilitado em voo; o contrato não tem `Idempotency-Key` e o `409
 * HOUSEKEEPING_TASK_ALREADY_EXISTS` impede a duplicata), com as observações aparadas (até 500). A tarefa criada vai a
 * [onCreated] (a lista a mostra na hora) e o formulário fecha; a recusa definitiva mostra a mensagem do catálogo; o
 * resultado desconhecido (o que `classifyWriteFailure` não dá por definitivo: rede, resposta ilegível, sessão que
 * caiu, `5xx`) mostra o aviso fixo e chama [onUnknownOutcome] (a lista relê), sem repetir.
 * As observações ficam fora do `toString`. As mutações correm no escopo da UI; [close] cancela o que voa.
 */
@Suppress("TooManyFunctions") // uma ação por controle do formulário, mais as leituras e o envio
class HousekeepingRequestFormState(
    private val source: HousekeepingTasksSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val onCreated: (HousekeepingTask) -> Unit,
    private val onUnknownOutcome: () -> Unit = {},
) {
    private val requests = TASKS_REQUEST in permissions
    private val readsRooms = STATUS_READ in permissions
    private val readsAreas = REGISTRY_READ in permissions
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var optionsJob: Job? = null
    private var optionsGeneration = 0
    private var closed = false

    /** O perfil pede e lê os tipos de limpeza: o botão pode aparecer. */
    val offered: Boolean = requests && CONFIG_READ in permissions

    /** O aviso de quem pede sem ler os tipos; nulo nos outros casos. */
    val notice: String? = HousekeepingText.REQUEST_NEEDS_TYPES.takeIf { requests && !offered }

    private var businessDate by mutableStateOf<BusinessDate?>(null)
    private var readingDate = false

    /** A falha da leitura da data operacional (sem ela, o botão não aparece); nula quando lida. */
    var businessDateError by mutableStateOf<String?>(null)
        private set

    var visible by mutableStateOf(false)
        private set

    /** A data do pedido: a da aba quando o formulário abriu. */
    var date by mutableStateOf<BusinessDate?>(null)
        private set

    var loading by mutableStateOf(false)
        private set

    var types by mutableStateOf<List<RequestOption>>(emptyList())
        private set

    var rooms by mutableStateOf<List<RequestOption>>(emptyList())
        private set

    var areas by mutableStateOf<List<RequestOption>>(emptyList())
        private set

    var typeId by mutableStateOf<String?>(null)
        private set

    var roomId by mutableStateOf<String?>(null)
        private set

    var areaId by mutableStateOf<String?>(null)
        private set

    var notes by mutableStateOf("")

    var sending by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    val canSubmit: Boolean
        get() = visible && !sending && !loading && typeId != null && (roomId != null || areaId != null)

    init {
        reloadBusinessDate()
    }

    /** Relê a data operacional se ela ainda falta (a aba recarregou ou a operadora pediu de novo); lida, não relê. */
    fun reloadBusinessDate() {
        val missing = offered && businessDate == null
        if (closed || !missing || readingDate) return
        readingDate = true
        ownScope.launch { readBusinessDate() }
    }

    /** O botão vale para [day]: o perfil pede e a data vai da operacional até +30 dias. */
    fun offeredOn(day: BusinessDate?): Boolean {
        val today = businessDate
        return offered &&
            day != null &&
            today != null &&
            !day.value.isBefore(today.value) &&
            !day.value.isAfter(today.value.plusDays(DAYS_AHEAD))
    }

    /** Abre o formulário vazio na data [day] da aba e lê as opções; fora da janela, não abre. */
    fun open(day: BusinessDate) {
        if (closed || visible || !offeredOn(day)) return
        date = day
        typeId = null
        roomId = null
        areaId = null
        notes = ""
        error = null
        visible = true
        loadOptions()
    }

    fun chooseType(id: String) {
        if (!sending) typeId = id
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

    /** Fecha sem pedir; com o pedido em voo, não fecha. */
    fun cancel() {
        if (sending) return
        optionsJob?.cancel()
        loading = false
        visible = false
    }

    /** Um pedido por clique; as observações acima de 500 caracteres ficam no formulário, sem ir à rede. */
    fun submit() {
        val text = notes.trim()
        val day = date
        val type = typeId
        when {
            closed || !canSubmit || day == null || type == null -> Unit
            text.length > MAX_NOTES -> error = HousekeepingText.NOTES_TOO_LONG
            else -> send(TaskRequest(type, roomId, areaId, day, text.ifEmpty { null }))
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String =
        "HousekeepingRequestFormState(visible=$visible, date=${date?.toApi()}, typeId=$typeId, roomId=$roomId, " +
            "areaId=$areaId, sending=$sending, error=${error != null})"

    /** O pedido em voo desabilita o botão já no clique: um segundo clique não manda nada. */
    private fun send(input: TaskRequest) {
        sending = true
        error = null
        ownScope.launch {
            try {
                val task = source.request(input)
                currentCoroutineContext().ensureActive()
                visible = false
                onCreated(task)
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

    private fun refused(e: Exception) {
        val api = e as? ApiError
        when {
            e is LocalValidationException -> {
                error = HousekeepingText.REQUEST_INVALID
            }

            api == null || classifyWriteFailure(api) != WriteFailure.DEFINITIVE -> {
                error = HousekeepingText.UNKNOWN_OUTCOME
                onUnknownOutcome()
            }

            else -> {
                error = api.userMessage
            }
        }
    }

    private suspend fun readBusinessDate() {
        try {
            businessDate = source.businessDay().date
            businessDateError = null
        } catch (
            // Sem a data operacional o botão não aparece; o aviso fica até a próxima leitura.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            businessDateError = HousekeepingText.REQUEST_DATE_FAILED
        } finally {
            readingDate = false
        }
    }

    private fun loadOptions() {
        optionsJob?.cancel()
        val mine = ++optionsGeneration
        loading = true
        optionsJob =
            ownScope.launch {
                try {
                    val collator = Collator.getInstance(PT_BR)
                    types =
                        source
                            .cleaningTypes()
                            .filter { it.active }
                            .map { RequestOption(it.id, it.name) }
                            .sortedWith(compareBy(collator) { it.label })
                    rooms =
                        if (readsRooms) {
                            source
                                .roomNumbers()
                                .entries
                                .sortedWith(compareBy({ it.value.length }, { it.value }))
                                .map { RequestOption(it.key, HousekeepingText.room(it.value)) }
                        } else {
                            emptyList()
                        }
                    areas =
                        if (readsAreas) {
                            source
                                .areas()
                                .filter { it.active }
                                .map { RequestOption(it.id, it.name) }
                                .sortedWith(compareBy(collator) { it.label })
                        } else {
                            emptyList()
                        }
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    error = (e as? ApiError ?: ApiError.Network(e)).userMessage
                } finally {
                    if (mine == optionsGeneration) loading = false
                }
            }
    }
}
