package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.rooms.HOTEL_ZONE
import com.zeny.desktop.app.rooms.userNamesOf
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.ChecklistAnswer
import com.zeny.desktop.core.facade.ChecklistCompletion
import com.zeny.desktop.core.facade.ChecklistExecutionFilter
import com.zeny.desktop.core.facade.ChecklistExecutionVersion
import com.zeny.desktop.core.facade.FailedItem
import com.zeny.desktop.core.facade.LocationHistoryEntry
import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.core.facade.ReportPeriod
import com.zeny.desktop.core.facade.TemplateCompliance
import com.zeny.desktop.core.facade.UserNames
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse
import com.zeny.desktop.sdk.model.ChecklistExecutionResponse
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse.Status
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import com.zeny.desktop.sdk.model.ChecklistVersionResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import java.time.LocalDate
import kotlin.uuid.Uuid

internal const val ME_ID = "0190c000-0000-7000-8000-000000000001"
internal const val OTHER_ID = "0190c000-0000-7000-8000-000000000002"

internal fun executionId(n: Int): String = "0190d000-0000-7000-8000-" + n.toString().padStart(12, '0')

internal fun templateId(n: Int): String = "0190e000-0000-7000-8000-" + n.toString().padStart(12, '0')

internal fun template(
    n: Int,
    name: String,
    published: Int? = 1,
): ChecklistTemplateSummaryResponse =
    ChecklistTemplateSummaryResponse(
        active = true,
        context = ChecklistTemplateSummaryResponse.Context.OTHER,
        createdAt = "2026-11-20T10:00:00Z",
        hasUnpublishedChanges = false,
        id = Uuid.parse(templateId(n)),
        name = name,
        publishedVersion = published?.let { Option.Some(it) } ?: Option.Undefined,
        updatedAt = "2026-11-20T10:00:00Z",
        version = 1,
    )

@Suppress("LongParameterList") // os campos da execução que os testes variam
internal fun execution(
    n: Int,
    status: Status = Status.IN_PROGRESS,
    template: Int = 1,
    executor: String? = ME_ID,
    businessDate: String? = null,
    candidates: List<String> = emptyList(),
    createdAt: String = "2026-11-27T13:00:00Z",
    version: Long = 1,
): ChecklistExecutionSummaryResponse =
    ChecklistExecutionSummaryResponse(
        businessDate = businessDate?.let { Option.Some(it) } ?: Option.Undefined,
        candidateIds = candidates.map(Uuid::parse),
        context = ChecklistExecutionSummaryResponse.Context.OTHER,
        createdAt = createdAt,
        executorId = executor?.let { Option.Some(Uuid.parse(it)) } ?: Option.Undefined,
        id = Uuid.parse(executionId(n)),
        offline = false,
        status = status,
        templateId = Uuid.parse(templateId(template)),
        updatedAt = createdAt,
        version = version,
    )

/** A execução lida, com a versão do modelo, as respostas e o `ETag`. */
internal fun detail(
    summary: ChecklistExecutionSummaryResponse,
    version: ChecklistVersionResponse?,
    answers: List<ChecklistAnswerResponse> = emptyList(),
    etag: String = "\"1\"",
): ChecklistExecutionVersion =
    ChecklistExecutionVersion(
        ChecklistExecutionResponse(
            answers = answers,
            checklistVersion = version?.let { Option.Some(it) } ?: Option.Undefined,
            execution = summary,
        ),
        etag,
    )

/** A porta falsa da área: as execuções em memória, com a paginação, os erros e as esperas controlados pelo teste. */
@Suppress("TooManyFunctions") // uma função por operação da porta
internal class FakeChecklistsSource : ChecklistsSource {
    val templates = mutableListOf<ChecklistTemplateSummaryResponse>()
    var templatesPageSize = 50
    var templatesError: Exception? = null
    var templateCalls = 0

    val executions = mutableListOf<ChecklistExecutionSummaryResponse>()
    var pageSize = 50
    var executionsError: Exception? = null
    val executionRequests = mutableListOf<Pair<ChecklistExecutionFilter, String?>>()
    var nextExecutions: CompletableDeferred<Unit>? = null

    /** A execução lida por id; sem ela, `404`. */
    val details = mutableMapOf<String, ChecklistExecutionVersion>()
    var executionCalls = 0
    var executionError: Exception? = null

    val starts = mutableListOf<String>()
    var startError: Exception? = null

    /** O resultado do início avulso (a execução nova). */
    var started: ChecklistExecutionVersion? = null

