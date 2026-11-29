package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.OverbookingLimitInput
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.InventoryDayResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private const val FIELD_ROOM_TYPE = "roomTypeId"
private const val FIELD_ROOM_TYPES = "roomTypeIds"
private const val FIELD_FROM = "from"
private const val FIELD_TO = "to"
private const val FIELD_LIMIT = "limit"
private const val FIELD_WEEKDAYS = "weekdays"
private val LIMIT_FIELDS = setOf(FIELD_ROOM_TYPES, FIELD_FROM, FIELD_TO, FIELD_LIMIT, FIELD_WEEKDAYS)
private val LIMIT_RANGE = 0..50
private const val MAX_PERIOD_DAYS = 366L
private const val DEFAULT_QUERY_DAYS = 13L
private const val RECOUNT_DEFAULT_DAYS = 30L

/** Uma data do inventário do tipo consultado; [oversold] é o disponível negativo (mais vendido que o permitido). */
data class InventoryRow(
    val date: LocalDate,
    val total: Int,
    val sold: Int,
    val blocked: Int,
    val outOfOrder: Int,
    val limit: Int,
    val available: Int,
) {
    val oversold: Boolean get() = available < 0
}

/**
 * A aba "Inventário" da seção "Grupos": o tipo de UH e o período escolhidos e, por data, total, vendidas, bloqueadas,
 * em OOO, limite de overbooking e disponível (negativo é sobrevendido). A consulta mais recente vale. Com
 * `reservations.inventory.manage`, define o mesmo limite (0 a 50) para vários tipos num período e dias da semana
 * ("Todos os dias" vai como lista vazia, escolha explícita) e recontar um período (sem datas, o servidor decide);
 * depois do sucesso, a grade do tipo consultado é relida. As entradas inválidas são recusadas no campo, antes da
 * rede; uma escrita por vez. Sem a permissão de escrita, só consulta.
 */
