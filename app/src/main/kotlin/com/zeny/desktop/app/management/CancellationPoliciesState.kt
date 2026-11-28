package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.CancellationPenaltyType
import com.zeny.desktop.core.facade.CancellationPolicyInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.CancellationPolicyResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import java.math.BigDecimal
import java.math.RoundingMode

private const val POLICY_NAME = "name"
private const val POLICY_DEADLINE = "deadlineHours"
private const val POLICY_PENALTY_TYPE = "penaltyType"
private const val POLICY_PERCENT = "penaltyPercent"
private const val POLICY_NIGHTS = "penaltyNights"
private const val POLICY_AMOUNT = "penaltyAmount"
private const val DEADLINE_MAX = 8760
private const val NIGHTS_MAX = 365
private const val AMOUNT_SCALE = 2
private val PERCENT_FORMAT = Regex("""^\d{1,3}(?:,\d{1,4})?$""")
private val INTEGER_FORMAT = Regex("""^\d{1,5}$""")
private val AMOUNT_FORMAT = Regex("""^(?:\d{1,7}|\d{1,3}(?:\.\d{3})+)(?:,\d{1,2})?$""")
private val PERCENT_MAX = BigDecimal(100)
private val AMOUNT_MAX = BigDecimal("1000000.00")

/** A entrada numérica em pt-BR das políticas: devolve `null` fora do formato ou do limite, sem repetir o digitado. */
internal object PolicyNumbers {
    /** Percentual de 0 a 100, com até 4 casas (vírgula decimal). */
    fun percent(text: String): BigDecimal? {
        val typed = text.trim()
        if (!PERCENT_FORMAT.matches(typed)) return null
        return BigDecimal(typed.replace(',', '.')).takeIf { it <= PERCENT_MAX }
    }

    /** Inteiro de 0 a [max]. */
    fun whole(
        text: String,
        max: Int,
    ): Int? {
        val typed = text.trim()
        if (!INTEGER_FORMAT.matches(typed)) return null
        return typed.toInt().takeIf { it <= max }
    }

    /** Valor de 0,00 a 1.000.000,00, com até 2 casas, em escala 2. */
    fun amount(text: String): BigDecimal? {
        val typed = text.trim()
        if (!AMOUNT_FORMAT.matches(typed)) return null
        val digits = typed.replace(".", "").replace(',', '.')
        val value = BigDecimal(digits).setScale(AMOUNT_SCALE, RoundingMode.UNNECESSARY)
        return value.takeIf { it <= AMOUNT_MAX }
    }

    /** O percentual do contrato como o formulário o mostra (vírgula, sem zeros à direita). */
    fun showPercent(value: String?): String =
        value
            ?.toBigDecimalOrNull()
            ?.stripTrailingZeros()
            ?.toPlainString()
            ?.replace('.', ',')
            .orEmpty()

    /** O valor do contrato como o formulário o mostra (vírgula, 2 casas). */
    fun showAmount(value: String?): String =
        value
            ?.toBigDecimalOrNull()
            ?.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP)
            ?.toPlainString()
            ?.replace('.', ',')
            .orEmpty()
}

/**
 * A aba "Cancelamento" da seção "Tarifas": nome, prazo em horas (0 a 8760) e a multa. O tipo de multa escolhe o único
 * campo que vale (percentual da estadia de 0 a 100, diárias de 0 a 365 ou valor fixo); o que sobrou digitado nos
 * outros campos não é enviado nem validado. Número fora do formato ou do limite é recusado antes da rede, no campo, sem
 * repetir o digitado. O nome é único (`409 CANCELLATION_POLICY_NAME_ALREADY_IN_USE` marca `name`). Escreve com
 * `rates.plans.manage`.
 */
