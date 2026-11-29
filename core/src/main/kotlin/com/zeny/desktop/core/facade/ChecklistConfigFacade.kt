package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.ChecklistsApi
import com.zeny.desktop.sdk.model.ApplicabilityRuleDto
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistRoutineRequest
import com.zeny.desktop.sdk.model.ChecklistRoutineResponse
import com.zeny.desktop.sdk.model.ChecklistSectionDto
import com.zeny.desktop.sdk.model.ChecklistSubjectDto
import com.zeny.desktop.sdk.model.ChecklistTemplateResponse
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import com.zeny.desktop.sdk.model.ChecklistVersionResponse
import com.zeny.desktop.sdk.model.ChecklistVersionSummaryResponse
import com.zeny.desktop.sdk.model.CreateChecklistTemplateRequest
import com.zeny.desktop.sdk.model.UpdateChecklistTemplateRequest
import de.quati.kotlin.util.Option
import java.time.DayOfWeek
import kotlin.uuid.Uuid

private const val CONFIG_PAGE_SIZE = 200

/**
 * O modelo de checklist que a tela envia: os DTOs do SDK, que a fachada só embrulha no request certo. O [context]
 * só vale na criação (o `PUT` não o aceita). A [applicability] vai inteira (a lida, na alteração).
 */
data class ChecklistTemplateInput(
    val name: String,
    val context: ChecklistTemplateResponse.Context,
    val sections: List<ChecklistSectionDto>,
    val applicability: List<ApplicabilityRuleDto>,
)

/**
 * A rotina que a tela envia. [weekdays] vazio na diária; [dueAt] já validado `HH:mm`; [location] `null` sem local
 * (vai `null` explícito).
 */
data class ChecklistRoutineInput(
    val name: String,
    val templateId: String,
    val departmentId: String,
    val frequency: ChecklistRoutineResponse.Frequency,
    val weekdays: List<DayOfWeek>,
    val dueAt: String,
    val location: ChecklistSubjectDto?,
)

/**
 * A configuração dos modelos de checklist. A lista traz todas as páginas (ativos e inativos); leitura, criação e
 * alteração devolvem o valor com o `ETag` (sem ele, `IncompatibleResponse`) e a alteração manda o `If-Match`. Todo
 * campo do request vai explícito (ADR 0014 e 0016): em cada item `unit` e `visibleWhen` vão `null` quando vazios.
 * Um `id` que não é UUID lança `IllegalArgumentException` antes de ir à rede; nenhum `POST` leva `Idempotency-Key`.
 */