@Suppress("TooManyFunctions") // a consulta, o limite, a recontagem e os campos de cada um
class InventoryState(
    private val source: GroupsSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    today: () -> LocalDate = { LocalDate.now() },
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false
    private var readId = 0
    private var shown: Triple<String, LocalDate, LocalDate>? = null

    /** Tem `reservations.inventory.manage`; sem ela, a aba só consulta. */
    val canManage: Boolean = RESERVATIONS_INVENTORY_MANAGE in permissions

    /** Os tipos de UH ativos, para as escolhas. */
    var roomTypes by mutableStateOf<List<RoomTypeResponse>>(emptyList())
        private set

    var roomTypeId by mutableStateOf("")
        private set
    var fromText by mutableStateOf(format(today()))
    var toText by mutableStateOf(format(today().plusDays(DEFAULT_QUERY_DAYS)))
    var rows by mutableStateOf<List<InventoryRow>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var errors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** A consulta terminou sem datas e sem aviso nem recusa. */
    val empty: Boolean get() = rows.isEmpty() && !loading && errors.isEmpty() && message == null

    /** O aviso da última ação (resultado ou recusa do servidor), em português. */
    var message by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    var limitTypes by mutableStateOf<Set<String>>(emptySet())
        private set
    var limitFromText by mutableStateOf("")
    var limitToText by mutableStateOf("")
    var limitText by mutableStateOf("")
    var limitAllDays by mutableStateOf(true)
        private set
    var limitDays by mutableStateOf<Set<DayOfWeek>>(emptySet())
        private set
    var limitErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    var recountFromText by mutableStateOf("")
    var recountToText by mutableStateOf("")
    var recountErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    init {
        ownScope.launch {
            loadRoomTypes()
            fillRecountPeriod()
        }
    }

    fun chooseRoomType(id: String) {
        if (roomTypes.any { it.id.toString() == id }) roomTypeId = id
    }

    fun toggleLimitType(id: String) {
        limitTypes = if (id in limitTypes) limitTypes - id else limitTypes + id
    }

    fun toggleLimitDay(day: DayOfWeek) {
        limitAllDays = false
        limitDays = if (day in limitDays) limitDays - day else limitDays + day
    }

    fun chooseAllLimitDays() {
        limitAllDays = true
        limitDays = emptySet()
    }

    /** Consulta o tipo e o período escolhidos; entrada inválida é recusada no campo, sem rede. */
    fun search() {
        if (closed) return
        message = null
        val found = mutableMapOf<String, String>()
        if (roomTypeId.isEmpty()) found[FIELD_ROOM_TYPE] = GroupsText.ROOM_TYPE_REQUIRED
        val period = periodOf(fromText, toText, found)
        errors = found
        if (found.isEmpty() && period != null) read(Triple(roomTypeId, period.first, period.second))
    }

    /** Define o limite de overbooking; uma escrita por vez, e só com `reservations.inventory.manage`. */
    fun submitLimit() {
        if (!canManage || closed || busy) return
        message = null
        val found = mutableMapOf<String, String>()
        val types = roomTypes.map { it.id.toString() }.filter { it in limitTypes }
        if (types.isEmpty()) found[FIELD_ROOM_TYPES] = GroupsText.ROOM_TYPES_REQUIRED
        val period = periodOf(limitFromText, limitToText, found)
        val limit =
            limitText
                .trim()
                .takeIf { it.all(Char::isDigit) }
                ?.toIntOrNull()
                ?.takeIf { it in LIMIT_RANGE }
        if (limit == null) found[FIELD_LIMIT] = GroupsText.LIMIT_INVALID
        if (!limitAllDays && limitDays.isEmpty()) found[FIELD_WEEKDAYS] = GroupsText.WEEKDAYS_REQUIRED
        limitErrors = found
        if (found.isNotEmpty() || period == null || limit == null) return
        val input =
            OverbookingLimitInput(
                types,
                period.first,
                period.second,
                limit,
                limitDays.takeUnless { limitAllDays }.orEmpty(),
            )
        write(onRefused = { refused -> limitErrors = refused.fieldErrors }) {
            val changed = source.setOverbookingLimit(input)
            GroupsText.limitResult(changed.changedRows, changed.matchedDates)
        }
    }

    /** Recontar o período (as datas em branco ficam com o servidor); uma escrita por vez. */
    fun recount() {
        if (!canManage || closed || busy) return
        message = null
        val found = mutableMapOf<String, String>()
        val period = periodOf(recountFromText, recountToText, found)
        recountErrors = found
        if (found.isNotEmpty() || period == null) return
        write(onRefused = { refused -> recountErrors = refused.fieldErrors }) {
            val done = source.recount(period.first, period.second)
            GroupsText.recountResult(done.changedRows, done.from, done.to, done.roomTypes)
        }
    }

    /** Relê a grade do tipo e do período já consultados, se houver (depois de um bloqueio novo, por exemplo). */
    fun reload() {
        if (!closed) shown?.let(::read)
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "InventoryState(roomType=$roomTypeId, busy=$busy)"

    /** O período da recontagem começa na data operacional e vai a 30 dias depois; a pessoa pode mudá-lo. */
    private suspend fun fillRecountPeriod() {
        val operational = readOr<LocalDate?>(null) { source.operationalDate() } ?: return
        if (recountFromText.isBlank() && recountToText.isBlank()) {
            recountFromText = format(operational)
            recountToText = format(operational.plusDays(RECOUNT_DEFAULT_DAYS))
        }
    }

    private suspend fun loadRoomTypes() {
        try {
            roomTypes = source.roomTypes().filter { it.active }.sortedBy { it.displayOrder }
            if (roomTypes.isEmpty()) message = GroupsText.NO_ROOM_TYPES
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            message = e.asApiError().userMessage
        }
    }

    /** Lê o inventário do tipo e do período; só a última leitura vale. */
    private fun read(query: Triple<String, LocalDate, LocalDate>) {
        val id = ++readId
        shown = query
        loading = true
        ownScope.launch {
            try {
                val read = source.inventory(query.first, query.second, query.third)
                currentCoroutineContext().ensureActive()
                if (id == readId) rows = read.items.sortedBy { it.date }.map(::rowOf)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (id == readId) {
                    message = e.asApiError().userMessage
                    rows = emptyList()
                }
            } finally {
                if (id == readId) loading = false
            }
        }
    }

    /** Executa uma escrita sozinha; no sucesso mostra o resultado e relê o inventário consultado. */
    private fun write(
        onRefused: (SaveFailure.Refused) -> Unit,
        send: suspend () -> String,
    ) {
        busy = true
        ownScope.launch {
            try {
                val result = send()
                currentCoroutineContext().ensureActive()
                message = result
                shown?.let(::read)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                when (val failure = saveFailureOf(e.asApiError(), LIMIT_FIELDS)) {
                    is SaveFailure.Stale -> {
                        message = failure.message
                    }

                    is SaveFailure.Refused -> {
                        onRefused(failure)
                        message = failure.message
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    private fun rowOf(day: InventoryDayResponse) =
        InventoryRow(
            LocalDate.parse(day.date),
            day.total,
            day.sold,
            day.blocked,
            day.outOfOrder,
            day.overbookingLimit,
            day.available,
        )

    /** O período digitado, ou `null` com a recusa em [found]. */
    private fun periodOf(
        fromTyped: String,
        toTyped: String,
        found: MutableMap<String, String>,
    ): Pair<LocalDate, LocalDate>? {
        val from = dateOf(fromTyped, FIELD_FROM, found)
        val to = dateOf(toTyped, FIELD_TO, found)
        if (from == null || to == null) return null
        if (to.isBefore(from)) {
            found[FIELD_TO] = GroupsText.PERIOD_ORDER
        } else if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_PERIOD_DAYS) {
            found[FIELD_TO] = GroupsText.PERIOD_TOO_LONG
        }
        return (from to to).takeIf { FIELD_TO !in found }
    }

    private fun dateOf(
        text: String,
        field: String,
        found: MutableMap<String, String>,
    ): LocalDate? =
        when (val parsed = DateInput.parse(text)) {
            is InputResult.Valid -> {
                parsed.value.value
            }

            else -> {
                found[field] = GroupsText.INVALID_DATE
                null
            }
        }

    private fun format(date: LocalDate): String = DateInput.format(BusinessDate(date))
}
