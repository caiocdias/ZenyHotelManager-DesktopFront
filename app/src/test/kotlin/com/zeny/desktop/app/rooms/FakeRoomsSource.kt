package com.zeny.desktop.app.rooms

import com.zeny.desktop.core.error.ApiError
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
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.realtime.RealtimeStatus
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.HousekeepingObservationResponse
import com.zeny.desktop.sdk.model.OutOfOrderOverlayResponse
import com.zeny.desktop.sdk.model.OutOfOrderResponse
import com.zeny.desktop.sdk.model.RoomDiscrepancyResponse
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.RoomStatusChangeResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse.HousekeepingStatus
import com.zeny.desktop.sdk.model.RoomStatusResponse.Occupancy
import com.zeny.desktop.sdk.model.RoomStatusResponse.ServiceFlag
import com.zeny.desktop.sdk.model.RoomTypeResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import java.time.LocalDate
import java.time.ZoneId
import kotlin.uuid.Uuid

fun roomId(n: Int): String = Uuid.parse("00000000-0000-0000-0000-" + n.toString().padStart(12, '0')).toString()

fun typeId(n: Int): String = Uuid.parse("10000000-0000-0000-0000-" + n.toString().padStart(12, '0')).toString()

@Suppress("LongParameterList") // fixture: cada campo do status que os testes variam, com padrão
fun roomStatus(
    id: String,
    number: String,
    floor: String? = "1",
    type: String = typeId(1),
    housekeeping: HousekeepingStatus = HousekeepingStatus.CLEAN,
    occupancy: Occupancy = Occupancy.VACANT,
    version: Long = 1,
    active: Boolean = true,
    outOfOrder: OutOfOrderOverlayResponse.Kind? = null,
) = RoomStatusResponse(
    active = active,
    changedAt = "2026-11-12T10:00:00Z",
    floor = floor?.let { Option.Some(it) } ?: Option.Undefined,
    housekeepingStatus = housekeeping,
    inspectionPending = false,
    number = number,
    occupancy = occupancy,
    outOfOrder =
        outOfOrder?.let {
            Option.Some(OutOfOrderOverlayResponse("2026-11-12", Uuid.random(), it, "2026-11-10"))
        } ?: Option.Undefined,
    readyForCheckIn = false,
    roomId = Uuid.parse(id),
    roomTypeId = Uuid.parse(type),
    serviceFlag = ServiceFlag.NONE,
    version = version,
)

fun roomType(
    id: String,
    name: String,
) = RoomTypeResponse(
    active = true,
    code = name.uppercase().take(3),
    createdAt = "2026-11-01T10:00:00Z",
    displayOrder = 1,
    featureIds = emptyList(),
    id = Uuid.parse(id),
    maxAdults = 2,
    maxChildren = 1,
    name = name,
    standardAdults = 2,
    standardChildren = 0,
    updatedAt = "2026-11-01T10:00:00Z",
)

fun roomOf(status: RoomStatusResponse) =
    RoomResponse(
        active = status.active,
        createdAt = "2026-11-01T10:00:00Z",
        featureIds = emptyList(),
        floor = status.floor,
        id = status.roomId,
        notes = Option.Some("Vista para o mar"),
        number = status.number,
        roomTypeId = status.roomTypeId,
        updatedAt = "2026-11-01T10:00:00Z",
    )

/**
 * Os nomes dos usuários como o `core` os entrega. O construtor do [UserNames] é `internal` ao `core` (o `app` nunca
 * monta nomes); no bytecode ele é público, e o teste o chama por reflexão.
 */
fun userNamesOf(vararg names: Pair<String, String>): UserNames =
    UserNames::class.java.getConstructor(Map::class.java).newInstance(names.toMap())

/** O dia do hotel dos testes. */
val BUSINESS_DAY: LocalDate = LocalDate.of(2026, 11, 12)

/** O fuso do hotel dos testes: 10:00Z é 07:00 em São Paulo. */
val HOTEL_ZONE: ZoneId = ZoneId.of("America/Sao_Paulo")

