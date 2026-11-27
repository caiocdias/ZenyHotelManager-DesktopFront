package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.CleaningType
import com.zeny.desktop.core.facade.CommonArea
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.facade.TaskRequest
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal const val TASKS_READ = "housekeeping.tasks.read"
internal const val CONFIG_READ = "housekeeping.config.read"
internal const val REGISTRY_READ = "rooms.registry.read"
internal const val STATUS_READ = "rooms.status.read"
internal const val SCHEDULE_READ = "staff.schedule.read"
internal const val TASKS_REQUEST = "housekeeping.tasks.request"
internal const val HK_TOPIC = "housekeeping"
internal const val TASK_EVENT = "housekeeping.task"
internal const val PLAN_EVENT = "housekeeping.assignment-plan"

/** A Governanta: lê as tarefas, os tipos de limpeza, as áreas, as UHs e a escala. */
internal val GOVERNESS = setOf(TASKS_READ, CONFIG_READ, REGISTRY_READ, STATUS_READ, SCHEDULE_READ)

internal const val TASK_A = "0190f000-0000-7000-8000-00000000a001"
internal const val TASK_B = "0190f000-0000-7000-8000-00000000a002"
internal const val TASK_C = "0190f000-0000-7000-8000-00000000a003"
internal const val ROOM_101 = "0190f000-0000-7000-8000-00000000b101"
internal const val LOBBY = "0190f000-0000-7000-8000-00000000c001"
internal const val CHECKOUT_TYPE = "0190f000-0000-7000-8000-00000000d001"
internal const val TOUCH_UP_TYPE = "0190f000-0000-7000-8000-00000000d002"
internal const val OLD_TYPE = "0190f000-0000-7000-8000-00000000d003"
internal const val ROOM_205 = "0190f000-0000-7000-8000-00000000b205"
internal const val POOL = "0190f000-0000-7000-8000-00000000c002"
internal const val CLOSED_AREA = "0190f000-0000-7000-8000-00000000c003"
internal const val REQUESTED = "0190f000-0000-7000-8000-00000000a0ff"
internal const val HOUSEKEEPER = "0190f000-0000-7000-8000-00000000e001"
internal const val NOTES = "Toalhas extras SIGILO"

internal val SAO_PAULO: ZoneId = ZoneId.of("America/Sao_Paulo")

internal fun day(n: Int): BusinessDate = BusinessDate(LocalDate.of(2026, 11, n))

/** 09:00Z é 06:00 em São Paulo. */
internal val CREATED: Instant = Instant.parse("2026-11-27T09:00:00Z")

@Suppress("LongParameterList") // os campos da tarefa que os testes variam
internal fun hkTask(
    id: String = TASK_A,
    date: BusinessDate = day(27),
    room: String? = ROOM_101,
    area: String? = null,
    status: String = "PENDING",
    source: String = "CHECKOUT",
    priority: Int = 3,
    credits: Int = 2,
    arrival: Boolean = false,
    employee: String? = null,
    notes: String? = null,
    refusal: String? = null,
    startedAt: Instant? = null,
    finishedAt: Instant? = null,
    version: Long? = null,
) = HousekeepingTask(
    id = id,
    date = date,
    roomId = room,
    areaId = area,
    cleaningTypeId = CHECKOUT_TYPE,
    status = status,
    source = source,
    priority = priority,
    credits = credits,
    arrivalExpected = arrival,
    assignedEmployeeId = employee,
    assignmentPosition = employee?.let { 1 },
    notes = notes,
    refusalReason = refusal,
    hasConflict = false,
    createdAt = CREATED,
    startedAt = startedAt,
    finishedAt = finishedAt,
    version = version,
)

internal fun taskEvent(
    id: String,
    version: Long = 2,
) = RealtimeEvent.Message(HK_TOPIC, TASK_EVENT, id, version)

/**
 * A porta das tarefas num teste: as páginas por data e cursor, a tarefa por id, os nomes (tipos, áreas e UHs), a data
 * operacional, o stream, a avulsa e as leituras pedidas. As leituras "presas" esperam o teste completar, na ordem do
 * pedido. A avulsa criada volta `PENDING`, `AD_HOC`, com o id [REQUESTED] e a versão 1.
 */
