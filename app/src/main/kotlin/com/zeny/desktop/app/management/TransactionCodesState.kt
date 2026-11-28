package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RevenueGroup
import com.zeny.desktop.core.facade.TransactionCodeCreateInput
import com.zeny.desktop.core.facade.TransactionCodeKind
import com.zeny.desktop.core.facade.TransactionCodeUpdateInput
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import java.math.BigDecimal

private const val CODE_FIELD = "code"
private const val CODE_NAME = "name"
private const val CODE_RATE = "serviceChargeRate"
private const val CODE_FISCAL = "fiscalClassification"
private val CODE_FORMAT = Regex("""^[A-Za-z0-9_-]{1,20}$""")

/** O código de lançamento como o servidor o aceita e a tela o mostra: sem espaços e em maiúsculas. */
private fun upperCode(typed: String): String? = typed.trim().takeIf { CODE_FORMAT.matches(it) }?.uppercase()

/**
 * A aba "Códigos" da seção "Financeiro": código (até 20, letras, dígitos, `_` e `-`, em maiúsculas), nome, tipo, grupo
 * de receita, taxa de serviço e classificação fiscal. A taxa de serviço só vale em `CHARGE`; a taxa própria vazia vai
 * `null` (vale a do hotel) e, digitada, é de 0 a 100 com até 4 casas, recusada no campo antes da rede. O tipo e o grupo
 * de receita só se escolhem na criação; na alteração vão só código, nome, taxa e classificação (o
 * `serviceChargeApplies` lido volta se não foi tocado). O código é único (`409 TRANSACTION_CODE_ALREADY_IN_USE` marca
 * `code`). Escreve com `billing.codes.manage`.
 */
