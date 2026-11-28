package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.RatesApi
import com.zeny.desktop.sdk.model.CancellationPolicyRequest
import com.zeny.desktop.sdk.model.CancellationPolicyResponse
import com.zeny.desktop.sdk.model.GuaranteePolicyRequest
import com.zeny.desktop.sdk.model.GuaranteePolicyResponse
import com.zeny.desktop.sdk.model.PackageRequest
import com.zeny.desktop.sdk.model.PackageResponse
import de.quati.kotlin.util.Option
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.uuid.Uuid

private const val PRICE_SCALE = 2

/** O tipo de multa que o request de política de cancelamento aceita. */
typealias CancellationPenaltyType = CancellationPolicyRequest.PenaltyType

/** O tipo de garantia que o request de política de garantia aceita. */
typealias GuaranteeType = GuaranteePolicyRequest.Type

/**
 * A política de cancelamento que a tela envia. Só o campo do [penaltyType] escolhido vale: [penaltyPercent] (de 0 a
 * 100) em `PERCENT_OF_STAY`, [penaltyNights] em `NIGHTS` e [penaltyAmount] em `FIXED_AMOUNT`; os outros vão `null`.
 */
data class CancellationPolicyInput(
    val name: String,
    val deadlineHours: Int,
    val penaltyType: CancellationPenaltyType,
    val penaltyPercent: BigDecimal?,
    val penaltyNights: Int?,
    val penaltyAmount: BigDecimal?,
)

/** A política de garantia que a tela envia; [depositPercent] e [dueDaysBefore] só valem em `DEPOSIT`. */
data class GuaranteePolicyInput(
    val name: String,
    val type: GuaranteeType,
    val depositPercent: BigDecimal?,
    val dueDaysBefore: Int?,
)

/** Como o pacote é cobrado (por diária, por estadia ou por pessoa por diária). */
typealias PackagePricing = PackageRequest.Pricing

/** Quando o pacote é lançado na conta (todo dia ou na chegada). */
typealias PackagePostingRhythm = PackageRequest.PostingRhythm

/**
 * O pacote que a tela envia. O [price] vai com 2 casas (mais que isso é recusado antes da rede) e o
 * [includedInRate] sempre explícito (ADR 0014).
 */
data class PackageInput(
    val code: String,
    val name: String,
    val price: BigDecimal,
    val pricing: PackagePricing,
    val postingRhythm: PackagePostingRhythm,
    val includedInRate: Boolean,
    val transactionCodeId: String,
)

/**
 * As políticas de cancelamento e de garantia e os pacotes (as listas ficam na [RateRegistryFacade]). Leitura, criação
 * e alteração devolvem o valor com o `ETag` (sem ele, `IncompatibleResponse`); a alteração manda o `If-Match`. Todo
 * campo do request vai explícito: o que não é do tipo escolhido vai `null` (ADR 0014 e ADR 0016). Um `id` que não é
 * UUID lança `IllegalArgumentException` antes de ir à rede; nenhum `POST` leva `Idempotency-Key`.
 */
