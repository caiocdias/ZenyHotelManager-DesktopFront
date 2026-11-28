package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.AreaInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoomFeatureInput
import com.zeny.desktop.core.facade.RoomInput
import com.zeny.desktop.core.facade.RoomTypeInput
import com.zeny.desktop.sdk.model.AreaResponse
import com.zeny.desktop.sdk.model.RoomFeatureResponse
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlin.uuid.Uuid

internal const val FEATURE_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
internal const val FEATURE_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e02"
internal const val FEATURE_3 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e03"
internal const val AREA_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
internal const val AREA_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a02"
internal const val AREA_3 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a03"
internal const val TYPE_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
internal const val TYPE_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
internal const val TYPE_3 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c03"
private const val STAMP = "2026-11-12T10:00:00Z"

internal fun featureResponse(
    id: String = FEATURE_1,
    code: String = "VISTA",
    name: String = "Vista",
    active: Boolean = true,
    key: RoomFeatureResponse.Key? = null,
) = RoomFeatureResponse(
    active = active,
    code = code,
    createdAt = STAMP,
    id = Uuid.parse(id),
    key = Option.Some(key),
    name = name,
    updatedAt = STAMP,
)

internal fun areaResponse(
    id: String = AREA_1,
    name: String = "Piscina",
    kind: AreaResponse.Kind = AreaResponse.Kind.POOL,
    description: String? = null,
    active: Boolean = true,
) = AreaResponse(
    active = active,
    createdAt = STAMP,
    description = Option.Some(description),
    id = Uuid.parse(id),
    kind = kind,
    name = name,
    updatedAt = STAMP,
)

@Suppress("LongParameterList") // um parâmetro por campo do tipo
internal fun roomTypeResponse(
    id: String = TYPE_1,
    code: String = "STD",
    name: String = "Standard",
    active: Boolean = true,
    displayOrder: Int = 10,
    featureIds: List<String> = emptyList(),
    description: String? = "Quarto simples",
    bedSetup: String? = "1 casal",
) = RoomTypeResponse(
    active = active,
    bedSetup = Option.Some(bedSetup),
    code = code,
    createdAt = STAMP,
    description = Option.Some(description),
    displayOrder = displayOrder,
    featureIds = featureIds.map(Uuid::parse),
    id = Uuid.parse(id),
    maxAdults = 3,
    maxChildren = 1,
    name = name,
    standardAdults = 2,
    standardChildren = 0,
    updatedAt = STAMP,
)

internal const val ROOM_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
internal const val ROOM_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"
internal const val ROOM_3 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d03"

@Suppress("LongParameterList") // um parâmetro por campo da UH
internal fun roomResponse(
    id: String = ROOM_1,
    number: String = "101",
    typeId: String = TYPE_1,
    featureIds: List<String> = emptyList(),
    floor: String? = "1º andar",
    notes: String? = "Perto do elevador",
    active: Boolean = true,
) = RoomResponse(
    active = active,
    createdAt = STAMP,
    featureIds = featureIds.map(Uuid::parse),
    floor = Option.Some(floor),
    id = Uuid.parse(id),
    notes = Option.Some(notes),
    number = number,
    roomTypeId = Uuid.parse(typeId),
    updatedAt = STAMP,
)

/** A fonte falsa do cadastro de UHs. */
@Suppress("TooManyFunctions") // uma operação por método da interface
internal class FakeRoomRegistrySource : RoomRegistrySource {
    val features = mutableListOf(featureResponse(), featureResponse(FEATURE_2, "ACESSO", "Acessível"))
    val areas = mutableListOf(areaResponse(), areaResponse(AREA_2, "Cozinha", AreaResponse.Kind.KITCHEN))

    var featureReads = 0
    var areaReads = 0
    val featureOneReads = mutableListOf<String>()
    val areaOneReads = mutableListOf<String>()
    val featureCreates = mutableListOf<RoomFeatureInput>()
    val featureUpdates = mutableListOf<Triple<String, RoomFeatureInput, String>>()
    val areaCreates = mutableListOf<AreaInput>()
    val areaUpdates = mutableListOf<Triple<String, AreaInput, String>>()
    val toggles = mutableListOf<String>()

