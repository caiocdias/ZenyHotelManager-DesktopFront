package com.zeny.desktop.app.rooms

import com.zeny.desktop.core.facade.FoundOccupancy
import com.zeny.desktop.core.facade.HousekeepingTransition
import com.zeny.desktop.core.facade.RoomServiceFlag
import com.zeny.desktop.core.facade.RoomStatusVersion
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.realtime.RealtimeStatus
import com.zeny.desktop.sdk.model.HousekeepingObservationResponse
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * O que o mapa de UHs usa do servidor: as leituras das UHs, o stream e as ações do painel (a governança, a ocupação
 * encontrada e a sinalização). Os erros vêm como `ApiError`. [events] é frio: coletar assina os [topics] e cancelar
 * sai; completa normalmente no fim da sessão e com o `ApiError` numa falha.
 */
@Suppress("TooManyFunctions") // uma função por leitura e por ação do mapa
interface RoomsSource {
    suspend fun statuses(): List<RoomStatusResponse>

    suspend fun roomTypes(): List<RoomTypeResponse>

    suspend fun room(id: String): RoomResponse

    suspend fun status(id: String): RoomStatusResponse

    /** O status com o `ETag` que a mudança de governança devolve no `If-Match`. */
    suspend fun statusVersion(id: String): RoomStatusVersion

    suspend fun changeHousekeeping(
        current: RoomStatusVersion,
        transition: HousekeepingTransition,
        requiresInspection: Boolean,
    ): RoomStatusVersion

    suspend fun recordObservation(
        id: String,
        occupancy: FoundOccupancy,
        guestCount: Int?,
    ): HousekeepingObservationResponse

    suspend fun setServiceFlag(
        id: String,
        flag: RoomServiceFlag,
    ): RoomStatusVersion

    fun events(topics: Set<String>): Flow<RealtimeEvent>

    val realtimeStatus: StateFlow<RealtimeStatus>
}
