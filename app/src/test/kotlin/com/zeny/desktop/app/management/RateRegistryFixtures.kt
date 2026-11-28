package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.CancellationPolicyInput
import com.zeny.desktop.core.facade.DerivationInput
import com.zeny.desktop.core.facade.GuaranteePolicyInput
import com.zeny.desktop.core.facade.PackageInput
import com.zeny.desktop.core.facade.RatePlanInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.SeasonInput
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.CancellationPolicyResponse
import com.zeny.desktop.sdk.model.GuaranteePolicyResponse
import com.zeny.desktop.sdk.model.PackageResponse
import com.zeny.desktop.sdk.model.RatePlanDerivationDto
import com.zeny.desktop.sdk.model.RatePlanResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import com.zeny.desktop.sdk.model.SeasonResponse
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlin.uuid.Uuid

internal const val SEASON_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
internal const val SEASON_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b02"
internal const val SEASON_3 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b03"
internal const val PLAN_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
internal const val PLAN_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
internal const val PLAN_3 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c03"
internal const val TYPE_A = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
internal const val TYPE_B = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"
internal const val TYPE_OLD = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d03"
internal const val CANCEL_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
internal const val CANCEL_OLD = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e02"
internal const val CANCEL_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e03"
internal const val GUARANTEE_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
internal const val GUARANTEE_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f03"
internal const val PACKAGE_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
internal const val PACKAGE_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a03"
internal const val PACKAGE_OLD = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a02"
private const val STAMP = "2026-11-12T10:00:00Z"

internal fun seasonResponse(
    id: String = SEASON_1,
    name: String = "Alta temporada",
    startsOn: String = "2026-12-01",
    endsOn: String = "2027-01-31",
    active: Boolean = true,
) = SeasonResponse(
    active = active,
    createdAt = STAMP,
    endsOn = endsOn,
    id = Uuid.parse(id),
    name = name,
    startsOn = startsOn,
    updatedAt = STAMP,
)

@Suppress("LongParameterList") // o plano lido, campo a campo
internal fun ratePlanResponse(
    id: String = PLAN_1,
    code: String = "BAR",
    name: String = "Tarifa balcão",
    active: Boolean = true,
    category: RatePlanResponse.Category = RatePlanResponse.Category.NORMAL,
    channels: List<String> = listOf("DIRECT"),
    mealPlan: String = "BREAKFAST",
    description: String? = "Plano base",
    roomTypeIds: List<String> = listOf(TYPE_A),
    cancellationPolicyId: String = CANCEL_1,
    guaranteePolicyId: String = GUARANTEE_1,
    packageIds: List<String> = listOf(PACKAGE_1),
    derivation: RatePlanDerivationDto? = null,
) = RatePlanResponse(
    active = active,
    cancellationPolicyId = Uuid.parse(cancellationPolicyId),
    category = category,
    channels = channels,
    code = code,
    createdAt = STAMP,
    derivation = if (derivation == null) Option.Undefined else Option.Some(derivation),
    description = Option.Some(description),
    guaranteePolicyId = Uuid.parse(guaranteePolicyId),
    id = Uuid.parse(id),
    mealPlan = mealPlan,
    name = name,
    packageIds = packageIds.map(Uuid::parse),
    roomTypeIds = roomTypeIds.map(Uuid::parse),
    updatedAt = STAMP,
)

internal fun roomTypeResponse(
    id: String,
    name: String,
    active: Boolean = true,
) = RoomTypeResponse(
    active = active,
    code = name.take(3).uppercase(),
    createdAt = STAMP,
    displayOrder = 0,
    featureIds = emptyList(),
    id = Uuid.parse(id),
    maxAdults = 2,
    maxChildren = 0,
    name = name,
    standardAdults = 2,
    standardChildren = 0,
    updatedAt = STAMP,
)

@Suppress("LongParameterList") // a política lida, campo a campo
internal fun cancellationPolicyResponse(
    id: String,
    name: String,
    active: Boolean = true,
    deadlineHours: Int = 48,
    penaltyType: CancellationPolicyResponse.PenaltyType = CancellationPolicyResponse.PenaltyType.NIGHTS,
    penaltyPercent: String? = null,
    penaltyNights: Int? = null,
    penaltyAmount: String? = null,
) = CancellationPolicyResponse(
    active = active,
    createdAt = STAMP,
    deadlineHours = deadlineHours,
    id = Uuid.parse(id),
    name = name,
    penaltyAmount = Option.Some(penaltyAmount),
    penaltyNights = Option.Some(penaltyNights),
    penaltyPercent = Option.Some(penaltyPercent),
    penaltyType = penaltyType,
    updatedAt = STAMP,
)