@Suppress("LongParameterList") // fixture: cada campo da mudança que os testes variam, com padrão
fun statusChange(
    n: Int,
    field: RoomStatusChangeResponse.Field = RoomStatusChangeResponse.Field.HOUSEKEEPING_STATUS,
    from: String? = "CLEAN",
    to: String? = "DIRTY",
    changedBy: String? = null,
    source: RoomStatusChangeResponse.Source = RoomStatusChangeResponse.Source.MANUAL,
    changedAt: String = "2026-11-12T10:00:00Z",
    version: Long = n.toLong(),
) = RoomStatusChangeResponse(
    changedAt = changedAt,
    changedBy = Option.Some(changedBy?.let { Uuid.parse(it) }),
    field = field,
    from = Option.Some(from),
    id = Uuid.parse("20000000-0000-0000-0000-" + n.toString().padStart(12, '0')),
    source = source,
    to = Option.Some(to),
    version = version,
)

@Suppress("LongParameterList") // fixture: cada campo da divergência que os testes variam, com padrão
fun discrepancy(
    roomId: String,
    number: String,
    kind: RoomDiscrepancyResponse.Kind = RoomDiscrepancyResponse.Kind.OCCUPIED_BUT_FOUND_VACANT,
    frontDesk: RoomDiscrepancyResponse.FrontDeskOccupancy = RoomDiscrepancyResponse.FrontDeskOccupancy.OCCUPIED,
    frontDeskGuests: Int? = 2,
    observed: RoomDiscrepancyResponse.ObservedOccupancy = RoomDiscrepancyResponse.ObservedOccupancy.VACANT,
    observedGuests: Int? = null,
    observedBy: String = userId(9),
    observedAt: String = "2026-11-12T10:00:00Z",
) = RoomDiscrepancyResponse(
    frontDeskGuestCount = Option.Some(frontDeskGuests),
    frontDeskOccupancy = frontDesk,
    kind = kind,
    number = number,
    observationId = Uuid.random(),
    observedAt = observedAt,
    observedBy = Uuid.parse(observedBy),
    observedGuestCount = Option.Some(observedGuests),
    observedOccupancy = observed,
    roomId = Uuid.parse(roomId),
)

fun periodId(n: Int): String = Uuid.parse("40000000-0000-0000-0000-" + n.toString().padStart(12, '0')).toString()

@Suppress("LongParameterList") // fixture: cada campo do bloqueio que os testes variam, com padrão
fun blockPeriod(
    n: Int,
    room: String = roomId(1),
    kind: OutOfOrderResponse.Kind = OutOfOrderResponse.Kind.OUT_OF_ORDER,
    startsOn: String = "2026-11-12",
    endsOn: String = "2026-11-14",
    reason: String = "Vazamento no banheiro",
    responsible: String = "Carlos Lima",
    returnStatus: OutOfOrderResponse.ReturnStatus = OutOfOrderResponse.ReturnStatus.DIRTY,
    openedBy: String? = null,
    releasedOn: String? = null,
    version: Long = 1,
) = OutOfOrderResponse(
    blockedUntil = Option.Undefined,
    endsOn = endsOn,
    id = Uuid.parse(periodId(n)),
    kind = kind,
    openedAt = "2026-11-10T10:00:00Z",
    openedBy = Option.Some(openedBy?.let { Uuid.parse(it) }),
    reason = reason,
    releasedAt = Option.Undefined,
    releasedBy = Option.Undefined,
    releasedOn = releasedOn?.let { Option.Some(it) } ?: Option.Undefined,
    responsible = responsible,
    returnStatus = returnStatus,
    roomId = Uuid.parse(room),
    startsOn = startsOn,
    updatedAt = "2026-11-10T10:00:00Z",
    version = version,
)

/** O `ETag` que o servidor de mentira dá a cada versão do bloqueio. */
fun etagOf(period: OutOfOrderResponse) = "\"ooo-${period.version}\""