    val types = mutableListOf(roomTypeResponse(), roomTypeResponse(TYPE_2, "LUX", "Luxo", displayOrder = 20))
    var typeReads = 0
    val typeOneReads = mutableListOf<String>()
    val typeCreates = mutableListOf<RoomTypeInput>()
    val typeUpdates = mutableListOf<Triple<String, RoomTypeInput, String>>()

    val rooms = mutableListOf(roomResponse(), roomResponse(ROOM_2, "102", TYPE_2, floor = null, notes = null))
    var roomReads = 0
    val roomOneReads = mutableListOf<String>()
    val roomCreates = mutableListOf<RoomInput>()
    val roomUpdates = mutableListOf<Triple<String, RoomInput, String>>()

    /** Com valor, a criação espera por ele (para provar o que sai enquanto ela voa). */
    var createGate: CompletableDeferred<Unit>? = null
    var failWith: Exception? = null

    /** Com valor, a leitura de um item (`GET /{id}`) espera por ele. */
    var oneGate: CompletableDeferred<Unit>? = null

    /** Com valor, a lista de características falha. */
    var featuresFail: Exception? = null

    private fun failIfAsked() {
        failWith?.let { throw it }
    }

    override suspend fun features(): List<RoomFeatureResponse> {
        featureReads++
        featuresFail?.let { throw it }
        return features.toList()
    }

    override suspend fun feature(id: String): RegistryVersion<RoomFeatureResponse> {
        featureOneReads += id
        oneGate?.await()
        return RegistryVersion(features.first { it.id.toString() == id }, "\"f${featureOneReads.size}\"")
    }

    override suspend fun createFeature(input: RoomFeatureInput): RegistryVersion<RoomFeatureResponse> {
        featureCreates += input
        createGate?.await()
        failIfAsked()
        val created = featureResponse(FEATURE_3, input.code, input.name)
        features += created
        return RegistryVersion(created, "\"c1\"")
    }