class CancellationPoliciesState(
    private val source: RateCatalogSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<CancellationPolicyResponse, CancellationPolicyInput>(
        scope,
        permissions,
        RATES_PLANS_MANAGE,
        setOf(POLICY_NAME, POLICY_DEADLINE, POLICY_PENALTY_TYPE, POLICY_PERCENT, POLICY_NIGHTS, POLICY_AMOUNT),
        mapOf("CANCELLATION_POLICY_NAME_ALREADY_IN_USE" to POLICY_NAME),
    ) {
    var name by mutableStateOf("")
    var deadlineHours by mutableStateOf("")
    var penaltyPercent by mutableStateOf("")
    var penaltyNights by mutableStateOf("")
    var penaltyAmount by mutableStateOf("")

    /** O tipo de multa escolhido: só o campo dele vai no envio. */
    var penaltyType by mutableStateOf(CancellationPenaltyType.NIGHTS)
        private set

    override val createdText = RateRegistryText.CANCELLATION_CREATED
    override val savedText = RateRegistryText.CANCELLATION_SAVED
    override val deactivatedText = RateRegistryText.CANCELLATION_DEACTIVATED
    override val reactivatedText = RateRegistryText.CANCELLATION_REACTIVATED

    init {
        reload()
    }

    fun choosePenaltyType(type: CancellationPenaltyType) {
        penaltyType = type
    }

    override suspend fun fetchAll(): List<CancellationPolicyResponse> =
        source.cancellationPolicies().sortedBy { it.name.lowercase() }

    override suspend fun fetchOne(id: String): RegistryVersion<CancellationPolicyResponse> =
        source.cancellationPolicy(id)

    override suspend fun create(input: CancellationPolicyInput): RegistryVersion<CancellationPolicyResponse> =
        source.createCancellationPolicy(input)

    override suspend fun update(
        id: String,
        input: CancellationPolicyInput,
        etag: String,
    ): RegistryVersion<CancellationPolicyResponse> = source.updateCancellationPolicy(id, etag, input)

    override suspend fun setActive(
        item: CancellationPolicyResponse,
        active: Boolean,
    ): CancellationPolicyResponse =
        if (active) {
            source.reactivateCancellationPolicy(item.id.toString())
        } else {
            source.deactivateCancellationPolicy(item.id.toString())
        }

    override fun idOf(item: CancellationPolicyResponse): String = item.id.toString()

    override fun isActive(item: CancellationPolicyResponse): Boolean = item.active

    override fun nameOf(item: CancellationPolicyResponse): String = item.name

    override fun fill(item: CancellationPolicyResponse?) {
        name = item?.name.orEmpty()
        deadlineHours = item?.deadlineHours?.toString().orEmpty()
        penaltyType =
            item?.let { CancellationPenaltyType.fromSerialOrNull(it.penaltyType.value) }
                ?: CancellationPenaltyType.NIGHTS
        penaltyPercent = PolicyNumbers.showPercent(item?.penaltyPercent?.let { (it as? Option.Some)?.value })
        penaltyNights =
            item
                ?.penaltyNights
                ?.let { (it as? Option.Some)?.value }
                ?.toString()
                .orEmpty()
        penaltyAmount = PolicyNumbers.showAmount(item?.penaltyAmount?.let { (it as? Option.Some)?.value })
    }

    override fun checked(errors: MutableMap<String, String>): CancellationPolicyInput? {
        val typedName = name.trim()
        if (typedName.isEmpty()) {
            errors[POLICY_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > REGISTRY_NAME_MAX) {
            errors[POLICY_NAME] = RoomRegistryText.NAME_TOO_LONG
        }
        val hours = PolicyNumbers.whole(deadlineHours, DEADLINE_MAX)
        if (hours == null) errors[POLICY_DEADLINE] = RateRegistryText.INVALID_DEADLINE_HOURS
        var percent: BigDecimal? = null
        var nights: Int? = null
        var amount: BigDecimal? = null
        when (penaltyType) {
            CancellationPenaltyType.PERCENT_OF_STAY -> {
                percent = PolicyNumbers.percent(penaltyPercent)
                if (percent == null) errors[POLICY_PERCENT] = RateRegistryText.INVALID_PENALTY_PERCENT
            }

            CancellationPenaltyType.NIGHTS -> {
                nights = PolicyNumbers.whole(penaltyNights, NIGHTS_MAX)
                if (nights == null) errors[POLICY_NIGHTS] = RateRegistryText.INVALID_PENALTY_NIGHTS
            }

            CancellationPenaltyType.FIXED_AMOUNT -> {
                amount = PolicyNumbers.amount(penaltyAmount)
                if (amount == null) errors[POLICY_AMOUNT] = RateRegistryText.INVALID_PENALTY_AMOUNT
            }
        }
        if (errors.isNotEmpty() || hours == null) return null
        return CancellationPolicyInput(typedName, hours, penaltyType, percent, nights, amount)
    }
}