/** Uma execução de escrita de bloqueio: a operação ("open", "update", "release"), o período (ou a UH) e o token. */
data class BlockRun(
    val operation: String,
    val target: String,
    val token: String?,
)

fun userId(n: Int): String = Uuid.parse("30000000-0000-0000-0000-" + n.toString().padStart(12, '0')).toString()

/** O `ETag` que o servidor de mentira dá a cada versão da UH. */
fun etagOf(status: RoomStatusResponse) = "\"room-${status.version}\""

/** Uma escrita de governança que o servidor de mentira recebeu. */
data class HousekeepingCall(
    val etag: String,
    val transition: HousekeepingTransition,
    val requiresInspection: Boolean,
)

/**
 * Servidor de mentira para o mapa: o estado das UHs fica em [server]; cada leitura tira a foto do estado no momento
 * da chamada e, com o `hold` ligado, só responde quando o teste solta o portão (respostas atrasadas, fora de ordem).
 * Os eventos são postos pelo teste com [emit] e a assinatura termina com [end] (com erro: `Failed`).
 */
class FakeRoomsSource : RoomsSource {
    val server = linkedMapOf<String, RoomStatusResponse>()
    val types = mutableListOf(roomType(typeId(1), "Standard"), roomType(typeId(2), "Luxo"))

    var statusesError: Exception? = null
    var roomTypesError: Exception? = null
    var roomError: Exception? = null
    var statusError: Exception? = null

    var holdStatuses = false
    var holdStatus = false
    val heldStatuses = mutableListOf<CompletableDeferred<Unit>>()
    val heldStatus = mutableListOf<Pair<String, CompletableDeferred<Unit>>>()

    var statusesCalls = 0
    var roomTypesCalls = 0
    val statusCalls = mutableListOf<String>()
    val roomCalls = mutableListOf<String>()

    /** A leitura com `ETag` do painel: o erro, o portão e as UHs pedidas, à parte das leituras do mapa. */
    var statusVersionError: Exception? = null
    var holdStatusVersion = false
    val heldStatusVersion = mutableListOf<Pair<String, CompletableDeferred<Unit>>>()
    val statusVersionCalls = mutableListOf<String>()

    /** As escritas do painel: o erro (que vale até o teste o tirar), o portão e o que cada uma recebeu. */
    var writeError: Exception? = null
    var holdWrites = false
    val heldWrites = mutableListOf<CompletableDeferred<Unit>>()
    val housekeepingCalls = mutableListOf<HousekeepingCall>()
    val observationCalls = mutableListOf<Triple<String, FoundOccupancy, Int?>>()
    val flagCalls = mutableListOf<Pair<String, RoomServiceFlag>>()

    /**
     * O histórico de cada UH, em páginas de [historyPageSize] (o cursor é o índice da primeira linha da página); o
     * erro vale até o teste o tirar, e com o `hold` cada leitura espera o portão.
     */
    val history = mutableMapOf<String, List<RoomStatusChangeResponse>>()
    var historyPageSize = 50
    var historyError: Exception? = null
    var holdHistory = false
    val heldHistory = mutableListOf<CompletableDeferred<Unit>>()
    val historyCalls = mutableListOf<Pair<String, String?>>()

    val discrepancyList = mutableListOf<RoomDiscrepancyResponse>()
    var discrepanciesError: Exception? = null
    var discrepanciesCalls = 0

    var names: UserNames = userNamesOf()
    var userNamesError: Exception? = null
    var holdUserNames = false
    val heldUserNames = mutableListOf<CompletableDeferred<Unit>>()
    var userNamesCalls = 0

    /**
     * Os bloqueios do servidor, devolvidos em páginas de [blockPageSize] (o cursor é o índice da primeira linha) sem
     * aplicar o filtro, que fica em [blockPageCalls]; a foto é tirada na chamada, e com o `hold` cada leitura espera o
     * portão. O erro vale até o teste o tirar.
     */
    val blocks = mutableListOf<OutOfOrderResponse>()
    var blockPageSize = 50
    var blockPageError: Exception? = null
    var holdBlockPages = false
    val heldBlockPages = mutableListOf<CompletableDeferred<Unit>>()
    val blockPageCalls = mutableListOf<Pair<OutOfOrderFilter, String?>>()
    var blockPeriodError: Exception? = null
    val blockPeriodCalls = mutableListOf<Pair<String, String>>()

