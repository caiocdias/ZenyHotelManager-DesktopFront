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
import com.zeny.desktop.sdk.model.HousekeepingTaskActionResponse
import com.zeny.desktop.sdk.model.HousekeepingTaskRequest
import com.zeny.desktop.sdk.model.HousekeepingTaskResponse
import de.quati.kotlin.util.Option
import java.time.Instant
import kotlin.uuid.Uuid

/** Maior página que o contrato aceita: os tipos de limpeza e as áreas vêm inteiros, com o mínimo de idas. */
private const val CATALOG_PAGE_SIZE = 200

/** O limite das observações da avulsa no contrato. */
private const val MAX_NOTES = 500

/** A versão no `ETag` forte do servidor: `"7"`. */
private val STRONG_VERSION_TAG = Regex("^\"(\\d{1,19})\"$")

/**
 * Uma tarefa de governança: numa UH ([roomId]) ou numa área comum ([areaId]), um dos dois. [status], [source] e
 * [refusalReason] são enums extensíveis do contrato, como o servidor os manda. [version] é a do `ETag`: nula nas
 * linhas da lista (o contrato não tem versão por item), a do `ETag` na leitura por id. As observações ([notes]) ficam
 * fora do `toString`. [checklistExecutionId] é o checklist de limpeza aberto no início; [rejectedItems], as chaves dos
 * itens reprovados na última inspeção (a resposta das ações não as traz: ficam vazias nela).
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
    val checklistExecutionId: String? = null,
    val rejectedItems: List<String> = emptyList(),
) {
    override fun toString(): String =
        "HousekeepingTask(id=$id, date=${date.toApi()}, status=$status, source=$source, version=$version)"
}

/**
 * O pedido de uma tarefa avulsa: o tipo de limpeza, a UH ([roomId]) ou a área ([areaId]) — exatamente um —, a [date]
 * (sempre explícita) e as observações ([notes], fora do `toString`).
 */
data class TaskRequest(
    val cleaningTypeId: String,
    val roomId: String?,
    val areaId: String?,
    val date: BusinessDate,
    val notes: String?,
) {
    override fun toString(): String =
        "TaskRequest(cleaningTypeId=$cleaningTypeId, roomId=$roomId, areaId=$areaId, date=${date.toApi()})"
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

    /**
     * Pede a tarefa avulsa (`housekeeping.tasks.request`), sem `Idempotency-Key` (o contrato não tem; o `409
     * HOUSEKEEPING_TASK_ALREADY_EXISTS` impede a duplicata), e devolve a tarefa criada com a versão do `ETag`. A
     * `date` vai sempre explícita e as observações aparadas, ausentes quando vazias. Os dois locais ou nenhum, id que
     * não é UUID e observações acima de 500 caracteres lançam [LocalValidationException] antes da rede, sem o valor na
     * mensagem.
     */
    suspend fun request(input: TaskRequest): HousekeepingTask {
        if ((input.roomId == null) == (input.areaId == null)) {
            throw LocalValidationException("escolha a UH ou a área, só uma")
        }
        val notes = input.notes?.trim()?.takeIf { it.isNotEmpty() }
        if (notes != null && notes.length > MAX_NOTES) {
            throw LocalValidationException("observações acima de $MAX_NOTES caracteres")
        }
        val body =
            HousekeepingTaskRequest(
                cleaningTypeId = requestIdOf(input.cleaningTypeId, "tipo de limpeza"),
                roomId = input.roomId?.let { Option.Some(requestIdOf(it, "UH")) } ?: Option.Undefined,
                areaId = input.areaId?.let { Option.Some(requestIdOf(it, "área")) } ?: Option.Undefined,
                date = Option.Some(input.date.toApi()),
                notes = notes?.let { Option.Some(it) } ?: Option.Undefined,
            )
        return versioned(executor.execute { housekeeping.requestHousekeepingTask(body, it.headers) })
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

    private fun versioned(response: ApiResponse<HousekeepingTaskResponse>): HousekeepingTask =
        taskOf(response.value, versionOf(response.etag))
}

/** A versão do `ETag` forte (`"7"`); ausente, fraco ou ilegível é `IncompatibleResponse`, sem o valor na mensagem. */
internal fun versionOf(etag: String?): Long =
    etag
        ?.let { STRONG_VERSION_TAG.matchEntire(it.trim()) }
        ?.groupValues
        ?.get(1)
        ?.toLongOrNull()
        ?: throw unreadable("sem a versão no ETag")

/** A tarefa da resposta das ações: sem `notes` e sem os itens reprovados (o contrato não os traz nela). */
internal fun actionTaskOf(
    it: HousekeepingTaskActionResponse,
    version: Long,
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
    notes = null,
    refusalReason = it.refusalReason.orNull(),
    hasConflict = it.hasConflict,
    createdAt = instantOf(it.createdAt),
    startedAt = it.startedAt.orNull()?.let(::instantOf),
    finishedAt = it.finishedAt.orNull()?.let(::instantOf),
    version = version,
    checklistExecutionId = it.checklistExecutionId.orNull()?.toString(),
)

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
    checklistExecutionId = it.checklistExecutionId.orNull()?.toString(),
    rejectedItems = it.rejectedItems,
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

/** Um id do pedido (vem da tela): fora de UUID é recusa local, sem o valor na mensagem. */
private fun requestIdOf(
    id: String,
    what: String,
): Uuid = Uuid.parseOrNull(id) ?: throw LocalValidationException("id de $what inválido")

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
