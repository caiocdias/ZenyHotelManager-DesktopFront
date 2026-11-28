package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.RatesApi
import com.zeny.desktop.sdk.model.CancellationPolicyResponse
import com.zeny.desktop.sdk.model.GuaranteePolicyResponse
import com.zeny.desktop.sdk.model.PackageResponse
import com.zeny.desktop.sdk.model.RatePlanCreateRequest
import com.zeny.desktop.sdk.model.RatePlanDerivationRequest
import com.zeny.desktop.sdk.model.RatePlanResponse
import com.zeny.desktop.sdk.model.RatePlanUpdateRequest
import com.zeny.desktop.sdk.model.SeasonRequest
import com.zeny.desktop.sdk.model.SeasonResponse
import de.quati.kotlin.util.Option
import java.time.LocalDate
import kotlin.uuid.Uuid

/** Maior página que o contrato aceita: as listas vêm inteiras, com o mínimo de idas ao servidor. */
private const val RATE_PAGE_SIZE = 200

/** A temporada que a tela envia; as datas vão em ISO (`aaaa-mm-dd`). */
data class SeasonInput(
    val name: String,
    val startsOn: LocalDate,
    val endsOn: LocalDate,
)

/**
 * O plano tarifário que a tela envia. [description] vazia é `null` e vai `null` explícito; [packageIds] vai sempre
 * explícito; [category] só vale na criação e é ignorada na alteração. [channels] e [mealPlan] são os valores do
 * contrato.
 */
data class RatePlanInput(
    val code: String,
    val name: String,
    val description: String?,
    val category: String,
    val channels: List<String>,
    val mealPlan: String,
    val roomTypeIds: List<String>,
    val cancellationPolicyId: String,
    val guaranteePolicyId: String,
    val packageIds: List<String>,
)

/** A derivação de um plano sobre um plano base; [Percent.percent] e [Amount.amount] já no decimal do contrato. */
sealed interface DerivationInput {
    val basePlanId: String

    data class Percent(
        override val basePlanId: String,
        val percent: String,
    ) : DerivationInput

    data class Amount(
        override val basePlanId: String,
        val amount: String,
        val perPerson: Boolean,
    ) : DerivationInput
}

/**
 * O cadastro de tarifas: temporadas, planos tarifários (sem preços nem restrições), a derivação e a leitura das
 * políticas de cancelamento, de garantia e dos pacotes que o plano escolhe. As listas vêm inteiras, com ativos e
 * inativos. Leitura, criação e alteração devolvem o valor com o `ETag` (sem ele, `IncompatibleResponse`); a alteração
 * e a derivação mandam o `If-Match`; a descrição vazia vai `null` explícito e `packageIds` sempre presente (ADR 0014 e
 * ADR 0016). Definir e retirar a derivação podem pedir aprovação. Um `id` que não é UUID lança
 * `IllegalArgumentException` antes de ir à rede; nenhum `POST` leva `Idempotency-Key`.
 */
