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

/** A permissão de ver a seção "UHs" da "Gestão". */
internal const val ROOMS_REGISTRY_READ = "rooms.registry.read"

/** A permissão de criar, editar, desativar e reativar o cadastro de UHs; sem ela, as abas ficam só leitura. */
internal const val ROOMS_REGISTRY_MANAGE = "rooms.registry.manage"

/**
 * O que a área "Gestão", seção "UHs", usa do servidor: as UHs, os tipos, as áreas e as características. As listas vêm
 * inteiras (ativos e inativos); cada leitura, criação e alteração traz o `ETag`, que a alteração devolve no
 * `If-Match`; desativar e reativar devolvem o novo estado. Os erros vêm como `ApiError`.
 */
@Suppress("TooManyFunctions") // seis operações por cadastro, em quatro cadastros
interface RoomRegistrySource {
    suspend fun rooms(): List<RoomResponse>

    suspend fun room(id: String): RegistryVersion<RoomResponse>

    suspend fun createRoom(input: RoomInput): RegistryVersion<RoomResponse>

    suspend fun updateRoom(
        id: String,
        input: RoomInput,
        etag: String,
    ): RegistryVersion<RoomResponse>

    suspend fun deactivateRoom(id: String): RoomResponse

    suspend fun reactivateRoom(id: String): RoomResponse

    suspend fun roomTypes(): List<RoomTypeResponse>

    suspend fun roomType(id: String): RegistryVersion<RoomTypeResponse>

    suspend fun createRoomType(input: RoomTypeInput): RegistryVersion<RoomTypeResponse>

    suspend fun updateRoomType(
        id: String,
        input: RoomTypeInput,
        etag: String,
    ): RegistryVersion<RoomTypeResponse>

    suspend fun deactivateRoomType(id: String): RoomTypeResponse

    suspend fun reactivateRoomType(id: String): RoomTypeResponse

    suspend fun areas(): List<AreaResponse>

    suspend fun area(id: String): RegistryVersion<AreaResponse>

    suspend fun createArea(input: AreaInput): RegistryVersion<AreaResponse>

    suspend fun updateArea(
        id: String,
        input: AreaInput,
        etag: String,
    ): RegistryVersion<AreaResponse>

    suspend fun deactivateArea(id: String): AreaResponse

    suspend fun reactivateArea(id: String): AreaResponse

    suspend fun features(): List<RoomFeatureResponse>

    suspend fun feature(id: String): RegistryVersion<RoomFeatureResponse>

    suspend fun createFeature(input: RoomFeatureInput): RegistryVersion<RoomFeatureResponse>

    suspend fun updateFeature(
        id: String,
        input: RoomFeatureInput,
        etag: String,
    ): RegistryVersion<RoomFeatureResponse>

    suspend fun deactivateFeature(id: String): RoomFeatureResponse

    suspend fun reactivateFeature(id: String): RoomFeatureResponse
}
