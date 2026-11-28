package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.RestrictionField
import com.zeny.desktop.sdk.model.EffectiveRestrictionResponse
import com.zeny.desktop.sdk.model.RatePlanResponse
import com.zeny.desktop.sdk.model.RestrictionDayResponse
import com.zeny.desktop.sdk.model.RestrictionValuesDto
import com.zeny.desktop.sdk.model.RestrictionsResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import com.zeny.desktop.sdk.model.SeasonResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

/** Um campo de restrição de uma data, com o texto em pt-BR; [inherited] é o campo efetivo que veio do plano. */
data class RestrictionCell(
    val field: RestrictionField,
    val text: String,
    val inherited: Boolean = false,
)

/** Uma data com restrição gravada: a geral do plano, a do tipo de UH escolhido e a efetiva dele. */
data class RestrictionDay(
    val date: LocalDate,
    val general: List<RestrictionCell>,
    val specific: List<RestrictionCell>,
    val effective: List<RestrictionCell>,
)

/**
 * A aba "Restrições" da seção "Tarifas": o plano, o tipo de UH e o mês escolhidos e as datas do mês com restrição
 * gravada (uma leitura do mês do tipo escolhido; a última leitura vale), com a geral do plano, a do tipo e a efetiva,
 * marcando o que a efetiva herdou do plano. A gravação em massa abre em [bulk] e, no sucesso, o mês é relido. Escreve
 * com `rates.restrictions.manage`; sem ela, só leitura.
 */
