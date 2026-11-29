package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.CleaningTypeInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.ScheduledCleaningInput
import com.zeny.desktop.core.facade.ScheduledCleaningUpdateInput
import com.zeny.desktop.sdk.model.AreaResponse
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import com.zeny.desktop.sdk.model.CleaningTypeResponse
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import com.zeny.desktop.sdk.model.ScheduledCleaningResponse
import java.time.LocalDate

/** A permissão de ver a configuração da governança (e a seção "Governança"). */
internal const val HOUSEKEEPING_CONFIG_READ = "housekeeping.config.read"

/** A permissão de criar, editar, desativar e reativar os tipos de limpeza e as faxinas programadas. */
internal const val HOUSEKEEPING_CONFIG_MANAGE = "housekeeping.config.manage"

/** A permissão de ler os modelos de checklist, que o vínculo do tipo de limpeza oferece. */
internal const val CHECKLIST_TEMPLATES_READ = "checklists.templates.read"

/**
 * O que a seção "Governança" da "Gestão" usa do servidor: os tipos de limpeza, os modelos de checklist de governança
 * (só para o vínculo), os tipos de UH (dos créditos) e as faxinas programadas, com as UHs e as áreas (o local) e a
 * data operacional (a validação da última faxina). A lista vem inteira (ativos e inativos); cada leitura, criação
 * e alteração traz o `ETag`, que a alteração devolve no `If-Match`; desativar e reativar devolvem o novo estado. Os
 * erros vêm como `ApiError`.
 */
@Suppress("TooManyFunctions") // seis operações por cadastro e as leituras de apoio
interface HousekeepingConfigSource {
    suspend fun cleaningTypes(activeOnly: Boolean = false): List<CleaningTypeResponse>

    suspend fun cleaningType(id: String): RegistryVersion<CleaningTypeResponse>

    suspend fun createCleaningType(input: CleaningTypeInput): RegistryVersion<CleaningTypeResponse>

    suspend fun updateCleaningType(
        id: String,
        etag: String,
        input: CleaningTypeInput,
    ): RegistryVersion<CleaningTypeResponse>

    suspend fun deactivateCleaningType(id: String): CleaningTypeResponse

    suspend fun reactivateCleaningType(id: String): CleaningTypeResponse

    /** Os modelos ativos de governança com versão publicada (exige `checklists.templates.read`). */
    suspend fun housekeepingTemplates(): List<ChecklistTemplateSummaryResponse>

    /** Os tipos de UH, ativos e inativos (os créditos de um tipo inativo seguem no tipo de limpeza). */
    suspend fun roomTypes(): List<RoomTypeResponse>

    /** As faxinas programadas, ativas e inativas, na ordem de próxima data do servidor. */
    suspend fun scheduledCleanings(): List<ScheduledCleaningResponse>

    suspend fun scheduledCleaning(id: String): RegistryVersion<ScheduledCleaningResponse>

    suspend fun createScheduledCleaning(input: ScheduledCleaningInput): RegistryVersion<ScheduledCleaningResponse>

    suspend fun updateScheduledCleaning(
        id: String,
        etag: String,
        input: ScheduledCleaningUpdateInput,
    ): RegistryVersion<ScheduledCleaningResponse>

    suspend fun deactivateScheduledCleaning(id: String): ScheduledCleaningResponse

    suspend fun reactivateScheduledCleaning(id: String): ScheduledCleaningResponse

    /** As UHs (exige `rooms.registry.read`). */
    suspend fun rooms(): List<RoomResponse>

    /** As áreas comuns (exige `rooms.registry.read`). */
    suspend fun areas(): List<AreaResponse>

    /** A data operacional do hotel, contra a qual a última faxina é validada. */
    suspend fun operationalDate(): LocalDate
}

/** Um inteiro estrito: só dígitos (sem sinal, ponto, vírgula nem espaço no meio) e dentro de [range]. */
internal fun strictInt(
    typed: String,
    range: IntRange,
): Int? =
    typed
        .trim()
        .takeIf { it.length in 1..STRICT_INT_MAX_DIGITS && it.all(Char::isAsciiDigit) }
        ?.toIntOrNull()
        ?.takeIf { it in range }

private const val STRICT_INT_MAX_DIGITS = 9

private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'