    /**
     * As escritas de bloqueio: cada execução da ação fica em [blockRuns]; sem token e com [blockRequiresApproval],
     * falha com ele; depois, o próximo de [blockOutcomes] (`null` = sucesso; fila vazia, sucesso). Com o `hold`, cada
     * execução espera o portão. A liberação bem-sucedida marca o período como liberado no dia do hotel.
     */
    var blockRequiresApproval: ApiError.ApprovalRequired? = null
    val blockOutcomes = ArrayDeque<Throwable?>()
    var holdBlockWrites = false
    val heldBlockWrites = mutableListOf<CompletableDeferred<Unit>>()
    val blockRuns = mutableListOf<BlockRun>()
    val openCalls = mutableListOf<Pair<String, OutOfOrderInput>>()
    val updateCalls = mutableListOf<Pair<OutOfOrderVersion, OutOfOrderEdit>>()
    val releaseCalls = mutableListOf<Pair<String, String>>()

    var zone: ZoneId? = HOTEL_ZONE
    var businessDayError: Exception? = null
    var businessDayCalls = 0

    var subscriptions = 0
    var activeSubscriptions = 0
    val subscribedTopics = mutableListOf<Set<String>>()
    private var channel = Channel<RealtimeEvent>(Channel.UNLIMITED)

    override val realtimeStatus = MutableStateFlow<RealtimeStatus>(RealtimeStatus.Idle)

    fun put(vararg statuses: RoomStatusResponse) {
        statuses.forEach { server[it.roomId.toString()] = it }
    }

    fun emit(event: RealtimeEvent) {
        channel.trySend(event)
    }

    fun message(
        id: String,
        version: Long,
        type: String = "rooms.room-status",
    ) = emit(RealtimeEvent.Message("rooms", type, id, version))

    fun end(error: Throwable? = null) {
        channel.close(error)
        // A assinatura seguinte (um `retry`) recebe um canal novo.
        channel = Channel(Channel.UNLIMITED)
    }

    override suspend fun statuses(): List<RoomStatusResponse> {
        statusesCalls++
        val snapshot = server.values.toList()
        val error = statusesError
        if (holdStatuses) CompletableDeferred<Unit>().also { heldStatuses += it }.await()
        error?.let { throw it }
        return snapshot
    }

    override suspend fun roomTypes(): List<RoomTypeResponse> {
        roomTypesCalls++
        roomTypesError?.let { throw it }
        return types.toList()
    }

    override suspend fun room(id: String): RoomResponse {
        roomCalls += id
        roomError?.let { throw it }
        return roomOf(server.getValue(id))
    }

    override suspend fun status(id: String): RoomStatusResponse {
        statusCalls += id
        val snapshot = server[id]
        val error = statusError
        if (holdStatus) CompletableDeferred<Unit>().also { heldStatus += id to it }.await()
        error?.let { throw it }
        return checkNotNull(snapshot) { "UH $id fora do servidor de mentira" }
    }

    override suspend fun statusVersion(id: String): RoomStatusVersion {
        statusVersionCalls += id
        val snapshot = server[id]
        val error = statusVersionError
        if (holdStatusVersion) CompletableDeferred<Unit>().also { heldStatusVersion += id to it }.await()
        error?.let { throw it }
        val status = checkNotNull(snapshot) { "UH $id fora do servidor de mentira" }
        return RoomStatusVersion(status, etagOf(status))
    }

