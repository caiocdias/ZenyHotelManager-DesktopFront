package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.ChecklistRoutineInput
import com.zeny.desktop.core.facade.ChecklistTemplateInput
import com.zeny.desktop.core.facade.Department
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.AreaResponse
import com.zeny.desktop.sdk.model.ChecklistRoutineResponse
import com.zeny.desktop.sdk.model.ChecklistTemplateResponse
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import com.zeny.desktop.sdk.model.ChecklistVersionResponse
import com.zeny.desktop.sdk.model.ChecklistVersionSummaryResponse
import com.zeny.desktop.sdk.model.CleaningTypeResponse
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse

/** A permissão de criar, alterar, desativar e reativar os modelos de checklist. */
internal const val CHECKLIST_TEMPLATES_MANAGE = "checklists.templates.manage"

/** A permissão de ver as rotinas de checklist. */
internal const val CHECKLIST_ROUTINES_READ = "checklists.routines.read"

/** A permissão de criar, alterar, desativar e reativar as rotinas de checklist. */
internal const val CHECKLIST_ROUTINES_MANAGE = "checklists.routines.manage"

/**
 * O que a seção "Checklists" da "Gestão" usa do servidor: os modelos (a lista inteira, ativos e inativos; leitura,
 * criação e alteração trazem o `ETag`, que a alteração e a publicação devolvem no `If-Match`; desativar e reativar
 * devolvem o novo estado), as versões publicadas (só leitura), as rotinas (mesmas regras dos modelos) e as leituras
 * de apoio: nomes da aplicabilidade mostrada para leitura (tipos de UH e áreas, com `rooms.registry.read`; tipos de
 * limpeza, com `housekeeping.config.read`) e as escolhas da rotina (modelos, setores e locais). Os erros vêm como
 * `ApiError`.
 */
@Suppress("TooManyFunctions") // modelos, versões, rotinas e as leituras de apoio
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

    /** Publica o rascunho lido (`If-Match`) e devolve a versão nova; o modelo, com o `ETag` novo, se relê. */
    suspend fun publishTemplate(
        id: String,
        etag: String,
    ): ChecklistVersionResponse

    /** As versões publicadas, da mais nova para a mais antiga, sem o conteúdo. */
    suspend fun versions(id: String): List<ChecklistVersionSummaryResponse>

    /** O conteúdo congelado de uma versão. */
    suspend fun version(
        id: String,
        number: Int,
    ): ChecklistVersionResponse

    /** As rotinas, ativas e inativas. */
    suspend fun routines(): List<ChecklistRoutineResponse>

    suspend fun routine(id: String): RegistryVersion<ChecklistRoutineResponse>

    suspend fun createRoutine(input: ChecklistRoutineInput): RegistryVersion<ChecklistRoutineResponse>

    suspend fun updateRoutine(
        id: String,
        etag: String,
        input: ChecklistRoutineInput,
    ): RegistryVersion<ChecklistRoutineResponse>

    suspend fun deactivateRoutine(id: String): ChecklistRoutineResponse

    suspend fun reactivateRoutine(id: String): ChecklistRoutineResponse

    /** Os setores (`staff.employees.read`), os mesmos da escala. */
    suspend fun departments(): List<Department>

    /** As UHs, ativas e inativas (`rooms.registry.read`). */
    suspend fun rooms(): List<RoomResponse>

    /** Os tipos de UH, ativos e inativos. */
    suspend fun roomTypes(): List<RoomTypeResponse>

    /** As áreas comuns, ativas e inativas. */
    suspend fun areas(): List<AreaResponse>

    /** Os tipos de limpeza, ativos e inativos. */
    suspend fun cleaningTypes(): List<CleaningTypeResponse>
}
