@file:OptIn(RawSdkAccess::class)

package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.RawSdkAccess
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistSectionDto
import com.zeny.desktop.sdk.model.CreateChecklistTemplateRequest
import com.zeny.desktop.sdk.model.ItemConditionDto
import com.zeny.desktop.sdk.model.ListChecklistTemplatesParamContext
import com.zeny.desktop.seed.checklist.ChecklistGateway
import com.zeny.desktop.seed.checklist.ChecklistItemSpec
import com.zeny.desktop.seed.checklist.ChecklistTemplateSpec
import com.zeny.desktop.seed.checklist.TemplateFound
import com.zeny.desktop.seed.checklist.TemplateVersion
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

private const val PRECONDITION_REQUIRED = 428
private const val PAGE_SIZE = 200

/**
 * Os modelos de checklist sobre o `sdk`. O seed só cria modelos de contexto `OTHER` com a aplicabilidade explícita e
 * vazia (ADR 0014): um modelo `INSPECTION` sem aplicabilidade viraria o de toda inspeção de tarefa. Resposta sem
 * `ETag` sobe como `428 PRECONDITION_REQUIRED` antes da publicação.
 */
class SdkChecklistGateway(
    private val seed: SeedCore,
) : ChecklistGateway {
    private val executor get() = seed.executor
    private val checklistsApi get() = seed.apis.checklists

    override suspend fun activeTemplate(name: String): TemplateFound? {
        var cursor: String? = null
        do {
            val page =
                executor
                    .execute {
                        checklistsApi.listChecklistTemplates(
                            ListChecklistTemplatesParamContext.OTHER,
                            true,
                            cursor,
                            PAGE_SIZE,
                            it.headers,
                        )
                    }.value
            val found = page.items.firstOrNull { it.name == name }
            if (found != null) return TemplateFound(found.id.toString(), found.publishedVersion.valueOrNull() != null)
            val next = page.nextCursor.valueOrNull()?.takeIf { it.isNotBlank() && it != cursor }
            cursor = next
        } while (next != null)
        return null
    }

    override suspend fun createTemplate(spec: ChecklistTemplateSpec): TemplateVersion {
        val request =
            CreateChecklistTemplateRequest(
                applicability = Option.Some(emptyList()),
                context = CreateChecklistTemplateRequest.Context.OTHER,
                name = spec.name,
                sections = spec.sections.map { ChecklistSectionDto(it.items.map(::itemOf), it.title) },
            )
        val response = executor.execute { checklistsApi.createChecklistTemplate(request, it.headers) }
        return TemplateVersion(response.value.id.toString(), etagOf(response, "criação do modelo sem ETag"))
    }

    override suspend fun templateEtag(id: String): String =
        etagOf(
            executor.execute { checklistsApi.getChecklistTemplate(Uuid.parse(id), it.headers) },
            "GET do modelo sem ETag",
        )

    override suspend fun publish(
        id: String,
        etag: String,
    ) {
        executor.execute { checklistsApi.publishChecklistTemplate(Uuid.parse(id), etag, it.headers) }
    }

    private fun itemOf(spec: ChecklistItemSpec): ChecklistItemDto =
        ChecklistItemDto(
            actions = emptyList(),
            key = spec.key,
            label = spec.label,
            options = emptyList(),
            required = spec.required,
            type = ChecklistItemDto.Type.fromSerial(spec.kind.name),
            unit = spec.unit?.let { Option.Some(it) } ?: Option.Undefined,
            visibleWhen =
                spec.visibleWhen?.let { Option.Some(ItemConditionDto(it.answer, it.itemKey)) } ?: Option.Undefined,
        )

    /** Sem a precondição o servidor responderia `428`; nem se tenta a escrita. */
    private fun etagOf(
        response: ApiResponse<*>,
        detail: String,
    ): String =
        response.etag?.takeIf { it.isNotBlank() }
            ?: throw ApiError.Problem(PRECONDITION_REQUIRED, "PRECONDITION_REQUIRED", detail, emptyList())

    private fun <T> Option<T?>.valueOrNull(): T? = (this as? Option.Some)?.value
}
