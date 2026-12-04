package com.zeny.desktop.app.rooms

import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.FoundOccupancy
import com.zeny.desktop.core.facade.HousekeepingInspection
import com.zeny.desktop.core.facade.HousekeepingTransition
import com.zeny.desktop.core.facade.OutOfOrderEdit
import com.zeny.desktop.core.facade.OutOfOrderFilter
import com.zeny.desktop.core.facade.OutOfOrderInput
import com.zeny.desktop.core.facade.OutOfOrderVersion
import com.zeny.desktop.core.facade.RoomServiceFlag
import com.zeny.desktop.core.facade.RoomStatusVersion
import com.zeny.desktop.core.facade.UserNames
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.realtime.RealtimeStatus
import com.zeny.desktop.sdk.model.HousekeepingObservationResponse
import com.zeny.desktop.sdk.model.OutOfOrderResponse
import com.zeny.desktop.sdk.model.RoomDiscrepancyResponse
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.RoomStatusChangeResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * O que o mapa de UHs usa do servidor: as leituras das UHs, o stream, as ações do painel (a governança, a ocupação
 * encontrada e a sinalização), o histórico, as divergências, os bloqueios (OOO e OOS), os nomes dos autores e o fuso
 * do hotel. Os erros vêm como `ApiError`. [events] é frio: coletar assina os [topics] e cancelar sai; completa
 * normalmente no fim da sessão e com o `ApiError` numa falha.
 */
@Suppress("TooManyFunctions") // uma função por leitura e por ação do mapa
interface RoomsSource : UserNamesSource {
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

    /** Uma página do histórico de status da UH, da mudança mais recente à mais antiga. */
    suspend fun historyPage(
        id: String,
        cursor: String?,
    ): Page<RoomStatusChangeResponse>

    suspend fun discrepancies(): List<RoomDiscrepancyResponse>

    /** Uma página dos bloqueios que pegam algum dia do intervalo do [filter], em ordem de início. */
    suspend fun outOfOrderPage(
        filter: OutOfOrderFilter,
        cursor: String?,
    ): Page<OutOfOrderResponse>

    /** O bloqueio com o `ETag` que a edição devolve no `If-Match`. */
    suspend fun outOfOrderPeriod(
        roomId: String,
        periodId: String,
    ): OutOfOrderVersion

    /** As escritas dos bloqueios vão pela aprovação (sem `Idempotency-Key`); a recusa local lança ao montar. */
    fun openOutOfOrder(
        roomId: String,
        input: OutOfOrderInput,
    ): ApprovableAction<OutOfOrderResponse>

    fun updateOutOfOrder(
        current: OutOfOrderVersion,
        edit: OutOfOrderEdit,
    ): ApprovableAction<OutOfOrderResponse>

    fun releaseOutOfOrder(
        roomId: String,
        periodId: String,
    ): ApprovableAction<OutOfOrderResponse>

    /** Id → nome dos usuários; exige `iam.users.read`. */
    override suspend fun userNames(): UserNames

    /** O dia do hotel, pelo fuso em que as horas aparecem. */
    suspend fun businessDay(): BusinessDay

    fun events(topics: Set<String>): Flow<RealtimeEvent>

    val realtimeStatus: StateFlow<RealtimeStatus>

    /** A conexão faz a inspeção voluntária ([inspectRoom]); sem ela, "Inspecionar UH" não aparece. */
    val offersRoomInspection: Boolean get() = false

    /** A inspeção voluntária de uma UH limpa sem pendência (`housekeeping.inspections.perform`; só aprova). */
    suspend fun inspectRoom(roomId: String): HousekeepingInspection =
        throw UnsupportedOperationException("inspeção voluntária indisponível nesta conexão")
}
