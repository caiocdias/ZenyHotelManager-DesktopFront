package com.zeny.desktop.seed.load

import java.time.LocalDate
import java.time.LocalTime

data class RoomTypeFound(
    val id: String,
    val code: String,
    val active: Boolean,
)

data class RoomFound(
    val id: String,
    val number: String,
    val active: Boolean,
)

data class AreaFound(
    val id: String,
    val name: String,
    val active: Boolean,
)

/** Um setor; [key] é a chave estável dos seis pré-carregados (`RECEPTION`, `HOUSEKEEPING`, …), `null` nos criados. */
data class DepartmentFound(
    val id: String,
    val name: String,
    val key: String?,
)

data class ShiftFound(
    val id: String,
    val departmentId: String,
    val name: String,
    val start: LocalTime,
    val end: LocalTime,
)

/** Um modelo de checklist, sem o conteúdo; [published] diz se ele tem versão publicada. */
data class TemplateFound(
    val id: String,
    val name: String,
    val context: String,
    val active: Boolean,
    val published: Boolean,
)

/** O rascunho recém-criado de um modelo e o `ETag` da criação. */
data class TemplateDraft(
    val id: String,
    val etag: String,
)

data class CreditFound(
    val roomTypeId: String,
    val credits: Int,
)

data class CleaningTypeFound(
    val id: String,
    val code: String,
    val name: String,
    val defaultPriority: Int,
    val requiresInspection: Boolean,
    val linenChangeEveryNights: Int?,
    val checklistTemplateId: String?,
    val credits: List<CreditFound>,
    val active: Boolean,
)

/** Um tipo de limpeza lido pelo próprio id, com o `ETag` que vai no `If-Match` da edição. */
data class CleaningTypeRead(
    val type: CleaningTypeFound,
    val etag: String,
)

data class ScheduledCleaningFound(
    val id: String,
    val roomId: String?,
    val areaId: String?,
    val cleaningTypeId: String,
    val frequencyDays: Int,
    val active: Boolean,
)

/** O modelo de checklist a criar, com as referências da aplicabilidade já em ids. */
data class TemplateWrite(
    val name: String,
    val context: String,
    val applicability: List<ApplicabilityWrite>,
    val sections: List<ChecklistSectionLoad>,
)

data class ApplicabilityWrite(
    val roomTypeIds: List<String>,
    val cleaningTypeIds: List<String>,
    val areaIds: List<String>,
)

/** O corpo inteiro de um tipo de limpeza (criação ou `PUT`): na edição, os créditos são a lista inteira. */
data class CleaningTypeWrite(
    val code: String,
    val name: String,
    val defaultPriority: Int,
    val requiresInspection: Boolean,
    val linenChangeEveryNights: Int?,
    val checklistTemplateId: String?,
    val credits: List<CreditFound>,
)

/** A faxina a criar, numa UH ([roomId]) ou numa área ([areaId]). */
data class ScheduledCleaningWrite(
    val roomId: String?,
    val areaId: String?,
    val cleaningTypeId: String,
    val frequencyDays: Int,
    val lastDoneOn: LocalDate?,
)

/**
 * O que a carga lê e grava no servidor. As leituras trazem ativos e inativos (a chave natural continua tomada por um
 * item desativado); as escritas devolvem o id criado. Nenhuma destas operações leva `Idempotency-Key` no contrato.
 */
@Suppress("TooManyFunctions") // porta que espelha as operações do contrato usadas pela carga
interface LoadGateway {
    suspend fun roomTypes(): List<RoomTypeFound>

    suspend fun rooms(): List<RoomFound>

    suspend fun areas(): List<AreaFound>

    suspend fun departments(): List<DepartmentFound>

    suspend fun shifts(): List<ShiftFound>

    /** Os modelos de todos os contextos. */
    suspend fun checklistTemplates(): List<TemplateFound>

    suspend fun cleaningTypes(): List<CleaningTypeFound>

    /** O tipo [id] relido, com o `ETag`: a listagem não o traz. */
    suspend fun cleaningType(id: String): CleaningTypeRead

    suspend fun scheduledCleanings(): List<ScheduledCleaningFound>

    suspend fun createDepartment(name: String): String

    suspend fun createShift(
        departmentId: String,
        name: String,
        start: LocalTime,
        end: LocalTime,
    ): String

    /** Cria o rascunho do modelo, sem publicar. */
    suspend fun createChecklistTemplate(template: TemplateWrite): TemplateDraft

    /** O `ETag` atual do modelo, lido do próprio modelo. */
    suspend fun checklistTemplateEtag(id: String): String

    /** Publica o rascunho como uma versão nova, com o `If-Match` [etag]. */
    suspend fun publishChecklistTemplate(
        id: String,
        etag: String,
    )

    suspend fun createCleaningType(type: CleaningTypeWrite): String

    /** `PUT` com o `If-Match` [etag]; a versão mudada no servidor sobe como `ApiError.PreconditionFailed`. */
    suspend fun updateCleaningType(
        id: String,
        etag: String,
        type: CleaningTypeWrite,
    )

    suspend fun createScheduledCleaning(cleaning: ScheduledCleaningWrite): String
}
