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
import kotlinx.coroutines.CompletableDeferred
import kotlin.uuid.Uuid

internal const val SEASON_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
internal const val SEASON_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b02"
internal const val SEASON_3 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b03"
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

/** A fonte falsa do cadastro de tarifas; por ora só as temporadas têm comportamento, o resto responde vazio. */
@Suppress("TooManyFunctions") // uma operação por método da interface
internal class FakeRateRegistrySource : RateRegistrySource {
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

    override suspend fun ratePlans(): List<RatePlanResponse> = emptyList()

    override suspend fun ratePlan(id: String): RegistryVersion<RatePlanResponse> = error("não usado nesta tarefa")

    override suspend fun createRatePlan(input: RatePlanInput): RegistryVersion<RatePlanResponse> =
        error("não usado nesta tarefa")

    override suspend fun updateRatePlan(
        id: String,
        etag: String,
        input: RatePlanInput,
    ): RegistryVersion<RatePlanResponse> = error("não usado nesta tarefa")

    override suspend fun deactivateRatePlan(id: String): RatePlanResponse = error("não usado nesta tarefa")

    override suspend fun reactivateRatePlan(id: String): RatePlanResponse = error("não usado nesta tarefa")

    override fun setDerivation(
        id: String,
        etag: String,
        input: DerivationInput,
    ): ApprovableAction<RatePlanResponse> = error("não usado nesta tarefa")

    override fun removeDerivation(
        id: String,
        etag: String,
    ): ApprovableAction<RatePlanResponse> = error("não usado nesta tarefa")

    override suspend fun cancellationPolicies(): List<CancellationPolicyResponse> = emptyList()

    override suspend fun guaranteePolicies(): List<GuaranteePolicyResponse> = emptyList()

    override suspend fun packages(): List<PackageResponse> = emptyList()

    override suspend fun roomTypes(): List<RoomTypeResponse> = emptyList()
}
