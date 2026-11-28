package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.RoomsApi
import com.zeny.desktop.sdk.model.AreaRequest
import com.zeny.desktop.sdk.model.AreaResponse
import com.zeny.desktop.sdk.model.RoomFeatureRequest
import com.zeny.desktop.sdk.model.RoomFeatureResponse
import com.zeny.desktop.sdk.model.RoomRequest
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.RoomTypeRequest
import com.zeny.desktop.sdk.model.RoomTypeResponse
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

/** Maior página que o contrato aceita: as listas vêm inteiras, com o mínimo de idas ao servidor. */
private const val REGISTRY_PAGE_SIZE = 200

/** Um cadastro com o `ETag` da leitura ou da escrita, que a alteração devolve no `If-Match`. */
data class RegistryVersion<T>(
    val value: T,
    val etag: String,
)

/** A UH que a tela envia; [floor] e [notes] vazios são `null` e vão `null` explícito. */
data class RoomInput(
    val number: String,
    val roomTypeId: String,
    val featureIds: List<String>,
    val floor: String?,
    val notes: String?,
)

/** O tipo de UH que a tela envia; [featureIds] e [displayOrder] vão sempre explícitos. */
data class RoomTypeInput(
    val code: String,
    val name: String,
    val description: String?,
    val bedSetup: String?,
    val displayOrder: Int,
    val featureIds: List<String>,
    val standardAdults: Int,
    val standardChildren: Int,
    val maxAdults: Int,
    val maxChildren: Int,
)

/** A área comum que a tela envia; [kind] é o valor do contrato (`LOBBY`, `POOL`...). */
data class AreaInput(
    val name: String,
    val kind: String,
    val description: String?,
)

/** A característica de UH que a tela envia. */
data class RoomFeatureInput(
    val code: String,
    val name: String,
)

/**
 * O cadastro de UHs, tipos de UH, áreas comuns e características (`/rooms`, `/room-types`, `/areas`,
 * `/room-features`). As listas vêm inteiras, com ativos e inativos. Leitura, criação e alteração devolvem o valor com o
 * `ETag` (sem ele, `IncompatibleResponse`); a alteração manda o `If-Match` e todo campo do DTO, os de lista e de
 * ordem sempre explícitos e o opcional vazio como `null` explícito (ADR 0014 e ADR 0016). Desativar e reativar
 * devolvem o novo estado. Um `id` que não é UUID lança `IllegalArgumentException` antes de ir à rede; nenhum `POST`
 * leva `Idempotency-Key`.
 */
