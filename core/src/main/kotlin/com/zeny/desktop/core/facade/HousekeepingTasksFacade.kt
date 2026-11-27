package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.parseApiInstant
import com.zeny.desktop.sdk.client.HousekeepingApi
import com.zeny.desktop.sdk.client.RoomsApi
import com.zeny.desktop.sdk.model.HousekeepingTaskResponse
import de.quati.kotlin.util.Option
import java.time.Instant
import kotlin.uuid.Uuid

/** Maior página que o contrato aceita: os tipos de limpeza e as áreas vêm inteiros, com o mínimo de idas. */
private const val CATALOG_PAGE_SIZE = 200

/** A versão no `ETag` forte do servidor: `"7"`. */
private val STRONG_VERSION_TAG = Regex("^\"(\\d{1,19})\"$")

/**
 * Uma tarefa de governança: numa UH ([roomId]) ou numa área comum ([areaId]), um dos dois. [status], [source] e
 * [refusalReason] são enums extensíveis do contrato, como o servidor os manda. [version] é a do `ETag`: nula nas
 * linhas da lista (o contrato não tem versão por item), a do `ETag` na leitura por id. As observações ([notes]) ficam
 * fora do `toString`.
 */
data class HousekeepingTask(
    val id: String,
    val date: BusinessDate,
    val roomId: String?,
    val areaId: String?,
    val cleaningTypeId: String,
    val status: String,
    val source: String,
    val priority: Int,
    val credits: Int,
    val arrivalExpected: Boolean,
    val assignedEmployeeId: String?,
    val assignmentPosition: Int?,
    val notes: String?,
    val refusalReason: String?,
    val hasConflict: Boolean,
    val createdAt: Instant,
    val startedAt: Instant?,
    val finishedAt: Instant?,
    val version: Long?,
) {
    override fun toString(): String =
        "HousekeepingTask(id=$id, date=${date.toApi()}, status=$status, source=$source, version=$version)"
}

/** Um tipo de limpeza; [key] é a chave da carga inicial (nula nos criados à mão). */
data class CleaningType(
    val id: String,
    val name: String,
    val key: String?,
    val active: Boolean,
)

/** Uma área comum (lobby, piscina…), pelo nome. */
data class CommonArea(
    val id: String,
    val name: String,
    val active: Boolean,
)

/**
 * As tarefas de governança de uma data (`housekeeping.tasks.read`), uma tarefa com a versão do `ETag`, os tipos de
 * limpeza (`housekeeping.config.read`) e as áreas comuns (`rooms.registry.read`). Datas e instantes fora do contrato
 * são `IncompatibleResponse`, sem o valor na mensagem; um id que não é UUID também (vem do servidor: a lista ou o
 * tópico).
 */
class HousekeepingTasksFacade internal constructor(
    private val housekeeping: HousekeepingApi,
    private val rooms: RoomsApi,
    private val executor: ApiExecutor,
) {
    /**
     * Uma página das tarefas de [date] (enviada sempre explícita), na ordem do servidor: primeiro as UHs com chegada
     * prevista, depois por prioridade e id. As linhas vêm com [HousekeepingTask.version] nula.
     */
    suspend fun tasksOf(
        date: BusinessDate,
        cursor: String?,
        limit: Int,
    ): Page<HousekeepingTask> {
        val page =
            executor
                .execute {
                    housekeeping.listHousekeepingTasks(
                        date = date.toApi(),
                        cursor = cursor,
                        limit = limit,
                        block = it.headers,
                    )
                }.value
        return Page(page.items.map { taskOf(it, null) }, page.nextCursor.textOrNull())
    }

    /** A tarefa [id] com a versão do `ETag`; inexistente: `404 HOUSEKEEPING_TASK_NOT_FOUND`. */
    suspend fun task(id: String): HousekeepingTask {
        val uuid = uuidOf(id)
        return versioned(executor.execute { housekeeping.getHousekeepingTask(uuid, it.headers) })
    }

    /** Todos os tipos de limpeza, ativos e inativos, na ordem do servidor (de código). */
    suspend fun cleaningTypes(): List<CleaningType> =
        allPages { cursor, limit ->
            val page =
                executor
                    .execute { housekeeping.listCleaningTypes(cursor = cursor, limit = limit, block = it.headers) }
                    .value
            Page(
                page.items.map { CleaningType(it.id.toString(), it.name, it.key.textOrNull(), it.active) },
                page.nextCursor.textOrNull(),
            )
        }

    /** Todas as áreas comuns, ativas e inativas, na ordem do servidor (de nome). */
    suspend fun areas(): List<CommonArea> =
        allPages { cursor, limit ->
            val page =
                executor.execute { rooms.listAreas(cursor = cursor, limit = limit, block = it.headers) }.value
            Page(page.items.map { CommonArea(it.id.toString(), it.name, it.active) }, page.nextCursor.textOrNull())
        }

    private fun versioned(response: ApiResponse<HousekeepingTaskResponse>): HousekeepingTask {
        val version =
            response.etag
                ?.let { STRONG_VERSION_TAG.matchEntire(it.trim()) }
                ?.groupValues
                ?.get(1)
                ?.toLongOrNull()
                ?: throw unreadable("sem a versão no ETag")
        return taskOf(response.value, version)
    }
}

private fun taskOf(
    it: HousekeepingTaskResponse,
    version: Long?,
) = HousekeepingTask(
    id = it.id.toString(),
    date = dateOf(it.date),
    roomId = it.roomId.orNull()?.toString(),
    areaId = it.areaId.orNull()?.toString(),
    cleaningTypeId = it.cleaningTypeId.toString(),
    status = it.status,
    source = it.source,
    priority = it.priority,
    credits = it.credits,
    arrivalExpected = it.arrivalExpected,
    assignedEmployeeId = it.assignedEmployeeId.orNull()?.toString(),
    assignmentPosition = it.assignmentPosition.orNull(),
    notes = it.notes.orNull(),
    refusalReason = it.refusalReason.orNull(),
    hasConflict = it.hasConflict,
    createdAt = instantOf(it.createdAt),
    startedAt = it.startedAt.orNull()?.let(::instantOf),
    finishedAt = it.finishedAt.orNull()?.let(::instantOf),
    version = version,
)

private fun dateOf(text: String): BusinessDate =
    try {
        BusinessDate.parse(text)
    } catch (_: IllegalArgumentException) {
        throw unreadable("data ilegível")
    }

private fun instantOf(text: String): Instant =
    try {
        parseApiInstant(text)
    } catch (_: IllegalArgumentException) {
        throw unreadable("instante ilegível")
    }

private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw unreadable("id de tarefa inválido")

/** Fora do contrato, sem o valor na mensagem. */
private fun unreadable(what: String) =
    ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException(what)))

private fun <T> Option<T?>.orNull(): T? = (this as? Option.Some)?.value

private fun Option<String?>.textOrNull(): String? = orNull()?.takeIf { it.isNotBlank() }

private suspend fun <I> allPages(fetch: suspend (cursor: String?, limit: Int) -> Page<I>): List<I> {
    val pager = CursorPager(CATALOG_PAGE_SIZE, fetch)
    val all = mutableListOf<I>()
    while (pager.hasMore) all += pager.next()
    return all
}