@Suppress("TooManyFunctions") // cinco operações por cadastro
class RateCatalogFacade internal constructor(
    private val rates: RatesApi,
    private val executor: ApiExecutor,
) {
    suspend fun cancellationPolicy(id: String): RegistryVersion<CancellationPolicyResponse> {
        val policyId = uuidOf(id)
        return versionOf(executor.execute { rates.getCancellationPolicy(policyId, it.headers) })
    }

    suspend fun createCancellationPolicy(input: CancellationPolicyInput): RegistryVersion<CancellationPolicyResponse> {
        val request = requestOf(input)
        return versionOf(executor.execute { rates.createCancellationPolicy(request, it.headers) })
    }

    suspend fun updateCancellationPolicy(
        id: String,
        etag: String,
        input: CancellationPolicyInput,
    ): RegistryVersion<CancellationPolicyResponse> {
        val policyId = uuidOf(id)
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { rates.updateCancellationPolicy(policyId, etag, request, it.headers) })
    }

    suspend fun deactivateCancellationPolicy(id: String): CancellationPolicyResponse {
        val policyId = uuidOf(id)
        return executor.execute { rates.deactivateCancellationPolicy(policyId, it.headers) }.value
    }

    suspend fun reactivateCancellationPolicy(id: String): CancellationPolicyResponse {
        val policyId = uuidOf(id)
        return executor.execute { rates.reactivateCancellationPolicy(policyId, it.headers) }.value
    }

    suspend fun guaranteePolicy(id: String): RegistryVersion<GuaranteePolicyResponse> {
        val policyId = uuidOf(id)
        return versionOf(executor.execute { rates.getGuaranteePolicy(policyId, it.headers) })
    }

    suspend fun createGuaranteePolicy(input: GuaranteePolicyInput): RegistryVersion<GuaranteePolicyResponse> {
        val request = requestOf(input)
        return versionOf(executor.execute { rates.createGuaranteePolicy(request, it.headers) })
    }

    suspend fun updateGuaranteePolicy(
        id: String,
        etag: String,
        input: GuaranteePolicyInput,
    ): RegistryVersion<GuaranteePolicyResponse> {
        val policyId = uuidOf(id)
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { rates.updateGuaranteePolicy(policyId, etag, request, it.headers) })
    }

    suspend fun deactivateGuaranteePolicy(id: String): GuaranteePolicyResponse {
        val policyId = uuidOf(id)
        return executor.execute { rates.deactivateGuaranteePolicy(policyId, it.headers) }.value
    }

    suspend fun reactivateGuaranteePolicy(id: String): GuaranteePolicyResponse {
        val policyId = uuidOf(id)
        return executor.execute { rates.reactivateGuaranteePolicy(policyId, it.headers) }.value
    }

    @Suppress("FunctionNaming") // o nome do contrato da tarefa; `package` é palavra reservada
    suspend fun `package`(id: String): RegistryVersion<PackageResponse> {
        val packageId = uuidOf(id)
        return versionOf(executor.execute { rates.getPackage(packageId, it.headers) })
    }

    suspend fun createPackage(input: PackageInput): RegistryVersion<PackageResponse> {
        val request = requestOf(input)
        return versionOf(executor.execute { rates.createPackage(request, it.headers) })
    }

    suspend fun updatePackage(
        id: String,
        etag: String,
        input: PackageInput,
    ): RegistryVersion<PackageResponse> {
        val packageId = uuidOf(id)
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { rates.updatePackage(packageId, etag, request, it.headers) })
    }

    suspend fun deactivatePackage(id: String): PackageResponse {
        val packageId = uuidOf(id)
        return executor.execute { rates.deactivatePackage(packageId, it.headers) }.value
    }

    suspend fun reactivatePackage(id: String): PackageResponse {
        val packageId = uuidOf(id)
        return executor.execute { rates.reactivatePackage(packageId, it.headers) }.value
    }

    /** O preço vai com 2 casas; o que tem mais ou é negativo não vai à rede. */
    private fun requestOf(input: PackageInput): PackageRequest {
        val price =
            runCatching { input.price.setScale(PRICE_SCALE, RoundingMode.UNNECESSARY) }
                .getOrNull()
                ?.takeIf { it.signum() >= 0 }
                ?: throw LocalValidationException("preço inválido")
        return PackageRequest(
            code = input.code,
            includedInRate = Option.Some(input.includedInRate),
            name = input.name,
            postingRhythm = input.postingRhythm,
            price = price.toPlainString(),
            pricing = input.pricing,
            transactionCodeId = uuidOf(input.transactionCodeId),
        )
    }

    /** Só o valor do tipo escolhido segue; sem ele, o pedido não vai à rede. */
    private fun requestOf(input: CancellationPolicyInput): CancellationPolicyRequest {
        val percent = input.penaltyPercent.takeIf { input.penaltyType == CancellationPenaltyType.PERCENT_OF_STAY }
        val nights = input.penaltyNights.takeIf { input.penaltyType == CancellationPenaltyType.NIGHTS }
        val amount = input.penaltyAmount.takeIf { input.penaltyType == CancellationPenaltyType.FIXED_AMOUNT }
        val chosen =
            when (input.penaltyType) {
                CancellationPenaltyType.PERCENT_OF_STAY -> percent
                CancellationPenaltyType.NIGHTS -> nights
                CancellationPenaltyType.FIXED_AMOUNT -> amount
            }
        if (chosen == null) throw LocalValidationException("valor da multa ausente")
        return CancellationPolicyRequest(
            deadlineHours = input.deadlineHours,
            name = input.name,
            penaltyAmount = Option.Some(amount?.toPlainString()),
            penaltyNights = Option.Some(nights),
            penaltyPercent = Option.Some(percent?.toPlainString()),
            penaltyType = input.penaltyType,
        )
    }

    /** `DEPOSIT` leva o percentual e os dias; os outros tipos vão com os dois `null`. */
    private fun requestOf(input: GuaranteePolicyInput): GuaranteePolicyRequest {
        val deposit = input.type == GuaranteeType.DEPOSIT
        if (deposit && (input.depositPercent == null || input.dueDaysBefore == null)) {
            throw LocalValidationException("dados do depósito ausentes")
        }
        return GuaranteePolicyRequest(
            depositPercent = Option.Some(input.depositPercent.takeIf { deposit }?.toPlainString()),
            dueDaysBefore = Option.Some(input.dueDaysBefore.takeIf { deposit }),
            name = input.name,
            type = input.type,
        )
    }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")

    private fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T> {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return RegistryVersion(response.value, etag)
    }
}