@Suppress("TooManyFunctions") // seis operações por cadastro, em quatro cadastros
class RoomRegistryFacade internal constructor(
    private val rooms: RoomsApi,
    private val executor: ApiExecutor,
) {
    suspend fun rooms(): List<RoomResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { rooms.listRooms(null, null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    suspend fun room(id: String): RegistryVersion<RoomResponse> {
        val roomId = uuidOf(id)
        return versionOf(executor.execute { rooms.getRoom(roomId, it.headers) })
    }

    suspend fun createRoom(input: RoomInput): RegistryVersion<RoomResponse> {
        val request = requestOf(input)
        return versionOf(executor.execute { rooms.createRoom(request, it.headers) })
    }

    suspend fun updateRoom(
        id: String,
        input: RoomInput,
        etag: String,
    ): RegistryVersion<RoomResponse> {
        val roomId = uuidOf(id)
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { rooms.updateRoom(roomId, etag, request, it.headers) })
    }

    suspend fun deactivateRoom(id: String): RoomResponse {
        val roomId = uuidOf(id)
        return executor.execute { rooms.deactivateRoom(roomId, it.headers) }.value
    }

    suspend fun reactivateRoom(id: String): RoomResponse {
        val roomId = uuidOf(id)
        return executor.execute { rooms.reactivateRoom(roomId, it.headers) }.value
    }

    suspend fun roomTypes(): List<RoomTypeResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { rooms.listRoomTypes(null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    suspend fun roomType(id: String): RegistryVersion<RoomTypeResponse> {
        val typeId = uuidOf(id)
        return versionOf(executor.execute { rooms.getRoomType(typeId, it.headers) })
    }

    suspend fun createRoomType(input: RoomTypeInput): RegistryVersion<RoomTypeResponse> {
        val request = requestOf(input)
        return versionOf(executor.execute { rooms.createRoomType(request, it.headers) })
    }

    suspend fun updateRoomType(
        id: String,
        input: RoomTypeInput,
        etag: String,
    ): RegistryVersion<RoomTypeResponse> {
        val typeId = uuidOf(id)
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { rooms.updateRoomType(typeId, etag, request, it.headers) })
    }

    suspend fun deactivateRoomType(id: String): RoomTypeResponse {
        val typeId = uuidOf(id)
        return executor.execute { rooms.deactivateRoomType(typeId, it.headers) }.value
    }

    suspend fun reactivateRoomType(id: String): RoomTypeResponse {
        val typeId = uuidOf(id)
        return executor.execute { rooms.reactivateRoomType(typeId, it.headers) }.value
    }

    suspend fun areas(): List<AreaResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { rooms.listAreas(null, null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    suspend fun area(id: String): RegistryVersion<AreaResponse> {
        val areaId = uuidOf(id)
        return versionOf(executor.execute { rooms.getArea(areaId, it.headers) })
    }

    suspend fun createArea(input: AreaInput): RegistryVersion<AreaResponse> {
        val request = requestOf(input)
        return versionOf(executor.execute { rooms.createArea(request, it.headers) })
    }

    suspend fun updateArea(
        id: String,
        input: AreaInput,
        etag: String,
    ): RegistryVersion<AreaResponse> {
        val areaId = uuidOf(id)
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { rooms.updateArea(areaId, etag, request, it.headers) })
    }

    suspend fun deactivateArea(id: String): AreaResponse {
        val areaId = uuidOf(id)
        return executor.execute { rooms.deactivateArea(areaId, it.headers) }.value
    }

    suspend fun reactivateArea(id: String): AreaResponse {
        val areaId = uuidOf(id)
        return executor.execute { rooms.reactivateArea(areaId, it.headers) }.value
    }

    suspend fun features(): List<RoomFeatureResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { rooms.listRoomFeatures(null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    suspend fun feature(id: String): RegistryVersion<RoomFeatureResponse> {
        val featureId = uuidOf(id)
        return versionOf(executor.execute { rooms.getRoomFeature(featureId, it.headers) })
    }

    suspend fun createFeature(input: RoomFeatureInput): RegistryVersion<RoomFeatureResponse> {
        val request = RoomFeatureRequest(code = input.code, name = input.name)
        return versionOf(executor.execute { rooms.createRoomFeature(request, it.headers) })
    }

    suspend fun updateFeature(
        id: String,
        input: RoomFeatureInput,
        etag: String,
    ): RegistryVersion<RoomFeatureResponse> {
        val featureId = uuidOf(id)
        val request = RoomFeatureRequest(code = input.code, name = input.name)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { rooms.updateRoomFeature(featureId, etag, request, it.headers) })
    }

    suspend fun deactivateFeature(id: String): RoomFeatureResponse {
        val featureId = uuidOf(id)
        return executor.execute { rooms.deactivateRoomFeature(featureId, it.headers) }.value
    }

    suspend fun reactivateFeature(id: String): RoomFeatureResponse {
        val featureId = uuidOf(id)
        return executor.execute { rooms.reactivateRoomFeature(featureId, it.headers) }.value
    }

    private fun requestOf(input: RoomInput) =
        RoomRequest(
            featureIds = Option.Some(input.featureIds.map(::uuidOf)),
            floor = Option.Some(input.floor),
            notes = Option.Some(input.notes),
            number = input.number,
            roomTypeId = uuidOf(input.roomTypeId),
        )

    private fun requestOf(input: RoomTypeInput) =
        RoomTypeRequest(
            bedSetup = Option.Some(input.bedSetup),
            code = input.code,
            description = Option.Some(input.description),
            displayOrder = Option.Some(input.displayOrder),
            featureIds = Option.Some(input.featureIds.map(::uuidOf)),
            maxAdults = input.maxAdults,
            maxChildren = input.maxChildren,
            name = input.name,
            standardAdults = input.standardAdults,
            standardChildren = input.standardChildren,
        )

    private fun requestOf(input: AreaInput): AreaRequest {
        val kind =
            AreaRequest.Kind.fromSerialOrNull(input.kind) ?: throw LocalValidationException("tipo de área inválido")
        return AreaRequest(description = Option.Some(input.description), kind = kind, name = input.name)
    }

    private fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T> {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return RegistryVersion(response.value, etag)
    }

    private suspend fun <I> readAll(fetch: suspend (cursor: String?, limit: Int) -> Page<I>): List<I> {
        val pager = CursorPager(REGISTRY_PAGE_SIZE, fetch)
        val all = mutableListOf<I>()
        while (pager.hasMore) all += pager.next()
        return all
    }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")

    private fun Option<String?>.valueOrNull(): String? = (this as? Option.Some)?.value?.takeIf { it.isNotBlank() }
}