@Suppress("LongParameterList") // a política lida, campo a campo
internal fun guaranteePolicyResponse(
    id: String,
    name: String,
    active: Boolean = true,
    type: String = "NONE",
    depositPercent: String? = null,
    dueDaysBefore: Int? = null,
) = GuaranteePolicyResponse(
    active = active,
    createdAt = STAMP,
    depositPercent = Option.Some(depositPercent),
    dueDaysBefore = Option.Some(dueDaysBefore),
    id = Uuid.parse(id),
    name = name,
    type = type,
    updatedAt = STAMP,
)

@Suppress("LongParameterList") // o pacote lido, campo a campo
internal fun packageResponse(
    id: String,
    name: String,
    active: Boolean = true,
    code: String = name.take(3).uppercase(),
    price: String = "0.00",
    pricing: PackageResponse.Pricing = PackageResponse.Pricing.PER_NIGHT,
    postingRhythm: PackageResponse.PostingRhythm = PackageResponse.PostingRhythm.DAILY,
    includedInRate: Boolean = true,
    transactionCodeId: String = CODE_1,
) = PackageResponse(
    active = active,
    code = code,
    createdAt = STAMP,
    id = Uuid.parse(id),
    includedInRate = includedInRate,
    name = name,
    postingRhythm = postingRhythm,
    price = price,
    pricing = pricing,
    transactionCodeId = Uuid.parse(transactionCodeId),
    updatedAt = STAMP,
)

