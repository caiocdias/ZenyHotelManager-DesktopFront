package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.LocalValidationException
import com.zeny.desktop.core.facade.LostAndFoundItem
import com.zeny.desktop.core.facade.LostAndFoundRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

private const val MAX_DESCRIPTION = 500
private const val MAX_STORAGE_PLACE = 100
private val PT_BR = Locale.forLanguageTag("pt-BR")

/**
 * O formulário "Registrar achado" da aba "Achados" (só com `housekeeping.occurrences.report`). [open] lê as opções:
 * as UHs pelo número, só com [readsRooms] (`rooms.status.read`), e as áreas ativas, por nome, só com [readsAreas]
 * (`rooms.registry.read`); UH e área se excluem. [submit] manda um registro por clique (desabilitado em voo; o
 * contrato não tem `Idempotency-Key`), com a descrição (obrigatória, até 500) e a guarda (opcional, até 100; vazia vai
 * ausente) aparadas e recusadas no campo antes da rede. O item criado vai a [onCreated] (a lista o mostra na hora) e o
 * formulário fecha; a recusa definitiva mostra a mensagem do catálogo; o resultado desconhecido guarda o aviso fixo,
 * fecha o formulário (nada fica pronto para reenviar) e chama [onUnknownOutcome] (a aba avisa e relê a lista). Os
 * textos ficam fora do `toString`. Corre no [scope] da aba.
 */
@Suppress("TooManyFunctions") // uma ação por controle do formulário, mais as leituras e o envio
class LostAndFoundRegisterForm internal constructor(
    private val source: OccurrencesSource,
    private val scope: CoroutineScope,
    private val readsRooms: Boolean,
    private val readsAreas: Boolean,
    private val onCreated: (LostAndFoundItem) -> Unit,
    private val onUnknownOutcome: () -> Unit,
) {
    private var optionsJob: Job? = null
    private var optionsGeneration = 0
    private var closed = false

    var visible by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)
        private set

    var rooms by mutableStateOf<List<RequestOption>>(emptyList())
        private set

    var areas by mutableStateOf<List<RequestOption>>(emptyList())
        private set

    var roomId by mutableStateOf<String?>(null)
        private set

    var areaId by mutableStateOf<String?>(null)
        private set

    var description by mutableStateOf("")

    var storagePlace by mutableStateOf("")

    var sending by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    val canSubmit: Boolean
        get() = visible && !sending && !loading && (roomId != null || areaId != null)

    /** Abre o formulário vazio e lê as opções. */
    fun open() {
        if (closed || visible) return
        roomId = null
        areaId = null
        description = ""
        storagePlace = ""
        error = null
        visible = true
        loadOptions()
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

    /** Fecha sem registrar; com o registro em voo, não fecha. */
    fun cancel() {
        if (sending) return
        optionsJob?.cancel()
        loading = false
        visible = false
    }

    /** Um registro por clique; o texto fora do limite fica no campo, sem ir à rede. */
    fun submit() {
        if (closed || !canSubmit) return
        val text = description.trim()
        val place = storagePlace.trim()
        error =
            when {
                text.isEmpty() -> OccurrenceText.NEEDS_DESCRIPTION
                text.length > MAX_DESCRIPTION -> OccurrenceText.DESCRIPTION_TOO_LONG
                place.length > MAX_STORAGE_PLACE -> OccurrenceText.STORAGE_PLACE_TOO_LONG
                else -> null
            }
        if (error == null) send(LostAndFoundRequest(roomId, areaId, text, place.ifEmpty { null }))
    }

    internal fun close() {
        closed = true
        optionsJob?.cancel()
    }

    override fun toString(): String =
        "LostAndFoundRegisterForm(visible=$visible, roomId=$roomId, areaId=$areaId, sending=$sending, " +
            "error=${error != null})"

    /** O registro em voo desabilita o botão já no clique: um segundo clique não manda nada. */
    private fun send(input: LostAndFoundRequest) {
        sending = true
        scope.launch {
            try {
                val item = source.register(input)
                currentCoroutineContext().ensureActive()
                visible = false
                onCreated(item)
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
                error = OccurrenceText.INVALID
            }

            api == null || classifyWriteFailure(api) != WriteFailure.DEFINITIVE -> {
                error = OccurrenceText.UNKNOWN_OUTCOME
                visible = false
                onUnknownOutcome()
            }

            else -> {
                error = api.userMessage
            }
        }
    }

    private fun loadOptions() {
        optionsJob?.cancel()
        val mine = ++optionsGeneration
        loading = true
        optionsJob =
            scope.launch {
                try {
                    val collator = Collator.getInstance(PT_BR)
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