@Suppress("TooManyFunctions") // a base pede uma função por papel; o resto é o formulário
class TransactionCodesState(
    private val source: FinanceRegistrySource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<TransactionCodeResponse, TransactionCodeInput>(
        scope,
        permissions,
        BILLING_CODES_MANAGE,
        setOf(CODE_FIELD, CODE_NAME, CODE_RATE, CODE_FISCAL, "kind", "revenueGroup", "serviceChargeApplies"),
        mapOf("TRANSACTION_CODE_ALREADY_IN_USE" to CODE_FIELD),
    ) {
    var code by mutableStateOf("")
    var name by mutableStateOf("")
    var serviceChargeApplies by mutableStateOf(false)
    var serviceChargeRate by mutableStateOf("")
    var fiscalClassification by mutableStateOf("")

    /** O tipo escolhido na criação, ou o lido na alteração (que não o muda). */
    var kind by mutableStateOf(TransactionCodeKind.CHARGE)
        private set
    var revenueGroup by mutableStateOf(RevenueGroup.OTHER)
        private set

    /** O formulário é de um código existente: tipo e grupo de receita só se leem. */
    var editing by mutableStateOf(false)
        private set

    /** A taxa de serviço só vale em cobranças (`CHARGE`). */
    val canChooseServiceCharge: Boolean get() = kind == TransactionCodeKind.CHARGE

    override val createdText = FinanceText.CODE_CREATED
    override val savedText = FinanceText.CODE_SAVED
    override val deactivatedText = FinanceText.CODE_DEACTIVATED
    override val reactivatedText = FinanceText.CODE_REACTIVATED

    init {
        reload()
    }

    fun chooseKind(chosen: TransactionCodeKind) {
        if (editing) return
        kind = chosen
        if (chosen != TransactionCodeKind.CHARGE) {
            serviceChargeApplies = false
            serviceChargeRate = ""
        }
    }

    fun chooseRevenueGroup(chosen: RevenueGroup) {
        if (!editing) revenueGroup = chosen
    }

    override suspend fun fetchAll(): List<TransactionCodeResponse> = source.transactionCodes().sortedBy { it.code }

    override suspend fun fetchOne(id: String): RegistryVersion<TransactionCodeResponse> = source.transactionCode(id)

    override suspend fun create(input: TransactionCodeInput): RegistryVersion<TransactionCodeResponse> =
        source.createTransactionCode(input.toCreate())

    override suspend fun update(
        id: String,
        input: TransactionCodeInput,
        etag: String,
    ): RegistryVersion<TransactionCodeResponse> = source.updateTransactionCode(id, etag, input.toUpdate())

    override suspend fun setActive(
        item: TransactionCodeResponse,
        active: Boolean,
    ): TransactionCodeResponse =
        if (active) {
            source.reactivateTransactionCode(item.id.toString())
        } else {
            source.deactivateTransactionCode(item.id.toString())
        }

    override fun idOf(item: TransactionCodeResponse): String = item.id.toString()

    override fun isActive(item: TransactionCodeResponse): Boolean = item.active

    override fun nameOf(item: TransactionCodeResponse): String = "${item.code} · ${item.name}"

    override fun fill(item: TransactionCodeResponse?) {
        editing = item != null
        code = item?.code.orEmpty()
        name = item?.name.orEmpty()
        kind = item?.let { TransactionCodeKind.fromSerialOrNull(it.kind.value) } ?: TransactionCodeKind.CHARGE
        revenueGroup = item?.let { RevenueGroup.fromSerialOrNull(it.revenueGroup.value) } ?: RevenueGroup.OTHER
        serviceChargeApplies = item?.serviceChargeApplies ?: false
        serviceChargeRate = PolicyNumbers.showPercent(item?.serviceChargeRate?.let { (it as? Option.Some)?.value })
        fiscalClassification = item?.fiscalClassification?.let { (it as? Option.Some)?.value }.orEmpty()
    }

    override fun checked(errors: MutableMap<String, String>): TransactionCodeInput? {
        val typedCode = upperCode(code)
        if (typedCode == null) errors[CODE_FIELD] = FinanceText.CODE_INVALID
        val typedName = name.trim()
        if (typedName.isEmpty()) {
            errors[CODE_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > REGISTRY_NAME_MAX) {
            errors[CODE_NAME] = RoomRegistryText.NAME_TOO_LONG
        }
        val applies = serviceChargeApplies && canChooseServiceCharge
        val rate = if (applies) ownRate(errors) else null
        val fiscal = fiscalClassification.trim().takeIf { it.isNotEmpty() }
        if (fiscal != null && fiscal.length > FinanceText.FISCAL_MAX) {
            errors[CODE_FISCAL] = FinanceText.FISCAL_CLASSIFICATION_TOO_LONG
        }
        if (errors.isNotEmpty() || typedCode == null) return null
        return TransactionCodeInput(typedCode, typedName, kind, revenueGroup, applies, rate, fiscal)
    }

    /** A taxa própria digitada; vazia é `null` (vale a do hotel), fora do formato ou de 0 a 100, o erro no campo. */
    private fun ownRate(errors: MutableMap<String, String>): BigDecimal? {
        if (serviceChargeRate.isBlank()) return null
        val parsed = PolicyNumbers.percent(serviceChargeRate)
        if (parsed == null) errors[CODE_RATE] = FinanceText.SERVICE_CHARGE_RATE_INVALID
        return parsed
    }
}

/** O que o formulário do código entrega: a criação usa todos os campos, a alteração só os editáveis. */
data class TransactionCodeInput(
    val code: String,
    val name: String,
    val kind: TransactionCodeKind,
    val revenueGroup: RevenueGroup,
    val serviceChargeApplies: Boolean,
    val serviceChargeRate: BigDecimal?,
    val fiscalClassification: String?,
) {
    fun toCreate() =
        TransactionCodeCreateInput(
            code,
            name,
            kind,
            revenueGroup,
            serviceChargeApplies,
            serviceChargeRate,
            fiscalClassification,
        )

    fun toUpdate() =
        TransactionCodeUpdateInput(code, name, serviceChargeApplies, serviceChargeRate, fiscalClassification)
}
