package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.DamageReport
import com.zeny.desktop.core.facade.DamageRequest
import com.zeny.desktop.core.facade.LocalValidationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.text.Collator
import java.util.Locale

private const val MAX_DESCRIPTION = 500
private val PT_BR = Locale.forLanguageTag("pt-BR")

/**
 * O formulário "Registrar dano" da aba "Danos" (só com `housekeeping.occurrences.report`). [open] lê as opções: as
 * UHs pelo número, só com [readsRooms] (`rooms.status.read`), e as áreas ativas, por nome, só com [readsAreas]
 * (`rooms.registry.read`); UH e área se excluem. [submit] manda um registro por clique (desabilitado em voo; o
 * contrato não tem `Idempotency-Key`), com a descrição (obrigatória, até 500) aparada e o custo estimado (opcional,
 * de R$ 0,00 a R$ 99.999,99; vazio vai ausente), recusados no campo antes da rede. O dano criado vai a [onCreated] (a
 * lista o mostra na hora) e o formulário fecha; a recusa definitiva mostra a mensagem do catálogo; o resultado
 * desconhecido fecha o formulário (nada fica pronto para reenviar) e chama [onUnknownOutcome] (a aba avisa e relê).
 * Os textos ficam fora do `toString`. Corre no [scope] da aba.
 */
@Suppress("TooManyFunctions") // uma ação por controle do formulário, mais as leituras e o envio
class DamageRegisterForm internal constructor(
    private val source: OccurrencesSource,
    private val scope: CoroutineScope,
    private val readsRooms: Boolean,
    private val readsAreas: Boolean,
    private val onCreated: (DamageReport) -> Unit,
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

    /** O custo estimado digitado como a M4 (`1.234,56`). */
    var cost by mutableStateOf("")

    var sending by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    /** Os avisos do campo da descrição. */
    val warnings: List<String> = listOf(OccurrenceText.GUEST_DATA_WARNING)

    val canSubmit: Boolean
        get() = visible && !sending && !loading && (roomId != null || areaId != null)

    /** Abre o formulário vazio e lê as opções. */
    fun open() {
        if (closed || visible) return
        roomId = null
        areaId = null
        description = ""
        cost = ""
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

    /** Um registro por clique; o texto ou o custo fora do limite fica no campo, sem ir à rede. */
    fun submit() {
        if (closed || !canSubmit) return
        val text = description.trim()
        val typed = typedAmount(cost, BigDecimal.ZERO, null, OccurrenceText.COST_RANGE)
        error =
            when {
                text.isEmpty() -> OccurrenceText.NEEDS_DAMAGE_DESCRIPTION
                text.length > MAX_DESCRIPTION -> OccurrenceText.DESCRIPTION_TOO_LONG
                else -> typed.error
            }
        if (error == null) send(DamageRequest(roomId, areaId, text, typed.value))
    }

    internal fun close() {
        closed = true
        optionsJob?.cancel()
    }

    override fun toString(): String =
        "DamageRegisterForm(visible=$visible, roomId=$roomId, areaId=$areaId, sending=$sending, " +
            "error=${error != null})"

    /** O registro em voo desabilita o botão já no clique: um segundo clique não manda nada. */
    private fun send(input: DamageRequest) {
        sending = true
        scope.launch {
            try {
                val damage = source.registerDamage(input)
                currentCoroutineContext().ensureActive()
                visible = false
                onCreated(damage)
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
