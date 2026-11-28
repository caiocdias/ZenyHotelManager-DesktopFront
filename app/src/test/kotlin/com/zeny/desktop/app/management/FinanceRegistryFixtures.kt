package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.CashPointInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.TransactionCodeCreateInput
import com.zeny.desktop.core.facade.TransactionCodeUpdateInput
import com.zeny.desktop.sdk.model.CashPointResponse
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlin.uuid.Uuid

internal const val CASH_POINT_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8ba101"
internal const val CASH_POINT_OLD = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8ba102"
internal const val CASH_POINT_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8ba103"
internal const val CODE_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8ba201"
internal const val CODE_OLD = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8ba202"
internal const val CODE_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8ba203"
internal const val CODE_TAX = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8ba204"
private const val STAMP = "2026-11-12T10:00:00Z"

internal fun cashPointResponse(
    id: String = CASH_POINT_1,
    name: String = "Recepção",
    blindClose: Boolean = true,
    active: Boolean = true,
) = CashPointResponse(
    active = active,
    blindClose = blindClose,
    createdAt = STAMP,
    id = Uuid.parse(id),
    name = name,
    updatedAt = STAMP,
)

@Suppress("LongParameterList") // o código lido, campo a campo
internal fun transactionCodeResponse(
    id: String = CODE_1,
    code: String = "FRIGO",
    name: String = "Frigobar",
    kind: TransactionCodeResponse.Kind = TransactionCodeResponse.Kind.CHARGE,
    group: TransactionCodeResponse.RevenueGroup = TransactionCodeResponse.RevenueGroup.FOOD_BEVERAGE,
    serviceChargeApplies: Boolean = true,
    serviceChargeRate: String? = null,
    fiscalClassification: String? = null,
    active: Boolean = true,
) = TransactionCodeResponse(
    active = active,
    code = code,
    createdAt = STAMP,
    fiscalClassification = Option.Some(fiscalClassification),
    id = Uuid.parse(id),
    kind = kind,
    name = name,
    passThrough = false,
    revenueGroup = group,
    serviceChargeApplies = serviceChargeApplies,
    serviceChargeRate = Option.Some(serviceChargeRate),
    updatedAt = STAMP,
)

/** Servidor de mentira do Financeiro: a lista é o estado; cada chamada de escrita é registrada. */
@Suppress("TooManyFunctions") // falso da porta, que espelha as operações dela
internal class FakeFinanceRegistrySource : FinanceRegistrySource {
    val cashPoints =
        mutableListOf(
            cashPointResponse(),
            cashPointResponse(CASH_POINT_OLD, "Bar antigo", blindClose = false, active = false),
        )
    val codes =
        mutableListOf(
            transactionCodeResponse(),
            transactionCodeResponse(CODE_OLD, "ANTIGO", "Antigo", active = false),
        )
    var cashPointReads = 0
    var codeReads = 0
    val activeOnlyCalls = mutableListOf<Boolean>()
    val cashPointOneReads = mutableListOf<String>()
    val codeOneReads = mutableListOf<String>()
    val cashPointCreates = mutableListOf<CashPointInput>()
    val cashPointUpdates = mutableListOf<Triple<String, String, CashPointInput>>()
    val codeCreates = mutableListOf<TransactionCodeCreateInput>()
    val codeUpdates = mutableListOf<Triple<String, String, TransactionCodeUpdateInput>>()
    val toggles = mutableListOf<String>()

    /** Com valor, a criação de ponto de caixa espera por ele. */
    var gate: CompletableDeferred<Unit>? = null
    var failWith: Exception? = null

    override suspend fun cashPoints(): List<CashPointResponse> {
        cashPointReads++
        return cashPoints.toList()
    }

    override suspend fun cashPoint(id: String): RegistryVersion<CashPointResponse> {
        cashPointOneReads += id
        return RegistryVersion(cashPoints.first { it.id.toString() == id }, "\"cp${cashPointOneReads.size}\"")
    }

    override suspend fun createCashPoint(input: CashPointInput): RegistryVersion<CashPointResponse> {
        cashPointCreates += input
        gate?.await()
        failWith?.let { throw it }
        val created = cashPointResponse(CASH_POINT_NEW, input.name, input.blindClose)
        cashPoints += created
        return RegistryVersion(created, "\"cpc1\"")
    }

    override suspend fun updateCashPoint(
        id: String,
        etag: String,
        input: CashPointInput,
    ): RegistryVersion<CashPointResponse> {
        cashPointUpdates += Triple(id, etag, input)
        failWith?.let { throw it }
        val saved = cashPointResponse(id, input.name, input.blindClose)
        cashPoints.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"cpu${cashPointUpdates.size}\"")
    }

    override suspend fun deactivateCashPoint(id: String): CashPointResponse = toggleCashPoint(id, false)

    override suspend fun reactivateCashPoint(id: String): CashPointResponse = toggleCashPoint(id, true)

    private fun toggleCashPoint(
        id: String,
        active: Boolean,
    ): CashPointResponse {
        toggles += "${if (active) "reactivate" else "deactivate"}:$id"
        failWith?.let { throw it }
        val old = cashPoints.first { it.id.toString() == id }
        return old.copy(active = active).also { new -> cashPoints.replaceAll { if (it === old) new else it } }
    }

    override suspend fun transactionCodes(activeOnly: Boolean): List<TransactionCodeResponse> {
        codeReads++
        activeOnlyCalls += activeOnly
        return codes.filter { !activeOnly || it.active }
    }

    override suspend fun transactionCode(id: String): RegistryVersion<TransactionCodeResponse> {
        codeOneReads += id
        return RegistryVersion(codes.first { it.id.toString() == id }, "\"tc${codeOneReads.size}\"")
    }

    override suspend fun createTransactionCode(
        input: TransactionCodeCreateInput,
    ): RegistryVersion<TransactionCodeResponse> {
        codeCreates += input
        gate?.await()
        failWith?.let { throw it }
        val created =
            transactionCodeResponse(
                CODE_NEW,
                input.code,
                input.name,
                TransactionCodeResponse.Kind.fromSerial(input.kind.value),
                TransactionCodeResponse.RevenueGroup.fromSerial(input.revenueGroup.value),
                input.serviceChargeApplies,
                input.serviceChargeRate?.toPlainString(),
                input.fiscalClassification,
            )
        codes += created
        return RegistryVersion(created, "\"tcc1\"")
    }

    override suspend fun updateTransactionCode(
        id: String,
        etag: String,
        input: TransactionCodeUpdateInput,
    ): RegistryVersion<TransactionCodeResponse> {
        codeUpdates += Triple(id, etag, input)
        failWith?.let { throw it }
        val old = codes.first { it.id.toString() == id }
        val saved =
            old.copy(
                code = input.code,
                name = input.name,
                serviceChargeApplies = input.serviceChargeApplies,
                serviceChargeRate = Option.Some(input.serviceChargeRate?.toPlainString()),
                fiscalClassification = Option.Some(input.fiscalClassification),
            )
        codes.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"tcu${codeUpdates.size}\"")
    }

    override suspend fun deactivateTransactionCode(id: String): TransactionCodeResponse = toggleCode(id, false)

    override suspend fun reactivateTransactionCode(id: String): TransactionCodeResponse = toggleCode(id, true)

    private fun toggleCode(
        id: String,
        active: Boolean,
    ): TransactionCodeResponse {
        toggles += "${if (active) "reactivate" else "deactivate"}:$id"
        failWith?.let { throw it }
        val old = codes.first { it.id.toString() == id }
        return old.copy(active = active).also { new -> codes.replaceAll { if (it === old) new else it } }
    }
}
