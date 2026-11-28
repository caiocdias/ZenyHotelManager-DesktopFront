package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.DerivationInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.RatePlanDerivationDto
import com.zeny.desktop.sdk.model.RatePlanResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.math.BigDecimal

private const val FIELD_BASE = "basePlanId"
private const val FIELD_VALUE = "value"
private val PERCENT_FORMAT = Regex("""^[+-]?\d{1,3}(?:,\d{1,4})?$""")
private val AMOUNT_FORMAT = Regex("""^[+-]?(?:\d+|[1-9]\d{0,2}(?:\.\d{3})+)(?:,\d{1,2})?$""")
private val PERCENT_FLOOR = BigDecimal(-100)
private val AMOUNT_LIMIT = BigDecimal(1_000_000)

/** O tipo da derivação, como o contrato: percentual sobre o plano base ou valor fixo (por pessoa ou por UH). */
enum class DerivationType { PERCENT, AMOUNT }

/**
 * A conversão dos valores da derivação, digitados em pt-BR (vírgula decimal, sinal para desconto), para o decimal do
 * contrato com ponto. O `MoneyInput` do `design` não serve: ele fixa escala 2 e não cobre o percentual de até 4
 * casas. Valor fora do formato ou do limite devolve `null`, e quem chama recusa sem ir à rede.
 */
internal object DerivationNumbers {
    /** Percentual acima de -100, com até 4 casas. */
    fun percent(text: String): String? {
        val typed = text.trim()
        if (!PERCENT_FORMAT.matches(typed)) return null
        val decimal = plain(typed)
        return decimal.takeIf { BigDecimal(it) > PERCENT_FLOOR }
    }

    /** Valor de -1.000.000,00 a 1.000.000,00, com até 2 casas; o milhar com ponto não começa em zero (`0.500`). */
    fun amount(text: String): String? {
        val typed = text.trim()
        if (!AMOUNT_FORMAT.matches(typed)) return null
        val decimal = plain(typed)
        return decimal.takeIf { BigDecimal(it).abs() <= AMOUNT_LIMIT }
    }

    private fun plain(typed: String): String {
        val negative = typed.startsWith("-")
        val digits = typed.trimStart('+', '-').replace(".", "").replace(',', '.')
        return if (negative) "-$digits" else digits
    }
}

/**
 * A derivação do plano aberto na edição: o tipo, o plano base (nunca o próprio), o valor e, no valor fixo, por pessoa
 * ou por UH. Definir e retirar usam o `ETag` da versão lida do plano ([version]) e passam por [approve] (o
 * `ApprovalCoordinator`: `APPROVAL_REQUIRED` abre o diálogo e a repetição leva o mesmo `If-Match`; `null` é aprovação
 * cancelada, que não muda nada e mantém o formulário). A resposta vira a nova versão e é entregue a [onAdopted]. `412`
 * oferece [reload], que relê o plano; nada é regravado sozinho. Um envio por vez. Valor inválido é recusado antes da
 * rede, sem repetir o digitado. Escreve com `rates.prices.manage`.
 */