@Suppress("TooManyFunctions") // seis operações por cadastro, mais a derivação e as três leituras
class RateRegistryFacade internal constructor(
    private val rates: RatesApi,
    private val executor: ApiExecutor,
) {
    suspend fun seasons(): List<SeasonResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { rates.listSeasons(null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    suspend fun season(id: String): RegistryVersion<SeasonResponse> {
        val seasonId = uuidOf(id)
        return versionOf(executor.execute { rates.getSeason(seasonId, it.headers) })
    }

    suspend fun createSeason(input: SeasonInput): RegistryVersion<SeasonResponse> {
        val request = requestOf(input)
        return versionOf(executor.execute { rates.createSeason(request, it.headers) })
    }

    suspend fun updateSeason(
        id: String,
        etag: String,
        input: SeasonInput,
    ): RegistryVersion<SeasonResponse> {
        val seasonId = uuidOf(id)
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { rates.updateSeason(seasonId, etag, request, it.headers) })
    }

    suspend fun deactivateSeason(id: String): SeasonResponse {
        val seasonId = uuidOf(id)
        return executor.execute { rates.deactivateSeason(seasonId, it.headers) }.value
    }

    suspend fun reactivateSeason(id: String): SeasonResponse {
        val seasonId = uuidOf(id)
        return executor.execute { rates.reactivateSeason(seasonId, it.headers) }.value
    }

    suspend fun ratePlans(): List<RatePlanResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { rates.listRatePlans(null, null, null, null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    suspend fun ratePlan(id: String): RegistryVersion<RatePlanResponse> {
        val planId = uuidOf(id)
        return versionOf(executor.execute { rates.getRatePlan(planId, it.headers) })
    }

    suspend fun createRatePlan(input: RatePlanInput): RegistryVersion<RatePlanResponse> {
        val request = createRequestOf(input)
        return versionOf(executor.execute { rates.createRatePlan(request, it.headers) })
    }

    suspend fun updateRatePlan(
        id: String,
        etag: String,
        input: RatePlanInput,
    ): RegistryVersion<RatePlanResponse> {
        val planId = uuidOf(id)
        val request = updateRequestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { rates.updateRatePlan(planId, etag, request, it.headers) })
    }

    suspend fun deactivateRatePlan(id: String): RatePlanResponse {
        val planId = uuidOf(id)
        return executor.execute { rates.deactivateRatePlan(planId, it.headers) }.value
    }

    suspend fun reactivateRatePlan(id: String): RatePlanResponse {
        val planId = uuidOf(id)
        return executor.execute { rates.reactivateRatePlan(planId, it.headers) }.value
    }

    /** Define a derivação; num plano publicado o servidor pede aprovação, e a repetição leva o mesmo `If-Match`. */
    fun setDerivation(
        id: String,
        etag: String,
        input: DerivationInput,
    ): ApprovableAction<RatePlanResponse> {
        val planId = uuidOf(id)
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return executor.approvableWithoutKey {
            rates.setRatePlanDerivation(planId, etag, it.approvalToken, request, it.headers)
        }
    }

    /** Retira a derivação, com o mesmo `If-Match` e a mesma aprovação de [setDerivation]. */
    fun removeDerivation(
        id: String,
        etag: String,
    ): ApprovableAction<RatePlanResponse> {
        val planId = uuidOf(id)
        require(etag.isNotBlank()) { "etag inválido" }
        return executor.approvableWithoutKey {
            rates.removeRatePlanDerivation(planId, etag, it.approvalToken, it.headers)
        }
    }

    suspend fun cancellationPolicies(): List<CancellationPolicyResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { rates.listCancellationPolicies(null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    suspend fun guaranteePolicies(): List<GuaranteePolicyResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { rates.listGuaranteePolicies(null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    suspend fun packages(): List<PackageResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { rates.listPackages(null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    private fun requestOf(input: SeasonInput) =
        SeasonRequest(endsOn = input.endsOn.toString(), name = input.name, startsOn = input.startsOn.toString())

    private fun createRequestOf(input: RatePlanInput) =
        RatePlanCreateRequest(
            cancellationPolicyId = uuidOf(input.cancellationPolicyId),
            category = known(RatePlanCreateRequest.Category.fromSerialOrNull(input.category)),
            channels = input.channels.map { known(RatePlanCreateRequest.ChannelsItem.fromSerialOrNull(it)) },
            code = input.code,
            description = Option.Some(input.description),
            guaranteePolicyId = uuidOf(input.guaranteePolicyId),
            mealPlan = known(RatePlanCreateRequest.MealPlan.fromSerialOrNull(input.mealPlan)),
            name = input.name,
            packageIds = Option.Some(input.packageIds.map(::uuidOf)),
            roomTypeIds = input.roomTypeIds.map(::uuidOf),
        )

    private fun updateRequestOf(input: RatePlanInput) =
        RatePlanUpdateRequest(
            cancellationPolicyId = uuidOf(input.cancellationPolicyId),
            channels = input.channels.map { known(RatePlanUpdateRequest.ChannelsItem.fromSerialOrNull(it)) },
            code = input.code,
            description = Option.Some(input.description),
            guaranteePolicyId = uuidOf(input.guaranteePolicyId),
            mealPlan = known(RatePlanUpdateRequest.MealPlan.fromSerialOrNull(input.mealPlan)),
            name = input.name,
            packageIds = input.packageIds.map(::uuidOf),
            roomTypeIds = input.roomTypeIds.map(::uuidOf),
        )

    /** O request fecha categoria, canal e regime: valor fora do contrato não vai à rede. */
    private fun <E : Any> known(value: E?): E = value ?: throw LocalValidationException("valor fora do contrato")

    private fun requestOf(input: DerivationInput): RatePlanDerivationRequest =
        when (input) {
            is DerivationInput.Percent -> {
                RatePlanDerivationRequest(
                    basePlanId = uuidOf(input.basePlanId),
                    percent = Option.Some(input.percent),
                    type = RatePlanDerivationRequest.Type.PERCENT,
                )
            }

            is DerivationInput.Amount -> {
                RatePlanDerivationRequest(
                    amount = Option.Some(input.amount),
                    basePlanId = uuidOf(input.basePlanId),
                    perPerson = Option.Some(input.perPerson),
                    type = RatePlanDerivationRequest.Type.AMOUNT,
                )
            }
        }

    private fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T> {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return RegistryVersion(response.value, etag)
    }

    private suspend fun <I> readAll(fetch: suspend (cursor: String?, limit: Int) -> Page<I>): List<I> {
        val pager = CursorPager(RATE_PAGE_SIZE, fetch)
        val all = mutableListOf<I>()
        while (pager.hasMore) all += pager.next()
        return all
    }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")

    private fun Option<String?>.valueOrNull(): String? = (this as? Option.Some)?.value?.takeIf { it.isNotBlank() }
}