    val assumes = mutableListOf<String>()
    var assumeError: Exception? = null

    /** Cada troca: o `ETag` enviado e as respostas. */
    val replaces = mutableListOf<Pair<String, List<ChecklistAnswer>>>()
    val replaceErrors = ArrayDeque<Exception>()
    var nextReplace: CompletableDeferred<Unit>? = null

    val completes = mutableListOf<String>()

    /** O desfecho preparado da próxima conclusão; sem ele, conclui (ou já concluída, se já estava). */
    val completions = ArrayDeque<ChecklistCompletion>()

    /** A conclusão é feita no servidor, mas a resposta não chega (a rede cai depois). */
    var completeLostAfterCompleting: Exception? = null
    var completeError: Exception? = null
    var nextComplete: CompletableDeferred<Unit>? = null

    val uploads = mutableListOf<String>()
    val downloads = mutableListOf<String>()
    val photos = mutableMapOf<String, ByteArray>()

    var names: UserNames = userNamesOf()
    var businessDayCalls = 0
    var businessDayError: Exception? = null

    /** A conformidade e os itens reprovados de cada período lido; sem resposta preparada, as listas fixas. */
    val complianceRows = mutableListOf<TemplateCompliance>()
    var complianceOf: (ReportPeriod) -> List<TemplateCompliance> = { complianceRows.toList() }
    var complianceError: Exception? = null
    val complianceRequests = mutableListOf<ReportPeriod>()
    var nextCompliance: CompletableDeferred<Unit>? = null

    val failedRows = mutableListOf<FailedItem>()
    var failedOf: (ReportPeriod) -> List<FailedItem> = { failedRows.toList() }
    var failedError: Exception? = null
    val failedRequests = mutableListOf<ReportPeriod>()
    var nextFailed: CompletableDeferred<Unit>? = null

    /** O histórico de cada UH (por id), paginado de [historyPageSize] em [historyPageSize]. */
    val history = mutableMapOf<String, List<LocationHistoryEntry>>()
    var historyPageSize = 50
    var historyError: Exception? = null
    val historyRequests = mutableListOf<Triple<String, ReportPeriod, String?>>()
    var nextHistory: CompletableDeferred<Unit>? = null

    val rooms = mutableListOf<RoomChoice>()
    var roomsError: Exception? = null
    var roomCalls = 0

    override suspend fun templates(cursor: String?): Page<ChecklistTemplateSummaryResponse> {
        templateCalls++
        templatesError?.let { throw it }
        val from = cursor?.toInt() ?: 0
        val to = minOf(from + templatesPageSize, templates.size)
        return Page(templates.subList(from, to).toList(), to.takeIf { it < templates.size }?.toString())
    }

    override suspend fun executions(
        filter: ChecklistExecutionFilter,
        cursor: String?,
    ): Page<ChecklistExecutionSummaryResponse> {
        executionRequests += filter to cursor
        nextExecutions?.let {
            nextExecutions = null
            it.await()
        }
        executionsError?.let { throw it }
        val matching = executions.filter { filter.status == null || it.status.name == filter.status?.name }
        val from = cursor?.toInt() ?: 0
        val to = minOf(from + pageSize, matching.size)
        return Page(matching.subList(from, to).toList(), to.takeIf { it < matching.size }?.toString())
    }

    override suspend fun execution(id: String): ChecklistExecutionVersion {
        executionCalls++
        executionError?.let { throw it }
        return details[id] ?: throw notFound()
    }

    override suspend fun start(templateId: String): ChecklistExecutionVersion {
        starts += templateId
        startError?.let { throw it }
        return checkNotNull(started).also {
            details[
                it.detail.execution.id
                    .toString(),
            ] = it
        }
    }

    override suspend fun startScheduled(id: String): ChecklistExecutionVersion {
        assumes += id
        assumeError?.let { throw it }
        val current = details[id] ?: throw notFound()
        val assumed =
            current.copy(
                detail =
                    current.detail.copy(
                        execution =
                            current.detail.execution.copy(
                                status = Status.IN_PROGRESS,
                                executorId = Option.Some(Uuid.parse(ME_ID)),
                            ),
                    ),
            )
        details[id] = assumed
        return assumed
    }

