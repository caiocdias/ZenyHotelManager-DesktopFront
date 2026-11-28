package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.DerivationInput
import com.zeny.desktop.core.facade.RatePlanInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.SeasonInput
import com.zeny.desktop.sdk.model.CancellationPolicyResponse
import com.zeny.desktop.sdk.model.GuaranteePolicyResponse
import com.zeny.desktop.sdk.model.PackageResponse
import com.zeny.desktop.sdk.model.RatePlanResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import com.zeny.desktop.sdk.model.SeasonResponse

/** A permissão de ver a seção "Tarifas" da "Gestão" (temporadas, planos, políticas e pacotes). */
internal const val RATES_PLANS_READ = "rates.plans.read"

/** A permissão de criar, editar, desativar e reativar planos tarifários; sem ela, a aba Planos fica só leitura. */
internal const val RATES_PLANS_MANAGE = "rates.plans.manage"

/** A permissão de gerir temporadas e a derivação de planos; sem ela, a aba Temporadas fica só leitura. */
internal const val RATES_PRICES_MANAGE = "rates.prices.manage"
internal const val RATES_RESTRICTIONS_MANAGE = "rates.restrictions.manage"

/**
 * O que a área "Gestão", seção "Tarifas", usa do servidor: as temporadas, os planos tarifários, a derivação e a
 * leitura das políticas, dos pacotes e dos tipos de UH que o plano escolhe. As listas vêm inteiras (ativos e
 * inativos); cada leitura, criação e alteração traz o `ETag`, que a alteração devolve no `If-Match`; desativar e
 * reativar devolvem o novo estado; definir e retirar a derivação podem pedir aprovação. Os erros vêm como `ApiError`.
 */
@Suppress("TooManyFunctions") // seis operações por cadastro, a derivação e as leituras de apoio
interface RateRegistrySource {
    suspend fun seasons(): List<SeasonResponse>

    suspend fun season(id: String): RegistryVersion<SeasonResponse>

    suspend fun createSeason(input: SeasonInput): RegistryVersion<SeasonResponse>

    suspend fun updateSeason(
        id: String,
        etag: String,
        input: SeasonInput,
    ): RegistryVersion<SeasonResponse>

    suspend fun deactivateSeason(id: String): SeasonResponse

    suspend fun reactivateSeason(id: String): SeasonResponse

    suspend fun ratePlans(): List<RatePlanResponse>

    suspend fun ratePlan(id: String): RegistryVersion<RatePlanResponse>

    suspend fun createRatePlan(input: RatePlanInput): RegistryVersion<RatePlanResponse>

    suspend fun updateRatePlan(
        id: String,
        etag: String,
        input: RatePlanInput,
    ): RegistryVersion<RatePlanResponse>

    suspend fun deactivateRatePlan(id: String): RatePlanResponse

    suspend fun reactivateRatePlan(id: String): RatePlanResponse

    fun setDerivation(
        id: String,
        etag: String,
        input: DerivationInput,
    ): ApprovableAction<RatePlanResponse>

    fun removeDerivation(
        id: String,
        etag: String,
    ): ApprovableAction<RatePlanResponse>

    suspend fun cancellationPolicies(): List<CancellationPolicyResponse>

    suspend fun guaranteePolicies(): List<GuaranteePolicyResponse>

    suspend fun packages(): List<PackageResponse>

    /** Os tipos de UH que o plano atende, da leitura do cadastro de UHs. */
    suspend fun roomTypes(): List<RoomTypeResponse>
}