    override suspend fun updateFeature(
        id: String,
        input: RoomFeatureInput,
        etag: String,
    ): RegistryVersion<RoomFeatureResponse> {
        featureUpdates += Triple(id, input, etag)
        failIfAsked()
        val saved = featureResponse(id, input.code, input.name)
        features.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"u${featureUpdates.size}\"")
    }

    override suspend fun deactivateFeature(id: String): RoomFeatureResponse = toggleFeature(id, false)

    override suspend fun reactivateFeature(id: String): RoomFeatureResponse = toggleFeature(id, true)

    private fun toggleFeature(
        id: String,
        active: Boolean,
    ): RoomFeatureResponse {
        toggles += "${if (active) "reactivate" else "deactivate"}:$id"
        failIfAsked()
        val old = features.first { it.id.toString() == id }
        return old.copy(active = active).also { new -> features.replaceAll { if (it === old) new else it } }
    }

    override suspend fun areas(): List<AreaResponse> {
        areaReads++
        return areas.toList()
    }

    override suspend fun area(id: String): RegistryVersion<AreaResponse> {
        areaOneReads += id
        return RegistryVersion(areas.first { it.id.toString() == id }, "\"a${areaOneReads.size}\"")
    }

    override suspend fun createArea(input: AreaInput): RegistryVersion<AreaResponse> {
        areaCreates += input
        createGate?.await()
        failIfAsked()
        val created = areaResponse(AREA_3, input.name, AreaResponse.Kind.fromSerial(input.kind), input.description)
        areas += created
        return RegistryVersion(created, "\"c1\"")
    }

    override suspend fun updateArea(
        id: String,
        input: AreaInput,
        etag: String,
    ): RegistryVersion<AreaResponse> {
        areaUpdates += Triple(id, input, etag)
        failIfAsked()
        val saved = areaResponse(id, input.name, AreaResponse.Kind.fromSerial(input.kind), input.description)
        areas.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"u${areaUpdates.size}\"")
    }

    override suspend fun deactivateArea(id: String): AreaResponse = toggleArea(id, false)

    override suspend fun reactivateArea(id: String): AreaResponse = toggleArea(id, true)

    private fun toggleArea(
        id: String,
        active: Boolean,
    ): AreaResponse {
        toggles += "${if (active) "reactivate" else "deactivate"}:$id"
        failIfAsked()
        val old = areas.first { it.id.toString() == id }
        return old.copy(active = active).also { new -> areas.replaceAll { if (it === old) new else it } }
    }

    override suspend fun rooms(): List<RoomResponse> {
        roomReads++
        return rooms.toList()
    }

    override suspend fun room(id: String): RegistryVersion<RoomResponse> {
        roomOneReads += id
        return RegistryVersion(rooms.first { it.id.toString() == id }, "\"r${roomOneReads.size}\"")
    }

    override suspend fun createRoom(input: RoomInput): RegistryVersion<RoomResponse> {
        roomCreates += input
        createGate?.await()
        failIfAsked()
        val created = roomFrom(ROOM_3, input)
        rooms += created
        return RegistryVersion(created, "\"c1\"")
    }

    override suspend fun updateRoom(
        id: String,
        input: RoomInput,
        etag: String,
    ): RegistryVersion<RoomResponse> {
        roomUpdates += Triple(id, input, etag)
        failIfAsked()
        val saved = roomFrom(id, input)
        rooms.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"u${roomUpdates.size}\"")
    }

    override suspend fun deactivateRoom(id: String): RoomResponse = toggleRoom(id, false)

    override suspend fun reactivateRoom(id: String): RoomResponse = toggleRoom(id, true)

    private fun toggleRoom(
        id: String,
        active: Boolean,
    ): RoomResponse {
        toggles += "${if (active) "reactivate" else "deactivate"}:$id"
        failIfAsked()
        val old = rooms.first { it.id.toString() == id }
        return old.copy(active = active).also { new -> rooms.replaceAll { if (it === old) new else it } }
    }

    private fun roomFrom(
        id: String,
        input: RoomInput,
    ) = roomResponse(id, input.number, input.roomTypeId, input.featureIds, input.floor, input.notes)

    override suspend fun roomTypes(): List<RoomTypeResponse> {
        typeReads++
        return types.toList()
    }

    override suspend fun roomType(id: String): RegistryVersion<RoomTypeResponse> {
        typeOneReads += id
        return RegistryVersion(types.first { it.id.toString() == id }, "\"t${typeOneReads.size}\"")
    }

    override suspend fun createRoomType(input: RoomTypeInput): RegistryVersion<RoomTypeResponse> {
        typeCreates += input
        createGate?.await()
        failIfAsked()
        val created = typeFrom(TYPE_3, input)
        types += created
        return RegistryVersion(created, "\"c1\"")
    }

    override suspend fun updateRoomType(
        id: String,
        input: RoomTypeInput,
        etag: String,
    ): RegistryVersion<RoomTypeResponse> {
        typeUpdates += Triple(id, input, etag)
        failIfAsked()
        val saved = typeFrom(id, input)
        types.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"u${typeUpdates.size}\"")
    }

    override suspend fun deactivateRoomType(id: String): RoomTypeResponse = toggleType(id, false)

    override suspend fun reactivateRoomType(id: String): RoomTypeResponse = toggleType(id, true)

    private fun toggleType(
        id: String,
        active: Boolean,
    ): RoomTypeResponse {
        toggles += "${if (active) "reactivate" else "deactivate"}:$id"
        failIfAsked()
        val old = types.first { it.id.toString() == id }
        return old.copy(active = active).also { new -> types.replaceAll { if (it === old) new else it } }
    }

    private fun typeFrom(
        id: String,
        input: RoomTypeInput,
    ) = roomTypeResponse(id, input.code, input.name, true, input.displayOrder, input.featureIds, input.description)
        .copy(
            bedSetup = Option.Some(input.bedSetup),
            standardAdults = input.standardAdults,
            standardChildren = input.standardChildren,
            maxAdults = input.maxAdults,
            maxChildren = input.maxChildren,
        )
}