    override suspend fun replaceAnswers(
        current: ChecklistExecutionVersion,
        answers: List<ChecklistAnswer>,
    ): ChecklistExecutionVersion {
        replaces += current.etag to answers
        nextReplace?.let {
            nextReplace = null
            it.await()
        }
        replaceErrors.removeFirstOrNull()?.let { throw it }
        val id =
            current.detail.execution.id
                .toString()
        val stored = details[id] ?: current
        val etag = "\"${(stored.etag.trim('"').toIntOrNull() ?: 0) + 1}\""
        val items =
            stored.detail.checklistVersion
                .orNull()
                ?.sections
                ?.flatMap { it.items }
                .orEmpty()
        val replaced =
            ChecklistExecutionVersion(
                stored.detail.copy(answers = answers.map { responseOf(it, items) }),
                etag,
            )
        details[id] = replaced
        return replaced
    }

    override suspend fun complete(id: String): ChecklistCompletion {
        completes += id
        nextComplete?.let {
            nextComplete = null
            it.await()
        }
        completeError?.let { throw it }
        return completions.removeFirstOrNull() ?: completeStored(id)
    }

    private fun completeStored(id: String): ChecklistCompletion {
        val stored = details[id] ?: throw notFound()
        if (stored.detail.execution.status == Status.COMPLETED) return ChecklistCompletion.AlreadyCompleted
        val done =
            stored.copy(
                detail = stored.detail.copy(execution = stored.detail.execution.copy(status = Status.COMPLETED)),
            )
        details[id] = done
        completeLostAfterCompleting?.let {
            completeLostAfterCompleting = null
            throw it
        }
        return ChecklistCompletion.Completed(done.detail)
    }

    override suspend fun uploadPhoto(
        photo: PhotoUpload,
        clientFileId: String,
    ): String {
        uploads += clientFileId
        photos[PHOTO_ID] = photo.bytes
        return PHOTO_ID
    }

    override suspend fun downloadPhoto(fileId: String): ByteArray {
        downloads += fileId
        return photos[fileId] ?: throw notFound()
    }

    override suspend fun userNames(): UserNames = names

    override suspend fun compliance(period: ReportPeriod): List<TemplateCompliance> {
        complianceRequests += period
        nextCompliance?.let {
            nextCompliance = null
            it.await()
        }
        complianceError?.let { throw it }
        return complianceOf(period)
    }

    override suspend fun failedItems(period: ReportPeriod): List<FailedItem> {
        failedRequests += period
        nextFailed?.let {
            nextFailed = null
            it.await()
        }
        failedError?.let { throw it }
        return failedOf(period)
    }

    override suspend fun locationHistory(
        roomId: String,
        period: ReportPeriod,
        cursor: String?,
    ): Page<LocationHistoryEntry> {
        historyRequests += Triple(roomId, period, cursor)
        nextHistory?.let {
            nextHistory = null
            it.await()
        }
        historyError?.let { throw it }
        val entries = history[roomId].orEmpty()
        val from = cursor?.toInt() ?: 0
        val to = minOf(from + historyPageSize, entries.size)
        return Page(entries.subList(from, to).toList(), to.takeIf { it < entries.size }?.toString())
    }

    override suspend fun rooms(): List<RoomChoice> {
        roomCalls++
        roomsError?.let { throw it }
        return rooms.toList()
    }

    override suspend fun businessDay(): BusinessDay {
        businessDayCalls++
        businessDayError?.let { throw it }
        return BusinessDay(BusinessDate(LocalDate.of(2026, 11, 27)), HOTEL_ZONE)
    }

    /** Põe a execução na lista e a sua leitura. */
    fun put(version: ChecklistExecutionVersion) {
        val summary = version.detail.execution
        executions.removeAll { it.id == summary.id }
        executions += summary
        details[summary.id.toString()] = version
    }

    private fun notFound() = ApiError.Problem(404, "CHECKLIST_EXECUTION_NOT_FOUND", null, emptyList())
}

/** A resposta como o servidor a devolve depois do `PUT`, com o tipo do item da versão. */
private fun responseOf(
    answer: ChecklistAnswer,
    items: List<ChecklistItemDto>,
): ChecklistAnswerResponse {
    val type = items.firstOrNull { it.key == answer.itemKey }?.type ?: ChecklistItemDto.Type.TEXT
    return answer(
        key = answer.itemKey,
        type = ChecklistAnswerResponse.ItemType.fromSerial(type.name),
        check = answer.check?.let { ChecklistAnswerResponse.Check.fromSerial(it.name) },
        quantity = answer.quantity?.toDouble(),
        number = answer.number?.toDouble(),
        text = answer.text,
        choice = answer.choice,
        choices = answer.choices.orEmpty(),
        photoFileId = answer.photoFileId,
        note = answer.note,
    )
}

private fun <T> Option<T?>.orNull(): T? = (this as? Option.Some)?.value