@Suppress("LongParameterList", "TooManyFunctions") // fonte, escopo, versão, bases, aprovação e adoção
class RatePlanDerivationState(
    private val source: RateRegistrySource,
    scope: CoroutineScope,
    permissions: Set<String>,
    version: RegistryVersion<RatePlanResponse>,
    private val bases: () -> List<RatePlanResponse>,
    private val approve: suspend (ApprovableAction<RatePlanResponse>) -> ApiResponse<RatePlanResponse>?,
    private val onAdopted: (RegistryVersion<RatePlanResponse>) -> Unit,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false

    /** Depois de uma releitura a versão daqui já não é a do formulário do plano: as escritas não a adotam mais. */
    private var detached = false

    /** Recebe a versão vinda de releitura (recarregar ou resposta sem `ETag`), que o formulário não adota. */
    var onReread: (RegistryVersion<RatePlanResponse>) -> Unit = {}

    val canManage = RATES_PRICES_MANAGE in permissions

    /** A versão do plano que a derivação usa: o `ETag` dela vai no `If-Match`. */
    var version by mutableStateOf(version)
        private set
    var type by mutableStateOf(DerivationType.PERCENT)
    var baseId by mutableStateOf("")
    var valueText by mutableStateOf("")
    var perPerson by mutableStateOf(true)
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** `412`: só "Recarregar". */
    var staleOffered by mutableStateOf(false)
        private set

    /** Está pedindo a confirmação de retirar a derivação. */
    var removeAsked by mutableStateOf(false)
        private set

    init {
        fill(version.value)
    }

    /** O plano já tem derivação (há o que retirar). */
    val hasDerivation: Boolean
        get() = derivationOf(version.value) != null

    /** Os planos ativos, menos o próprio, que podem ser a base; o base já gravado continua listado. */
    val baseChoices: List<RatePlanResponse>
        get() =
            bases().filter {
                it.id != version.value.id && (it.active || it.id == derivationOf(version.value)?.basePlanId)
            }

    private val canSend: Boolean get() = canManage && !closed && !busy && !staleOffered

    fun submit() {
        if (!canSend) return
        removeAsked = false
        val errors = mutableMapOf<String, String>()
        val input = checked(errors)
        fieldErrors = errors
        if (input == null) return
        val current = version
        send { source.setDerivation(current.value.id.toString(), current.etag, input) }
    }

    fun askRemove() {
        if (canSend && hasDerivation) removeAsked = true
    }

    fun cancelRemove() {
        removeAsked = false
    }

    fun confirmRemove() {
        if (!removeAsked) return
        removeAsked = false
        if (!canSend) return
        val current = version
        send { source.removeDerivation(current.value.id.toString(), current.etag) }
    }

    /** Relê o plano depois do `412` e descarta o que estava digitado. */
    fun reload() {
        if (closed || busy) return
        busy = true
        val id = version.value.id.toString()
        ownScope.launch {
            try {
                adopt(source.ratePlan(id), reread = true)
                message = null
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = e.asApiError().userMessage
            } finally {
                busy = false
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "RatePlanDerivationState(busy=$busy, stale=$staleOffered)"

    private fun send(action: () -> ApprovableAction<RatePlanResponse>) {
        busy = true
        message = null
        ownScope.launch {
            try {
                val response = approve(action())
                currentCoroutineContext().ensureActive()
                if (response != null) adoptResponse(response)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asApiError())
            } finally {
                busy = false
            }
        }
    }

    private suspend fun adoptResponse(response: ApiResponse<RatePlanResponse>) {
        val saved = response.value
        // Sem `ETag` na resposta não há versão para a próxima escrita: relê o plano.
        val sent = response.etag?.let { RegistryVersion(saved, it) }
        val next = sent ?: source.ratePlan(saved.id.toString())
        adopt(next, reread = sent == null || detached)
        message =
            if (derivationOf(next.value) == null) {
                RateRegistryText.DERIVATION_REMOVED
            } else {
                RateRegistryText.DERIVATION_SAVED
            }
    }

    private fun adopt(
        read: RegistryVersion<RatePlanResponse>,
        reread: Boolean = false,
    ) {
        version = read
        fill(read.value)
        fieldErrors = emptyMap()
        staleOffered = false
        if (reread) {
            detached = true
            onReread(read)
        } else {
            onAdopted(read)
        }
    }

    private fun fail(failure: ApiError) {
        when (val outcome = saveFailureOf(failure, setOf(FIELD_BASE, "percent", "amount"))) {
            is SaveFailure.Stale -> {
                staleOffered = true
                message = outcome.message
            }

            is SaveFailure.Refused -> {
                fieldErrors =
                    outcome.fieldErrors.mapKeys { if (it.key == FIELD_BASE) FIELD_BASE else FIELD_VALUE }
                message = outcome.message
            }
        }
    }

    private fun fill(plan: RatePlanResponse) {
        val derivation = derivationOf(plan)
        type = DerivationType.PERCENT
        baseId = derivation?.basePlanId?.toString().orEmpty()
        valueText = ""
        perPerson = true
        if (derivation == null) return
        if (derivation.type == RatePlanDerivationDto.Type.AMOUNT) {
            type = DerivationType.AMOUNT
            valueText = derivation.amount.asTyped()
            perPerson = derivation.perPerson.known() ?: true
        } else {
            valueText = derivation.percent.asTyped()
        }
    }

    private fun checked(errors: MutableMap<String, String>): DerivationInput? {
        if (baseId.isEmpty() || baseChoices.none { it.id.toString() == baseId }) {
            errors[FIELD_BASE] = RateRegistryText.DERIVATION_BASE_REQUIRED
        }
        val percent = type == DerivationType.PERCENT
        val parsed = if (percent) DerivationNumbers.percent(valueText) else DerivationNumbers.amount(valueText)
        if (parsed == null) {
            errors[FIELD_VALUE] = if (percent) RateRegistryText.INVALID_PERCENT else RateRegistryText.INVALID_AMOUNT
        }
        if (errors.isNotEmpty() || parsed == null) return null
        return if (percent) {
            DerivationInput.Percent(baseId, parsed)
        } else {
            DerivationInput.Amount(baseId, parsed, perPerson)
        }
    }
}

/** A derivação do plano, ou `null` se não tem (ausente ou `null` explícito). */
internal fun derivationOf(plan: RatePlanResponse): RatePlanDerivationDto? = plan.derivation.known()

/** O valor de um campo opcional do contrato, ou `null` se ausente ou `null` explícito. */
internal fun <T : Any> Option<T?>.known(): T? = (this as? Option.Some)?.value

private fun Option<String?>.asTyped(): String = known().orEmpty().replace('.', ',')