@Suppress("LongParameterList", "TooManyFunctions") // fontes, escopo, permissões, relógio e a navegação
class RestrictionGridState(
    private val registry: RateRegistrySource,
    private val pricing: RatePricingSource,
    private val scope: CoroutineScope,
    private val permissions: Set<String>,
    private val today: () -> LocalDate = { LocalDate.now() },
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false
    private var readId = 0
    private var allRoomTypes = emptyList<RoomTypeResponse>()
    private var seasons = emptyList<SeasonResponse>()

    var plans by mutableStateOf<List<RatePlanResponse>>(emptyList())
        private set
    var planId by mutableStateOf("")
        private set
    var roomTypeId by mutableStateOf("")
        private set
    var month: YearMonth by mutableStateOf(YearMonth.from(today()))
        private set
    var days by mutableStateOf<List<RestrictionDay>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** A gravação em massa aberta, ou `null`. */
    var bulk by mutableStateOf<RestrictionBulkState?>(null)
        private set

    private var roomTypesNotice: String? = null
    private val plan: RatePlanResponse? get() = plans.firstOrNull { it.id.toString() == planId }

    /** Os tipos de UH do plano escolhido. */
    val roomTypes: List<RoomTypeResponse>
        get() = plan?.roomTypeIds.orEmpty().mapNotNull { id -> allRoomTypes.firstOrNull { it.id == id } }

    /** O mês já foi lido e não tem restrição gravada. */
    val empty: Boolean get() = days.isEmpty() && !loading && planId.isNotEmpty() && message == null

    /** Tem `rates.restrictions.manage`; sem ela, a aba é só leitura. */
    val canManage: Boolean = RATES_RESTRICTIONS_MANAGE in permissions

    init {
        ownScope.launch { loadChoices() }
    }

    fun choosePlan(id: String) {
        if (id == planId || plans.none { it.id.toString() == id }) return
        closeBulk()
        planId = id
        roomTypeId =
            roomTypes
                .firstOrNull()
                ?.id
                ?.toString()
                .orEmpty()
        reload()
    }

    fun chooseRoomType(id: String) {
        if (id == roomTypeId || roomTypes.none { it.id.toString() == id }) return
        roomTypeId = id
        reload()
    }

    fun previousMonth() {
        month = month.minusMonths(1)
        reload()
    }

    fun nextMonth() {
        month = month.plusMonths(1)
        reload()
    }

    fun openBulk() {
        if (!canManage || bulk != null || planId.isEmpty()) return
        val selection = RateSelectionState(roomTypes, seasons)
        if (roomTypeId.isNotEmpty()) selection.toggleRoomType(roomTypeId)
        bulk = RestrictionBulkState(pricing, scope, permissions, planId, selection, ::reload)
    }

    fun closeBulk() {
        bulk?.close()
        bulk = null
    }

    /** Relê o mês do tipo escolhido; só a última leitura vale. */
    fun reload() {
        if (closed || planId.isEmpty() || roomTypeId.isEmpty()) {
            days = emptyList()
            if (!closed && planId.isNotEmpty()) message = roomTypesNotice ?: RateRegistryText.PLAN_WITHOUT_ROOM_TYPES
            return
        }
        val id = ++readId
        val reading = Triple(planId, month, roomTypeId)
        loading = true
        ownScope.launch {
            try {
                val read =
                    pricing.restrictions(
                        reading.first,
                        reading.second.atDay(1),
                        reading.second.atEndOfMonth(),
                        reading.third,
                    )
                currentCoroutineContext().ensureActive()
                if (id == readId) show(read, reading.third)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (id == readId) {
                    message = e.asApiError().userMessage
                    days = emptyList()
                }
            } finally {
                if (id == readId) loading = false
            }
        }
    }

    fun close() {
        closed = true
        closeBulk()
        jobs.cancel()
    }

    override fun toString(): String = "RestrictionGridState(plan=$planId, month=$month)"

    private suspend fun loadChoices() {
        try {
            // Os planos e as temporadas não dependem de `rooms.registry.read`; só os nomes dos tipos de UH.
            plans = registry.ratePlans().sortedBy { it.name.lowercase() }
            seasons = readOr(emptyList()) { registry.seasons() }
            if (ROOMS_REGISTRY_READ in permissions) {
                allRoomTypes = readOr(emptyList()) { registry.roomTypes() }
            } else {
                roomTypesNotice = RateRegistryText.NO_ROOM_TYPES_PERMISSION
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            message = e.asApiError().userMessage
            return
        }
        plans.firstOrNull { it.active }?.let { choosePlan(it.id.toString()) }
    }

    private fun show(
        read: RestrictionsResponse,
        typeId: String,
    ) {
        message = null
        days = read.items.sortedBy { it.date }.map { dayOf(it, typeId) }
    }

    private fun dayOf(
        item: RestrictionDayResponse,
        typeId: String,
    ): RestrictionDay {
        val type = item.roomTypes.firstOrNull { it.roomTypeId.toString() == typeId }
        return RestrictionDay(
            date = LocalDate.parse(item.date),
            general =
                item.general
                    .known()
                    ?.let(::cellsOf)
                    .orEmpty(),
            specific =
                type
                    ?.specific
                    ?.known()
                    ?.let(::cellsOf)
                    .orEmpty(),
            effective = type?.effective?.let(::effectiveCells).orEmpty(),
        )
    }

    /** Os campos informados de uma restrição, na ordem dos campos. */
    private fun cellsOf(values: RestrictionValuesDto): List<RestrictionCell> =
        listOfNotNull(
            values.closed.known()?.let { cell(RestrictionField.CLOSED, it) },
            values.closedToArrival.known()?.let { cell(RestrictionField.CLOSED_TO_ARRIVAL, it) },
            values.closedToDeparture.known()?.let { cell(RestrictionField.CLOSED_TO_DEPARTURE, it) },
            values.minStay.known()?.let { cell(RestrictionField.MIN_STAY, it) },
            values.maxStay.known()?.let { cell(RestrictionField.MAX_STAY, it) },
            values.minAdvanceDays.known()?.let { cell(RestrictionField.MIN_ADVANCE_DAYS, it) },
            values.maxAdvanceDays.known()?.let { cell(RestrictionField.MAX_ADVANCE_DAYS, it) },
        )

    /** A restrição efetiva: o que vale (booleano ligado ou exceção do tipo, ou número) e se veio do plano. */
    private fun effectiveCells(effective: EffectiveRestrictionResponse): List<RestrictionCell> {
        val fromType =
            effective.fromRoomType.mapNotNull {
                RestrictionField.entries.firstOrNull { f ->
                    f.name ==
                        it.value
                }
            }

        fun flag(
            field: RestrictionField,
            value: Boolean,
        ) = if (value || field in fromType) cell(field, value, field !in fromType) else null

        fun number(
            field: RestrictionField,
            value: Int?,
        ) = value?.let { cell(field, it, field !in fromType) }
        return listOfNotNull(
            flag(RestrictionField.CLOSED, effective.closed),
            flag(RestrictionField.CLOSED_TO_ARRIVAL, effective.closedToArrival),
            flag(RestrictionField.CLOSED_TO_DEPARTURE, effective.closedToDeparture),
            number(RestrictionField.MIN_STAY, effective.minStay.known()),
            number(RestrictionField.MAX_STAY, effective.maxStay.known()),
            number(RestrictionField.MIN_ADVANCE_DAYS, effective.minAdvanceDays.known()),
            number(RestrictionField.MAX_ADVANCE_DAYS, effective.maxAdvanceDays.known()),
        )
    }

    private fun cell(
        field: RestrictionField,
        value: Any,
        inherited: Boolean = false,
    ) = RestrictionCell(field, RestrictionText.cellText(field, value), inherited)
}