@Suppress("TooManyFunctions") // uma operação por leitura da porta, mais o stream
internal class FakeHousekeepingTasksSource : HousekeepingTasksSource {
    var businessDate: BusinessDate = day(27)
    var zone: ZoneId? = SAO_PAULO

    /** As páginas pela data e pelo cursor pedidos (nulo: a primeira). */
    val pages = mutableMapOf<Pair<BusinessDate, String?>, Page<HousekeepingTask>>()

    /** A tarefa por id, como a leitura por id a devolve (com a versão do `ETag`). */
    val byId = mutableMapOf<String, HousekeepingTask>()

    val heldPages = ArrayDeque<CompletableDeferred<Page<HousekeepingTask>>>()
    val heldTasks = ArrayDeque<CompletableDeferred<HousekeepingTask>>()
    val heldRequests = ArrayDeque<CompletableDeferred<Unit>>()

    var tasksFailure: Exception? = null
    var taskFailure: Exception? = null
    var namesFailure: Exception? = null
    var requestFailure: Exception? = null

    var cleaningTypes = listOf(CleaningType(CHECKOUT_TYPE, "Limpeza de saída", "CHECKOUT_CLEANING", true))
    var areas = listOf(CommonArea(LOBBY, "Lobby", true))
    var rooms = mapOf(ROOM_101 to "101")

    val listRequests = mutableListOf<Pair<BusinessDate, String?>>()
    val taskRequests = mutableListOf<String>()
    val limits = mutableSetOf<Int>()
    var typesRequests = 0
    var areasRequests = 0
    var roomsRequests = 0
    var businessDayRequests = 0
    val requests = mutableListOf<TaskRequest>()

    var subscriptions = 0
    var activeSubscriptions = 0
    val subscribedTopics = mutableListOf<Set<String>>()
    private val subscribers = mutableListOf<Channel<RealtimeEvent>>()

    fun emit(event: RealtimeEvent) {
        subscribers.toList().forEach { it.trySend(event) }
    }

    override suspend fun tasksOf(
        date: BusinessDate,
        cursor: String?,
        limit: Int,
    ): Page<HousekeepingTask> {
        listRequests += date to cursor
        limits += limit
        heldPages.removeFirstOrNull()?.let { return it.await() }
        tasksFailure?.let { throw it }
        return pages[date to cursor] ?: Page(emptyList(), null)
    }

    override suspend fun task(id: String): HousekeepingTask {
        taskRequests += id
        heldTasks.removeFirstOrNull()?.let { return it.await() }
        taskFailure?.let { throw it }
        return byId[id] ?: error("tarefa fora do servidor de mentira")
    }

    override suspend fun cleaningTypes(): List<CleaningType> {
        typesRequests++
        namesFailure?.let { throw it }
        return cleaningTypes
    }

    override suspend fun areas(): List<CommonArea> {
        areasRequests++
        namesFailure?.let { throw it }
        return areas
    }

    override suspend fun roomNumbers(): Map<String, String> {
        roomsRequests++
        namesFailure?.let { throw it }
        return rooms
    }

    override suspend fun request(input: TaskRequest): HousekeepingTask {
        requests += input
        heldRequests.removeFirstOrNull()?.await()
        requestFailure?.let { throw it }
        return hkTask(
            REQUESTED,
            date = input.date,
            room = input.roomId,
            area = input.areaId,
            source = "AD_HOC",
            notes = input.notes,
            version = 1,
        )
    }

    override suspend fun businessDay(): BusinessDay {
        businessDayRequests++
        return BusinessDay(businessDate, zone)
    }

    override fun events(topics: Set<String>): Flow<RealtimeEvent> =
        flow {
            subscriptions++
            activeSubscriptions++
            subscribedTopics += topics
            val events = Channel<RealtimeEvent>(Channel.UNLIMITED)
            subscribers += events
            try {
                for (event in events) emit(event)
            } finally {
                subscribers -= events
                activeSubscriptions--
            }
        }
}