@Suppress("TooManyFunctions") // modelos, versões e rotinas na mesma porta (Tasks 2 e 3)
class ChecklistConfigFacade internal constructor(
    private val checklists: ChecklistsApi,
    private val executor: ApiExecutor,
) {
    /** Todos os modelos, ativos e inativos, de qualquer contexto, todas as páginas. */
    suspend fun templates(): List<ChecklistTemplateSummaryResponse> =
        readAll { cursor, limit ->
            val page =
                executor.execute { checklists.listChecklistTemplates(null, null, cursor, limit, it.headers) }.value
            Page(page.items, nextOf(page.nextCursor))
        }

    suspend fun template(id: String): RegistryVersion<ChecklistTemplateResponse> {
        val templateId = uuidOf(id)
        return versionOf(executor.execute { checklists.getChecklistTemplate(templateId, it.headers) })
    }

    suspend fun createTemplate(input: ChecklistTemplateInput): RegistryVersion<ChecklistTemplateResponse> {
        val request =
            CreateChecklistTemplateRequest(
                applicability = Option.Some(input.applicability),
                context = CreateChecklistTemplateRequest.Context.fromSerial(input.context.value),
                name = input.name,
                sections = explicit(input.sections),
            )
        return versionOf(executor.execute { checklists.createChecklistTemplate(request, it.headers) })
    }

    suspend fun updateTemplate(
        id: String,
        etag: String,
        input: ChecklistTemplateInput,
    ): RegistryVersion<ChecklistTemplateResponse> {
        val templateId = uuidOf(id)
        require(etag.isNotBlank()) { "etag inválido" }
        val request = UpdateChecklistTemplateRequest(input.applicability, input.name, explicit(input.sections))
        return versionOf(
            executor.execute { checklists.updateChecklistTemplate(templateId, etag, request, it.headers) },
        )
    }

    suspend fun deactivateTemplate(id: String): ChecklistTemplateResponse {
        val templateId = uuidOf(id)
        return executor.execute { checklists.deactivateChecklistTemplate(templateId, it.headers) }.value
    }

    suspend fun reactivateTemplate(id: String): ChecklistTemplateResponse {
        val templateId = uuidOf(id)
        return executor.execute { checklists.reactivateChecklistTemplate(templateId, it.headers) }.value
    }

    /**
     * Publica o rascunho que se viu: manda o [etag] lido no `If-Match` e devolve a versão nova (não o modelo: quem
     * precisa do `ETag` novo relê o modelo). Sem `Idempotency-Key`.
     */
    suspend fun publishTemplate(
        id: String,
        etag: String,
    ): ChecklistVersionResponse {
        val templateId = uuidOf(id)
        require(etag.isNotBlank()) { "etag inválido" }
        return executor.execute { checklists.publishChecklistTemplate(templateId, etag, it.headers) }.value
    }

    /** As versões publicadas do modelo, da mais nova para a mais antiga, todas as páginas, sem o conteúdo. */
    suspend fun versions(id: String): List<ChecklistVersionSummaryResponse> {
        val templateId = uuidOf(id)
        return readAll { cursor, limit ->
            val page =
                executor
                    .execute { checklists.listChecklistTemplateVersions(templateId, cursor, limit, it.headers) }
                    .value
            Page(page.items, nextOf(page.nextCursor))
        }
    }

    /** O conteúdo congelado da versão [number] do modelo. */
    suspend fun version(
        id: String,
        number: Int,
    ): ChecklistVersionResponse {
        val templateId = uuidOf(id)
        return executor.execute { checklists.getChecklistTemplateVersion(templateId, number, it.headers) }.value
    }

    /** Todas as rotinas, ativas e inativas, todas as páginas. */
    suspend fun routines(): List<ChecklistRoutineResponse> =
        readAll { cursor, limit ->
            val page =
                executor.execute { checklists.listChecklistRoutines(null, cursor, limit, it.headers) }.value
            Page(page.items, nextOf(page.nextCursor))
        }

    suspend fun routine(id: String): RegistryVersion<ChecklistRoutineResponse> {
        val routineId = uuidOf(id)
        return versionOf(executor.execute { checklists.getChecklistRoutine(routineId, it.headers) })
    }

    suspend fun createRoutine(input: ChecklistRoutineInput): RegistryVersion<ChecklistRoutineResponse> {
        val request = requestOf(input)
        return versionOf(executor.execute { checklists.createChecklistRoutine(request, it.headers) })
    }

    suspend fun updateRoutine(
        id: String,
        etag: String,
        input: ChecklistRoutineInput,
    ): RegistryVersion<ChecklistRoutineResponse> {
        val routineId = uuidOf(id)
        require(etag.isNotBlank()) { "etag inválido" }
        val request = requestOf(input)
        return versionOf(
            executor.execute { checklists.updateChecklistRoutine(routineId, etag, request, it.headers) },
        )
    }

    suspend fun deactivateRoutine(id: String): ChecklistRoutineResponse {
        val routineId = uuidOf(id)
        return executor.execute { checklists.deactivateChecklistRoutine(routineId, it.headers) }.value
    }

    suspend fun reactivateRoutine(id: String): ChecklistRoutineResponse {
        val routineId = uuidOf(id)
        return executor.execute { checklists.reactivateChecklistRoutine(routineId, it.headers) }.value
    }

    /** `weekdays` e `location` vão sempre explícitos: lista vazia na diária, `null` sem local (ADR 0014). */
    private fun requestOf(input: ChecklistRoutineInput) =
        ChecklistRoutineRequest(
            departmentId = uuidOf(input.departmentId),
            dueAt = input.dueAt,
            frequency = ChecklistRoutineRequest.Frequency.fromSerial(input.frequency.value),
            location = Option.Some(input.location),
            name = input.name,
            templateId = uuidOf(input.templateId),
            weekdays =
                Option.Some(
                    input.weekdays.map { ChecklistRoutineRequest.WeekdaysItem.fromSerial(it.name) },
                ),
        )

    /** `unit` e `visibleWhen` nunca ficam ausentes: o que não tem valor vai `null` explícito. */
    private fun explicit(sections: List<ChecklistSectionDto>): List<ChecklistSectionDto> =
        sections.map { section -> section.copy(items = section.items.map(::explicit)) }

    private fun explicit(item: ChecklistItemDto): ChecklistItemDto =
        item.copy(
            unit = Option.Some((item.unit as? Option.Some)?.value?.takeIf { it.isNotBlank() }),
            visibleWhen = Option.Some((item.visibleWhen as? Option.Some)?.value),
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