    /** Aplica a transição como o servidor (SPEC §8.4), sem conferir se ela cabe: a recusa vem do [writeError]. */
    override suspend fun changeHousekeeping(
        current: RoomStatusVersion,
        transition: HousekeepingTransition,
        requiresInspection: Boolean,
    ): RoomStatusVersion {
        housekeepingCalls += HousekeepingCall(current.etag, transition, requiresInspection)
        val id = current.status.roomId.toString()
        return write(id) { status ->
            when (transition) {
                HousekeepingTransition.MARK_CLEAN -> {
                    status.copy(housekeepingStatus = HousekeepingStatus.CLEAN, inspectionPending = requiresInspection)
                }

                HousekeepingTransition.MARK_INSPECTED -> {
                    status.copy(housekeepingStatus = HousekeepingStatus.INSPECTED, inspectionPending = false)
                }

                HousekeepingTransition.MARK_DIRTY, HousekeepingTransition.REJECT_INSPECTION -> {
                    status.copy(housekeepingStatus = HousekeepingStatus.DIRTY, inspectionPending = false)
                }
            }
        }
    }

    override suspend fun recordObservation(
        id: String,
        occupancy: FoundOccupancy,
        guestCount: Int?,
    ): HousekeepingObservationResponse {
        observationCalls += Triple(id, occupancy, guestCount)
        awaitWrite()
        return HousekeepingObservationResponse(
            guestCount = guestCount?.let { Option.Some(it) } ?: Option.Undefined,
            id = Uuid.random(),
            observedAt = "2026-11-12T10:00:00Z",
            observedBy = Uuid.random(),
            occupancy = HousekeepingObservationResponse.Occupancy.valueOf(occupancy.name),
            roomId = Uuid.parse(id),
        )
    }

    override suspend fun setServiceFlag(
        id: String,
        flag: RoomServiceFlag,
    ): RoomStatusVersion {
        flagCalls += id to flag
        return write(id) { it.copy(serviceFlag = ServiceFlag.valueOf(flag.name)) }
    }

    /** As UHs da inspeção voluntária, na ordem. */
    val inspectCalls = mutableListOf<String>()

    override val offersRoomInspection: Boolean get() = true

    override suspend fun inspectRoom(roomId: String): HousekeepingInspection {
        inspectCalls += roomId
        write(roomId) { it.copy(housekeepingStatus = HousekeepingStatus.INSPECTED) }
        return HousekeepingInspection(roomId, null, roomId, "COMPLETED", "APPROVED", emptyList(), null)
    }

    private suspend fun awaitWrite() {
        val error = writeError
        if (holdWrites) CompletableDeferred<Unit>().also { heldWrites += it }.await()
        error?.let { throw it }
    }

    private suspend fun write(
        id: String,
        change: (RoomStatusResponse) -> RoomStatusResponse,
    ): RoomStatusVersion {
        awaitWrite()
        val status = change(server.getValue(id)).let { it.copy(version = it.version + 1) }
        server[id] = status
        return RoomStatusVersion(status, etagOf(status))
    }

    override suspend fun historyPage(
        id: String,
        cursor: String?,
    ): Page<RoomStatusChangeResponse> {
        historyCalls += id to cursor
        val snapshot = history[id].orEmpty()
        val error = historyError
        if (holdHistory) CompletableDeferred<Unit>().also { heldHistory += it }.await()
        error?.let { throw it }
        val start = cursor?.toInt() ?: 0
        val end = minOf(start + historyPageSize, snapshot.size)
        return Page(snapshot.subList(start, end), end.takeIf { it < snapshot.size }?.toString())
    }

    override suspend fun discrepancies(): List<RoomDiscrepancyResponse> {
        discrepanciesCalls++
        discrepanciesError?.let { throw it }
        return discrepancyList.toList()
    }

    override suspend fun outOfOrderPage(
        filter: OutOfOrderFilter,
        cursor: String?,
    ): Page<OutOfOrderResponse> {
        blockPageCalls += filter to cursor
        val snapshot = blocks.toList()
        val error = blockPageError
        if (holdBlockPages) CompletableDeferred<Unit>().also { heldBlockPages += it }.await()
        error?.let { throw it }
        val start = cursor?.toInt() ?: 0
        val end = minOf(start + blockPageSize, snapshot.size)
        return Page(snapshot.subList(start, end), end.takeIf { it < snapshot.size }?.toString())
    }

