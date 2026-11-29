package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.ChecklistsApi
import com.zeny.desktop.sdk.client.HousekeepingApi
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import com.zeny.desktop.sdk.model.CleaningCreditRequest
import com.zeny.desktop.sdk.model.CleaningTypeRequest
import com.zeny.desktop.sdk.model.CleaningTypeResponse
import com.zeny.desktop.sdk.model.ListChecklistTemplatesParamContext
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

private const val CONFIG_PAGE_SIZE = 200

/** Os créditos de um tipo de UH num tipo de limpeza. */
data class CleaningCreditInput(
    val roomTypeId: String,
    val credits: Int,
)

/**
 * O tipo de limpeza que a tela envia. [linenChangeEveryNights] e [checklistTemplateId] vazios são `null` e vão `null`
 * explícito (nunca `""`); [credits] é a lista inteira, vazia quando o tipo não tem créditos.
 */
data class CleaningTypeInput(
    val code: String,
    val name: String,
    val defaultPriority: Int,
    val requiresInspection: Boolean,
    val linenChangeEveryNights: Int?,
    val checklistTemplateId: String?,
    val credits: List<CleaningCreditInput>,
)

/**
 * A configuração da governança: os tipos de limpeza. A lista traz todas as páginas (ativos e inativos, ou só os
 * ativos); leitura, criação e alteração devolvem o valor com o `ETag` (sem ele, `IncompatibleResponse`) e a alteração
 * manda o `If-Match`. Todo campo do request vai explícito (ADR 0014 e 0016). Um `id` que não é UUID lança
 * `IllegalArgumentException` antes de ir à rede; nenhum `POST` leva `Idempotency-Key`.
 */
@Suppress("TooManyFunctions") // seis operações por cadastro e a leitura dos modelos
class HousekeepingConfigFacade internal constructor(
    private val housekeeping: HousekeepingApi,
    private val checklists: ChecklistsApi,
    private val executor: ApiExecutor,
) {
    /** Todos os tipos de limpeza, todas as páginas; com [activeOnly], só os ativos. */
    suspend fun cleaningTypes(activeOnly: Boolean = false): List<CleaningTypeResponse> =
        readAll { cursor, limit ->
            val active = true.takeIf { activeOnly }
            val page = executor.execute { housekeeping.listCleaningTypes(active, cursor, limit, it.headers) }.value
            Page(page.items, nextOf(page.nextCursor))
        }

    suspend fun cleaningType(id: String): RegistryVersion<CleaningTypeResponse> {
        val typeId = uuidOf(id)
        return versionOf(executor.execute { housekeeping.getCleaningType(typeId, it.headers) })
    }

    suspend fun createCleaningType(input: CleaningTypeInput): RegistryVersion<CleaningTypeResponse> {
        val request = requestOf(input)
        return versionOf(executor.execute { housekeeping.createCleaningType(request, it.headers) })
    }

    suspend fun updateCleaningType(
        id: String,
        etag: String,
        input: CleaningTypeInput,
    ): RegistryVersion<CleaningTypeResponse> {
        val typeId = uuidOf(id)
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { housekeeping.updateCleaningType(typeId, etag, request, it.headers) })
    }

    suspend fun deactivateCleaningType(id: String): CleaningTypeResponse {
        val typeId = uuidOf(id)
        return executor.execute { housekeeping.deactivateCleaningType(typeId, it.headers) }.value
    }

    suspend fun reactivateCleaningType(id: String): CleaningTypeResponse {
        val typeId = uuidOf(id)
        return executor.execute { housekeeping.reactivateCleaningType(typeId, it.headers) }.value
    }

    /** Os modelos de checklist ativos do contexto `HOUSEKEEPING` com versão publicada, todas as páginas. */
    suspend fun housekeepingTemplates(): List<ChecklistTemplateSummaryResponse> =
        readAll { cursor, limit ->
            val page =
                executor
                    .execute {
                        checklists.listChecklistTemplates(
                            ListChecklistTemplatesParamContext.HOUSEKEEPING,
                            true,
                            cursor,
                            limit,
                            it.headers,
                        )
                    }.value
            Page(page.items, nextOf(page.nextCursor))
        }.filter {
            it.active &&
                it.context == ChecklistTemplateSummaryResponse.Context.HOUSEKEEPING &&
                (it.publishedVersion as? Option.Some)?.value != null
        }

    private fun requestOf(input: CleaningTypeInput) =
        CleaningTypeRequest(
            checklistTemplateId = Option.Some(input.checklistTemplateId?.let(::uuidOf)),
            code = input.code,
            credits = input.credits.map { CleaningCreditRequest(it.credits, uuidOf(it.roomTypeId)) },
            defaultPriority = input.defaultPriority,
            linenChangeEveryNights = Option.Some(input.linenChangeEveryNights),
            name = input.name,
            requiresInspection = input.requiresInspection,
        )

    private suspend fun <I> readAll(fetch: suspend (cursor: String?, limit: Int) -> Page<I>): List<I> {
        val pager = CursorPager(CONFIG_PAGE_SIZE, fetch)
        val all = mutableListOf<I>()
        while (pager.hasMore) all += pager.next()
        return all
    }

    private fun nextOf(cursor: Option<String?>): String? = (cursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")

    private fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T> {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return RegistryVersion(response.value, etag)
    }
}
