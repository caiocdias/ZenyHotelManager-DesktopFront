package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.GuaranteePolicyInput
import com.zeny.desktop.core.facade.GuaranteeType
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.GuaranteePolicyResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import java.math.BigDecimal

private const val GUARANTEE_NAME = "name"
private const val GUARANTEE_TYPE = "type"
private const val GUARANTEE_PERCENT = "depositPercent"
private const val GUARANTEE_DUE_DAYS = "dueDaysBefore"
private const val DUE_DAYS_MAX = 365

/**
 * A aba "Garantia" da seção "Tarifas": nome, tipo (sem garantia, cartão ou depósito) e, no depósito, o percentual (0 a
 * 100) e os dias antes da chegada (0 a 365). Fora do depósito os dois campos vão `null` e o que sobrou digitado não é
 * validado. Um tipo lido fora do contrato fica em [type], aparece como "Outro (valor)" e a política não é regravada:
 * salvar é recusado antes da rede. O nome é único (`409 GUARANTEE_POLICY_NAME_ALREADY_IN_USE` marca `name`). Escreve
 * com `rates.plans.manage`.
 */
class GuaranteePoliciesState(
    private val source: RateCatalogSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<GuaranteePolicyResponse, GuaranteePolicyInput>(
        scope,
        permissions,
        RATES_PLANS_MANAGE,
        setOf(GUARANTEE_NAME, GUARANTEE_TYPE, GUARANTEE_PERCENT, GUARANTEE_DUE_DAYS),
        mapOf("GUARANTEE_POLICY_NAME_ALREADY_IN_USE" to GUARANTEE_NAME),
    ) {
    var name by mutableStateOf("")
    var depositPercent by mutableStateOf("")
    var dueDaysBefore by mutableStateOf("")

    /** O valor do contrato do tipo; um valor lido fora do contrato fica aqui, sem ser descartado. */
    var type by mutableStateOf(GuaranteeType.NONE.value)
        private set

    override val createdText = RateRegistryText.GUARANTEE_CREATED
    override val savedText = RateRegistryText.GUARANTEE_SAVED
    override val deactivatedText = RateRegistryText.GUARANTEE_DEACTIVATED
    override val reactivatedText = RateRegistryText.GUARANTEE_REACTIVATED

    /** O tipo lido fora do contrato, como "Outro (valor)", ou `null`. */
    val unknownTypeLabel: String?
        get() = type.takeIf { GuaranteeType.fromSerialOrNull(it) == null }?.let(RateRegistryText::other)

    init {
        reload()
    }

    /** Escolhe o tipo; um tipo lido fora do contrato trava a escolha: o valor não se troca nem se descarta. */
    fun chooseType(value: GuaranteeType) {
        if (unknownTypeLabel == null) type = value.value
    }

    override suspend fun fetchAll(): List<GuaranteePolicyResponse> =
        source.guaranteePolicies().sortedBy { it.name.lowercase() }

    override suspend fun fetchOne(id: String): RegistryVersion<GuaranteePolicyResponse> = source.guaranteePolicy(id)

    override suspend fun create(input: GuaranteePolicyInput): RegistryVersion<GuaranteePolicyResponse> =
        source.createGuaranteePolicy(input)

    override suspend fun update(
        id: String,
        input: GuaranteePolicyInput,
        etag: String,
    ): RegistryVersion<GuaranteePolicyResponse> = source.updateGuaranteePolicy(id, etag, input)

    override suspend fun setActive(
        item: GuaranteePolicyResponse,
        active: Boolean,
    ): GuaranteePolicyResponse =
        if (active) {
            source.reactivateGuaranteePolicy(item.id.toString())
        } else {
            source.deactivateGuaranteePolicy(item.id.toString())
        }

    override fun idOf(item: GuaranteePolicyResponse): String = item.id.toString()

    override fun isActive(item: GuaranteePolicyResponse): Boolean = item.active

    override fun nameOf(item: GuaranteePolicyResponse): String = item.name

    override fun fill(item: GuaranteePolicyResponse?) {
        name = item?.name.orEmpty()
        type = item?.type ?: GuaranteeType.NONE.value
        depositPercent = PolicyNumbers.showPercent(item?.depositPercent?.let { (it as? Option.Some)?.value })
        dueDaysBefore =
            item
                ?.dueDaysBefore
                ?.let { (it as? Option.Some)?.value }
                ?.toString()
                .orEmpty()
    }

    override fun checked(errors: MutableMap<String, String>): GuaranteePolicyInput? {
        val typedName = name.trim()
        if (typedName.isEmpty()) {
            errors[GUARANTEE_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > REGISTRY_NAME_MAX) {
            errors[GUARANTEE_NAME] = RoomRegistryText.NAME_TOO_LONG
        }
        val known = GuaranteeType.fromSerialOrNull(type)
        if (known == null) errors[GUARANTEE_TYPE] = RateRegistryText.UNKNOWN_POLICY_VALUE
        var percent: BigDecimal? = null
        var days: Int? = null
        if (known == GuaranteeType.DEPOSIT) {
            percent = PolicyNumbers.percent(depositPercent)
            if (percent == null) errors[GUARANTEE_PERCENT] = RateRegistryText.INVALID_DEPOSIT_PERCENT
            days = PolicyNumbers.whole(dueDaysBefore, DUE_DAYS_MAX)
            if (days == null) errors[GUARANTEE_DUE_DAYS] = RateRegistryText.INVALID_DUE_DAYS
        }
        if (errors.isNotEmpty() || known == null) return null
        return GuaranteePolicyInput(typedName, known, percent, days)
    }
}