    override suspend fun outOfOrderPeriod(
        roomId: String,
        periodId: String,
    ): OutOfOrderVersion {
        blockPeriodCalls += roomId to periodId
        blockPeriodError?.let { throw it }
        val period = checkNotNull(blocks.firstOrNull { it.id.toString() == periodId }) { "bloqueio fora do servidor" }
        return OutOfOrderVersion(period, etagOf(period))
    }

    override fun openOutOfOrder(
        roomId: String,
        input: OutOfOrderInput,
    ): ApprovableAction<OutOfOrderResponse> {
        openCalls += roomId to input
        return blockAction("open", roomId) {
            val opened =
                blockPeriod(
                    n = blocks.size + 1,
                    room = roomId,
                    kind = OutOfOrderResponse.Kind.valueOf(input.kind.name),
                    startsOn = input.startsOn.toApi(),
                    endsOn = input.endsOn.toApi(),
                    reason = input.reason,
                    responsible = input.responsible,
                    returnStatus = OutOfOrderResponse.ReturnStatus.valueOf(input.returnStatus.name),
                )
            blocks += opened
            opened
        }
    }

    override fun updateOutOfOrder(
        current: OutOfOrderVersion,
        edit: OutOfOrderEdit,
    ): ApprovableAction<OutOfOrderResponse> {
        updateCalls += current to edit
        val id = current.period.id.toString()
        return blockAction("update", id) {
            replaceBlock(id) {
                it.copy(
                    startsOn = edit.startsOn.toApi(),
                    endsOn = edit.endsOn.toApi(),
                    reason = edit.reason,
                    responsible = edit.responsible,
                    returnStatus = OutOfOrderResponse.ReturnStatus.valueOf(edit.returnStatus.name),
                )
            }
        }
    }

    override fun releaseOutOfOrder(
        roomId: String,
        periodId: String,
    ): ApprovableAction<OutOfOrderResponse> {
        releaseCalls += roomId to periodId
        return blockAction("release", periodId) {
            replaceBlock(periodId) { it.copy(releasedOn = Option.Some(BUSINESS_DAY.toString())) }
        }
    }

    private fun blockAction(
        operation: String,
        target: String,
        apply: () -> OutOfOrderResponse,
    ) = ApprovableAction { token ->
        blockRuns += BlockRun(operation, target, token)
        val approval = blockRequiresApproval
        if (holdBlockWrites) CompletableDeferred<Unit>().also { heldBlockWrites += it }.await()
        if (token == null && approval != null) throw approval
        blockOutcomes.removeFirstOrNull()?.let { throw it }
        ApiResponse(apply(), null, 200)
    }

    private fun replaceBlock(
        id: String,
        change: (OutOfOrderResponse) -> OutOfOrderResponse,
    ): OutOfOrderResponse {
        val index = blocks.indexOfFirst { it.id.toString() == id }
        check(index >= 0) { "bloqueio fora do servidor" }
        val changed = change(blocks[index]).let { it.copy(version = it.version + 1) }
        blocks[index] = changed
        return changed
    }

    override suspend fun userNames(): UserNames {
        userNamesCalls++
        val error = userNamesError
        if (holdUserNames) CompletableDeferred<Unit>().also { heldUserNames += it }.await()
        error?.let { throw it }
        return names
    }

    override suspend fun businessDay(): BusinessDay {
        businessDayCalls++
        businessDayError?.let { throw it }
        return BusinessDay(BusinessDate(BUSINESS_DAY), zone)
    }

    override fun events(topics: Set<String>): Flow<RealtimeEvent> =
        flow {
            subscriptions++
            activeSubscriptions++
            subscribedTopics += topics
            val events = channel
            try {
                for (event in events) emit(event)
            } finally {
                activeSubscriptions--
            }
        }
}