/** A fonte falsa do cadastro de tarifas: temporadas e planos têm comportamento; a derivação grava as chamadas. */
@Suppress("TooManyFunctions") // uma operação por método da interface
internal class FakeRateRegistrySource :
    RateRegistrySource,
    RateCatalogSource {
    val seasons = mutableListOf(seasonResponse(), seasonResponse(SEASON_2, "Baixa", "2027-03-01", "2027-03-31"))
    var seasonReads = 0
    val seasonOneReads = mutableListOf<String>()
    val seasonCreates = mutableListOf<SeasonInput>()
    val seasonUpdates = mutableListOf<Triple<String, String, SeasonInput>>()
    val toggles = mutableListOf<String>()

    /** Com valor, a criação espera por ele (para provar o que sai enquanto ela voa). */
    var createGate: CompletableDeferred<Unit>? = null
    var failWith: Exception? = null

    override suspend fun seasons(): List<SeasonResponse> {
        seasonReads++
        return seasons.toList()
    }

    override suspend fun season(id: String): RegistryVersion<SeasonResponse> {
        seasonOneReads += id
        return RegistryVersion(seasons.first { it.id.toString() == id }, "\"s${seasonOneReads.size}\"")
    }

    override suspend fun createSeason(input: SeasonInput): RegistryVersion<SeasonResponse> {
        seasonCreates += input
        createGate?.await()
        failWith?.let { throw it }
        val created = seasonResponse(SEASON_3, input.name, input.startsOn.toString(), input.endsOn.toString())
        seasons += created
        return RegistryVersion(created, "\"c1\"")
    }

    override suspend fun updateSeason(
        id: String,
        etag: String,
        input: SeasonInput,
    ): RegistryVersion<SeasonResponse> {
        seasonUpdates += Triple(id, etag, input)
        failWith?.let { throw it }
        val saved = seasonResponse(id, input.name, input.startsOn.toString(), input.endsOn.toString())
        seasons.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"u${seasonUpdates.size}\"")
    }

    override suspend fun deactivateSeason(id: String): SeasonResponse = toggle(id, false)

    override suspend fun reactivateSeason(id: String): SeasonResponse = toggle(id, true)

    private fun toggle(
        id: String,
        active: Boolean,
    ): SeasonResponse {
        toggles += "${if (active) "reactivate" else "deactivate"}:$id"
        failWith?.let { throw it }
        val old = seasons.first { it.id.toString() == id }
        return old.copy(active = active).also { new -> seasons.replaceAll { if (it === old) new else it } }
    }

    val plans =
        mutableListOf(ratePlanResponse(), ratePlanResponse(PLAN_2, "PROMO", "Promocional", channels = listOf("OTA")))
    var planReads = 0
    val planOneReads = mutableListOf<String>()
    val planCreates = mutableListOf<RatePlanInput>()
    val planUpdates = mutableListOf<Triple<String, String, RatePlanInput>>()
    val planToggles = mutableListOf<String>()
    var planFailWith: Exception? = null

    /** Com valor, a leitura de um plano devolve este, no lugar do da lista. */
    var planRead: RatePlanResponse? = null
    var roomTypes =
        listOf(
            roomTypeResponse(TYPE_A, "Standard"),
            roomTypeResponse(TYPE_B, "Luxo"),
            roomTypeResponse(TYPE_OLD, "Antigo", false),
        )
    var cancellationPolicies =
        listOf(
            cancellationPolicyResponse(CANCEL_1, "Flexível"),
            cancellationPolicyResponse(CANCEL_OLD, "Antiga", false),
        )
    var guaranteePolicies = listOf(guaranteePolicyResponse(GUARANTEE_1, "Sem garantia"))
    var packages = listOf(packageResponse(PACKAGE_1, "Café"), packageResponse(PACKAGE_OLD, "Spa", false))

    override suspend fun ratePlans(): List<RatePlanResponse> {
        planReads++
        return plans.toList()
    }

    override suspend fun ratePlan(id: String): RegistryVersion<RatePlanResponse> {
        planOneReads += id
        val plan = planRead ?: plans.first { it.id.toString() == id }
        return RegistryVersion(plan, "\"p${planOneReads.size}\"")
    }

    override suspend fun createRatePlan(input: RatePlanInput): RegistryVersion<RatePlanResponse> {
        planCreates += input
        createGate?.await()
        planFailWith?.let { throw it }
        val created = ratePlanResponse(PLAN_3, input.code, input.name)
        plans += created
        return RegistryVersion(created, "\"pc1\"")
    }

    override suspend fun updateRatePlan(
        id: String,
        etag: String,
        input: RatePlanInput,
    ): RegistryVersion<RatePlanResponse> {
        planUpdates += Triple(id, etag, input)
        planFailWith?.let { throw it }
        val saved = ratePlanResponse(id, input.code, input.name)
        plans.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"pu${planUpdates.size}\"")
    }

    override suspend fun deactivateRatePlan(id: String): RatePlanResponse = togglePlan(id, false)

    override suspend fun reactivateRatePlan(id: String): RatePlanResponse = togglePlan(id, true)

    private fun togglePlan(
        id: String,
        active: Boolean,
    ): RatePlanResponse {
        planToggles += "${if (active) "reactivate" else "deactivate"}:$id"
        planFailWith?.let { throw it }
        val old = plans.first { it.id.toString() == id }
        return old.copy(active = active).also { new -> plans.replaceAll { if (it === old) new else it } }
    }

    /** O que a derivação enviou: o plano, o `If-Match`, o pedido (`null` ao retirar) e o token de aprovação. */
    data class DerivationCall(
        val id: String,
        val etag: String,
        val input: DerivationInput?,
        val token: String?,
    )

    val derivationCalls = mutableListOf<DerivationCall>()

    /** Sem token, a derivação responde `APPROVAL_REQUIRED`. */
    var derivationNeedsApproval = false
    var derivationFailWith: Exception? = null

    override fun setDerivation(
        id: String,
        etag: String,
        input: DerivationInput,
    ): ApprovableAction<RatePlanResponse> {
        val dto =
            when (input) {
                is DerivationInput.Percent -> {
                    RatePlanDerivationDto(
                        basePlanId = Uuid.parse(input.basePlanId),
                        percent = Option.Some(input.percent),
                        type = RatePlanDerivationDto.Type.PERCENT,
                    )
                }

                is DerivationInput.Amount -> {
                    RatePlanDerivationDto(
                        amount = Option.Some(input.amount),
                        basePlanId = Uuid.parse(input.basePlanId),
                        perPerson = Option.Some(input.perPerson),
                        type = RatePlanDerivationDto.Type.AMOUNT,
                    )
                }
            }
        return derivation(id, etag, input, dto)
    }

    override fun removeDerivation(
        id: String,
        etag: String,
    ): ApprovableAction<RatePlanResponse> = derivation(id, etag, null, null)

    private fun derivation(
        id: String,
        etag: String,
        input: DerivationInput?,
        dto: RatePlanDerivationDto?,
    ) = ApprovableAction<RatePlanResponse> { token ->
        derivationCalls += DerivationCall(id, etag, input, token)
        derivationFailWith?.let { throw it }
        if (derivationNeedsApproval && token == null) {
            throw ApiError.ApprovalRequired("rates.derivation", "rates.prices.override", id, null, null)
        }
        val old = plans.first { it.id.toString() == id }
        val derived =
            old.copy(derivation = if (dto == null) Option.Some(null) else Option.Some(dto))
        plans.replaceAll { if (it.id.toString() == id) derived else it }
        ApiResponse(derived, if (derivationNoEtag) null else "\"d${derivationCalls.size}\"", 200)
    }

    /** Quantas vezes os tipos de UH foram lidos (sem `rooms.registry.read` não devem ser). */
    var roomTypeReads = 0
    var roomTypesFailWith: Exception? = null
    var cancellationFailWith: Exception? = null
    var guaranteeFailWith: Exception? = null

    /** A resposta da derivação vem sem `ETag`. */
    var derivationNoEtag = false

    val cancellationCreates = mutableListOf<CancellationPolicyInput>()
    val cancellationUpdates = mutableListOf<Triple<String, String, CancellationPolicyInput>>()
    val guaranteeCreates = mutableListOf<GuaranteePolicyInput>()
    val guaranteeUpdates = mutableListOf<Triple<String, String, GuaranteePolicyInput>>()
    val policyOneReads = mutableListOf<String>()
    val policyToggles = mutableListOf<String>()
    var policyFailWith: Exception? = null

    /** Com valor, o envio de uma política espera por ele (para provar o que sai enquanto ele voa). */
    var policyGate: CompletableDeferred<Unit>? = null

    override suspend fun cancellationPolicy(id: String): RegistryVersion<CancellationPolicyResponse> {
        policyOneReads += id
        return RegistryVersion(cancellationPolicies.first { it.id.toString() == id }, "\"k${policyOneReads.size}\"")
    }

    override suspend fun createCancellationPolicy(
        input: CancellationPolicyInput,
    ): RegistryVersion<CancellationPolicyResponse> {
        cancellationCreates += input
        policyGate?.await()
        policyFailWith?.let { throw it }
        val created = cancellationResponseOf(CANCEL_NEW, input)
        cancellationPolicies = cancellationPolicies + created
        return RegistryVersion(created, "\"kc1\"")
    }

    override suspend fun updateCancellationPolicy(
        id: String,
        etag: String,
        input: CancellationPolicyInput,
    ): RegistryVersion<CancellationPolicyResponse> {
        cancellationUpdates += Triple(id, etag, input)
        policyFailWith?.let { throw it }
        val saved = cancellationResponseOf(id, input)
        cancellationPolicies = cancellationPolicies.map { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"ku${cancellationUpdates.size}\"")
    }

    override suspend fun deactivateCancellationPolicy(id: String): CancellationPolicyResponse =
        toggleCancellation(id, false)

    override suspend fun reactivateCancellationPolicy(id: String): CancellationPolicyResponse =
        toggleCancellation(id, true)

    private fun toggleCancellation(
        id: String,
        active: Boolean,
    ): CancellationPolicyResponse {
        policyToggles += "${if (active) "reactivate" else "deactivate"}:$id"
        policyFailWith?.let { throw it }
        val old = cancellationPolicies.first { it.id.toString() == id }
        return old.copy(active = active).also { new ->
            cancellationPolicies = cancellationPolicies.map { if (it === old) new else it }
        }
    }

    override suspend fun guaranteePolicy(id: String): RegistryVersion<GuaranteePolicyResponse> {
        policyOneReads += id
        return RegistryVersion(guaranteePolicies.first { it.id.toString() == id }, "\"g${policyOneReads.size}\"")
    }

    override suspend fun createGuaranteePolicy(input: GuaranteePolicyInput): RegistryVersion<GuaranteePolicyResponse> {
        guaranteeCreates += input
        policyGate?.await()
        policyFailWith?.let { throw it }
        val created = guaranteeResponseOf(GUARANTEE_NEW, input)
        guaranteePolicies = guaranteePolicies + created
        return RegistryVersion(created, "\"gc1\"")
    }

    override suspend fun updateGuaranteePolicy(
        id: String,
        etag: String,
        input: GuaranteePolicyInput,
    ): RegistryVersion<GuaranteePolicyResponse> {
        guaranteeUpdates += Triple(id, etag, input)
        policyFailWith?.let { throw it }
        val saved = guaranteeResponseOf(id, input)
        guaranteePolicies = guaranteePolicies.map { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"gu${guaranteeUpdates.size}\"")
    }

    override suspend fun deactivateGuaranteePolicy(id: String): GuaranteePolicyResponse = toggleGuarantee(id, false)

    override suspend fun reactivateGuaranteePolicy(id: String): GuaranteePolicyResponse = toggleGuarantee(id, true)

    private fun toggleGuarantee(
        id: String,
        active: Boolean,
    ): GuaranteePolicyResponse {
        policyToggles += "${if (active) "reactivate" else "deactivate"}:$id"
        policyFailWith?.let { throw it }
        val old = guaranteePolicies.first { it.id.toString() == id }
        return old.copy(active = active).also { new ->
            guaranteePolicies = guaranteePolicies.map { if (it === old) new else it }
        }
    }

    private fun cancellationResponseOf(
        id: String,
        input: CancellationPolicyInput,
    ) = cancellationPolicyResponse(
        id,
        input.name,
        deadlineHours = input.deadlineHours,
        penaltyType = CancellationPolicyResponse.PenaltyType.fromSerial(input.penaltyType.value),
        penaltyPercent = input.penaltyPercent?.toPlainString(),
        penaltyNights = input.penaltyNights,
        penaltyAmount = input.penaltyAmount?.toPlainString(),
    )

    private fun guaranteeResponseOf(
        id: String,
        input: GuaranteePolicyInput,
    ) = guaranteePolicyResponse(
        id,
        input.name,
        type = input.type.value,
        depositPercent = input.depositPercent?.toPlainString(),
        dueDaysBefore = input.dueDaysBefore,
    )

    override suspend fun cancellationPolicies(): List<CancellationPolicyResponse> {
        cancellationFailWith?.let { throw it }
        return cancellationPolicies
    }

    override suspend fun guaranteePolicies(): List<GuaranteePolicyResponse> {
        guaranteeFailWith?.let { throw it }
        return guaranteePolicies
    }

    override suspend fun packages(): List<PackageResponse> {
        packageListReads++
        return packages
    }

    var packageListReads = 0
    var packageFailWith: Exception? = null
    var packageGate: CompletableDeferred<Unit>? = null
    val packageOneReads = mutableListOf<String>()
    val packageCreates = mutableListOf<PackageInput>()
    val packageUpdates = mutableListOf<Triple<String, String, PackageInput>>()
    val packageToggles = mutableListOf<String>()
    var codes = listOf(transactionCodeResponse(), transactionCodeResponse(CODE_OLD, "ANTIGO", "Antigo", active = false))
    val codeCalls = mutableListOf<Boolean>()
    var codesFailWith: Exception? = null

    override suspend fun packageVersion(id: String): RegistryVersion<PackageResponse> {
        packageOneReads += id
        return RegistryVersion(packages.first { it.id.toString() == id }, "\"k${packageOneReads.size}\"")
    }

    override suspend fun createPackage(input: PackageInput): RegistryVersion<PackageResponse> {
        packageCreates += input
        packageGate?.await()
        packageFailWith?.let { throw it }
        val created = packageOf(PACKAGE_NEW, input)
        packages = packages + created
        return RegistryVersion(created, "\"kc1\"")
    }

    override suspend fun updatePackage(
        id: String,
        etag: String,
        input: PackageInput,
    ): RegistryVersion<PackageResponse> {
        packageUpdates += Triple(id, etag, input)
        packageFailWith?.let { throw it }
        val saved = packageOf(id, input)
        packages = packages.map { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"ku${packageUpdates.size}\"")
    }

    override suspend fun deactivatePackage(id: String): PackageResponse = togglePackage(id, false)

    override suspend fun reactivatePackage(id: String): PackageResponse = togglePackage(id, true)

    private fun togglePackage(
        id: String,
        active: Boolean,
    ): PackageResponse {
        packageToggles += id
        packageFailWith?.let { throw it }
        val changed = packages.first { it.id.toString() == id }.copy(active = active)
        packages = packages.map { if (it.id.toString() == id) changed else it }
        return changed
    }

    private fun packageOf(
        id: String,
        input: PackageInput,
    ) = packageResponse(
        id,
        input.name,
        code = input.code,
        price = input.price.toPlainString(),
        pricing = PackageResponse.Pricing.fromSerial(input.pricing.value),
        postingRhythm = PackageResponse.PostingRhythm.fromSerial(input.postingRhythm.value),
        includedInRate = input.includedInRate,
        transactionCodeId = input.transactionCodeId,
    )

    override suspend fun transactionCodes(activeOnly: Boolean): List<TransactionCodeResponse> {
        codeCalls += activeOnly
        codesFailWith?.let { throw it }
        return if (activeOnly) codes.filter { it.active } else codes
    }

    override suspend fun roomTypes(): List<RoomTypeResponse> {
        roomTypeReads++
        roomTypesFailWith?.let { throw it }
        return roomTypes
    }
}
