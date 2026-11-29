package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.ChecklistTemplateInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.AreaResponse
import com.zeny.desktop.sdk.model.ChecklistTemplateResponse
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import com.zeny.desktop.sdk.model.CleaningTypeResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse

/** A permissão de criar, alterar, desativar e reativar os modelos de checklist. */
internal const val CHECKLIST_TEMPLATES_MANAGE = "checklists.templates.manage"

/** A permissão de ver as rotinas de checklist. */
internal const val CHECKLIST_ROUTINES_READ = "checklists.routines.read"

/** A permissão de criar, alterar, desativar e reativar as rotinas de checklist. */
internal const val CHECKLIST_ROUTINES_MANAGE = "checklists.routines.manage"

/**
 * O que a seção "Checklists" da "Gestão" usa do servidor: os modelos (a lista inteira, ativos e inativos; cada leitura,
 * criação e alteração traz o `ETag`, que a alteração devolve no `If-Match`; desativar e reativar devolvem o novo
 * estado)
 * e as leituras de apoio, que só dão nomes à aplicabilidade mostrada para leitura (tipos de UH e áreas, com
 * `rooms.registry.read`; tipos de limpeza, com `housekeeping.config.read`). Os erros vêm como `ApiError`.
 */
@Suppress("TooManyFunctions") // seis operações dos modelos e as leituras de apoio
interface ChecklistConfigSource {
    suspend fun templates(): List<ChecklistTemplateSummaryResponse>

    suspend fun template(id: String): RegistryVersion<ChecklistTemplateResponse>

    suspend fun createTemplate(input: ChecklistTemplateInput): RegistryVersion<ChecklistTemplateResponse>

    suspend fun updateTemplate(
        id: String,
        etag: String,
        input: ChecklistTemplateInput,
    ): RegistryVersion<ChecklistTemplateResponse>

    suspend fun deactivateTemplate(id: String): ChecklistTemplateResponse

    suspend fun reactivateTemplate(id: String): ChecklistTemplateResponse

    /** Os tipos de UH, ativos e inativos. */
    suspend fun roomTypes(): List<RoomTypeResponse>

    /** As áreas comuns, ativas e inativas. */
    suspend fun areas(): List<AreaResponse>

    /** Os tipos de limpeza, ativos e inativos. */
    suspend fun cleaningTypes(): List<CleaningTypeResponse>
}
