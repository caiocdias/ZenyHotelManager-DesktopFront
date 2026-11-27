package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.CommonArea
import com.zeny.desktop.core.facade.LostAndFoundItem
import com.zeny.desktop.core.facade.LostAndFoundRequest
import com.zeny.desktop.core.http.Page
import kotlinx.coroutines.CompletableDeferred
import java.time.Instant
import java.time.ZoneId

internal const val OCCURRENCES_REPORT = "housekeeping.occurrences.report"
internal const val LOSTFOUND_MANAGE = "housekeeping.lostfound.manage"

internal const val ITEM_A = "0190f000-0000-7000-8000-0000000aa001"
internal const val ITEM_B = "0190f000-0000-7000-8000-0000000aa002"
internal const val REGISTERED = "0190f000-0000-7000-8000-0000000aa0ff"
internal const val WATCH = "Relógio dourado SIGILO"
internal const val LOCKER = "Armário 3 SIGILO"
internal const val RECEIVER = "Fulano SIGILO"
internal const val DISPOSAL = "Prazo vencido SIGILO"

/** 13:00Z é 10:00 em São Paulo. */
internal val FOUND: Instant = Instant.parse("2026-11-20T13:00:00Z")

/** Quem gere os achados (a Governanta do servidor): registra, gere e lê as UHs e as áreas. */
internal val LF_MANAGER = setOf(OCCURRENCES_REPORT, LOSTFOUND_MANAGE, STATUS_READ, REGISTRY_READ)

/** Quem só registra (e vê os próprios): sem gerir. */
internal val LF_REPORTER = setOf(OCCURRENCES_REPORT, STATUS_READ, REGISTRY_READ)

@Suppress("LongParameterList") // os campos do achado que os testes variam
internal fun lfItem(
    id: String = ITEM_A,
    room: String? = ROOM_101,
    area: String? = null,
    description: String = WATCH,
    storage: String? = LOCKER,
    status: String = "STORED",
    source: String = "MANUAL",
    expired: Boolean = false,
    returnedTo: String? = null,
    reason: String? = null,
    version: Long? = null,
) = LostAndFoundItem(
    id = id,
    roomId = room,
    areaId = area,
    description = description,
    storagePlace = storage,
    status = status,
    source = source,
    expired = expired,
    foundAt = FOUND,
    returnedTo = returnedTo,
    disposalReason = reason,
    resolvedAt = null,
    version = version,
)

/**
 * A porta das ocorrências num teste, como o servidor: as páginas por filtro e cursor, o item por id com a versão
 * ([byId]), o registro (volta `STORED`, `MANUAL`, com o id [REGISTERED]) e as ações, que conferem a versão (`412`), a
 * situação (`409 …_TRANSITION_NOT_ALLOWED`) e o prazo (`409 …_NOT_EXPIRED`) e sobem a versão. As escritas "presas"
 * esperam o teste completar; [writeFailure] responde no lugar do servidor.
 */
@Suppress("TooManyFunctions") // uma operação por leitura e escrita da porta
internal class FakeOccurrencesSource : OccurrencesSource {
    var zone: ZoneId? = SAO_PAULO

    /** As páginas pelo filtro (`expired`) e pelo cursor pedidos (nulo: a primeira). */
    val pages = mutableMapOf<Pair<Boolean?, String?>, Page<LostAndFoundItem>>()

    /** O item por id, como a leitura por id o devolve (com a versão do `ETag`). */
    val byId = mutableMapOf<String, LostAndFoundItem>()

    val heldWrites = ArrayDeque<CompletableDeferred<Unit>>()
    val heldReads = ArrayDeque<CompletableDeferred<Unit>>()

    var itemsFailure: Exception? = null
    var itemFailure: Exception? = null
    var writeFailure: Exception? = null
    var registerFailure: Exception? = null

    var areas = listOf(CommonArea(LOBBY, "Lobby", true), CommonArea(CLOSED_AREA, "Academia", false))
    var rooms = mapOf(ROOM_205 to "205", ROOM_101 to "101")

    val listRequests = mutableListOf<Pair<Boolean?, String?>>()
    val itemRequests = mutableListOf<String>()
    val registers = mutableListOf<LostAndFoundRequest>()
    val writes = mutableListOf<String>()
    var roomsRequests = 0
    var areasRequests = 0

    override suspend fun items(
        expired: Boolean?,
        cursor: String?,
        limit: Int,
    ): Page<LostAndFoundItem> {
        listRequests += expired to cursor
        itemsFailure?.let { throw it }
        return pages[expired to cursor] ?: Page(emptyList(), null)
    }

    override suspend fun item(id: String): LostAndFoundItem {
        itemRequests += id
        heldReads.removeFirstOrNull()?.await()
        itemFailure?.let { throw it }
        return byId[id] ?: throw ApiError.Problem(404, "HOUSEKEEPING_LOST_FOUND_NOT_FOUND", null, emptyList())
    }

    override suspend fun register(input: LostAndFoundRequest): LostAndFoundItem {
        registers += input
        heldWrites.removeFirstOrNull()?.await()
        registerFailure?.let { throw it }
        val created =
            lfItem(
                REGISTERED,
                room = input.roomId,
                area = input.areaId,
                description = input.description,
                storage = input.storagePlace,
                version = 1,
            )
        return created.also { byId[it.id] = it }
    }

    override suspend fun changeStoragePlace(
        id: String,
        version: Long,
        storagePlace: String,
    ): LostAndFoundItem = write("storage $id v=$version", id, version) { it.copy(storagePlace = storagePlace) }

    override suspend fun returnItem(
        id: String,
        version: Long,
        returnedTo: String,
    ): LostAndFoundItem =
        write("return $id v=$version", id, version) { it.copy(status = "RETURNED", returnedTo = returnedTo) }

    override suspend fun discard(
        id: String,
        version: Long,
        reason: String,
    ): LostAndFoundItem =
        write("discard $id v=$version", id, version, needsExpiry = true) {
            it.copy(status = "DISCARDED", expired = false, disposalReason = reason)
        }

    override suspend fun donate(
        id: String,
        version: Long,
        reason: String,
    ): LostAndFoundItem =
        write("donate $id v=$version", id, version, needsExpiry = true) {
            it.copy(status = "DONATED", expired = false, disposalReason = reason)
        }

    override suspend fun roomNumbers(): Map<String, String> {
        roomsRequests++
        return rooms
    }

    override suspend fun areas(): List<CommonArea> {
        areasRequests++
        return areas
    }

    override suspend fun businessDay(): BusinessDay = BusinessDay(day(27), zone)

    private suspend fun write(
        call: String,
        id: String,
        version: Long,
        needsExpiry: Boolean = false,
        next: (LostAndFoundItem) -> LostAndFoundItem,
    ): LostAndFoundItem {
        writes += call
        heldWrites.removeFirstOrNull()?.await()
        val current = byId[id]
        val refusal =
            when {
                writeFailure != null -> writeFailure
                current == null -> ApiError.Problem(404, "HOUSEKEEPING_LOST_FOUND_NOT_FOUND", null, emptyList())
                version != current.version -> ApiError.PreconditionFailed(null)
                current.status != "STORED" -> conflict("HOUSEKEEPING_LOST_FOUND_TRANSITION_NOT_ALLOWED")
                needsExpiry && !current.expired -> conflict("HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED")
                else -> null
            }
        refusal?.let { throw it }
        checkNotNull(current)
        return next(current).copy(version = (current.version ?: 0) + 1).also { byId[id] = it }
    }

    private fun conflict(code: String) = ApiError.Problem(409, code, null, emptyList())
}
