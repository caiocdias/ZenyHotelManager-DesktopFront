package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.MoneyInput
import com.zeny.desktop.sdk.model.DailyRatePriceResponse
import com.zeny.desktop.sdk.model.RatePlanResponse
import com.zeny.desktop.sdk.model.RatePricesResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import com.zeny.desktop.sdk.model.SeasonResponse
import com.zeny.desktop.sdk.model.UnpricedByDerivationResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

/** O preço de uma faixa de criança de uma data, já em BRL. */
data class PriceChild(
    val label: String,
    val amount: String,
)

/**
 * Uma data da grade: os valores em BRL (ou `null`), [noPrice] se a data não tem preço, [unpricedByDerivation] com as
 * ocupações sem preço pela derivação e [obsolete] com as faixas que o hotel não usa mais ("não valem").
 */
data class PriceDay(
    val date: LocalDate,
    val oneAdult: String?,
    val twoAdults: String?,
    val extraAdult: String?,
    val children: List<PriceChild>,
    val noPrice: Boolean,
    val unpricedByDerivation: List<String>,
    val obsolete: List<String>,
)

/**
 * A aba "Preços" da seção "Tarifas": o plano, o tipo de UH e o mês escolhidos e a grade das datas do mês em BRL (uma
 * leitura do mês do tipo escolhido; a última leitura vale). Plano derivado (pelo cadastro ou pela leitura) é só
 * leitura, com o aviso. Gravar e retirar em massa abrem em [bulk] e, no sucesso, a grade do mês é relida. Escreve com
 * `rates.prices.manage`; sem ela, só leitura.
 */
@Suppress("LongParameterList", "TooManyFunctions") // fontes, escopo, permissões, aprovação, relógio e a navegação
class PriceGridState(
    private val registry: RateRegistrySource,
    private val pricing: RatePricingSource,
    private val scope: CoroutineScope,
    private val permissions: Set<String>,
    private val approve: PriceApprove,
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
    var days by mutableStateOf<List<PriceDay>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    private var readDerived by mutableStateOf(false)

    /** A gravação e a retirada em massa abertas, ou `null`. */
    var bulk by mutableStateOf<PriceBulkState?>(null)
        private set

    private var roomTypesNotice: String? = null
    private val plan: RatePlanResponse? get() = plans.firstOrNull { it.id.toString() == planId }

    /** Os tipos de UH do plano escolhido. */
    val roomTypes: List<RoomTypeResponse>
        get() = plan?.roomTypeIds.orEmpty().mapNotNull { id -> allRoomTypes.firstOrNull { it.id == id } }

    /** O plano é derivado (pelo cadastro ou pelo que o servidor leu): os preços vêm do base. */
    val derived: Boolean get() = readDerived || plan?.let(::derivationOf) != null

    /** O aviso do plano derivado, ou `null`. */
    val notice: String? get() = RateRegistryText.PRICES_DERIVED.takeIf { derived }

    /** Tem `rates.prices.manage`; sem ela, a aba é só leitura. */
    val canManagePrices: Boolean = RATES_PRICES_MANAGE in permissions

    /** Pode gravar e retirar: `rates.prices.manage` e um plano que não é derivado. */
    val canWrite: Boolean get() = canManagePrices && !derived && plan != null

    init {
        ownScope.launch { loadChoices() }
    }

    fun choosePlan(id: String) {
        if (id == planId || plans.none { it.id.toString() == id }) return
        closeBulk()
        planId = id
        readDerived = false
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
        if (!canWrite || bulk != null) return
        val selection = RateSelectionState(roomTypes, seasons)
        if (roomTypeId.isNotEmpty()) selection.toggleRoomType(roomTypeId)
        bulk = PriceBulkState(pricing, scope, permissions, planId, selection, approve, ::reload)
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
                    pricing.prices(
                        reading.first,
                        reading.second.atDay(1),
                        reading.second.atEndOfMonth(),
                        reading.third,
                    )
                currentCoroutineContext().ensureActive()
                if (id == readId) show(read, reading.second)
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

    override fun toString(): String = "PriceGridState(plan=$planId, month=$month)"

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
        read: RatePricesResponse,
        shown: YearMonth,
    ) {
        message = null
        readDerived = read.derived
        val byDate = read.items.associateBy { it.date }
        days =
            (1..shown.lengthOfMonth()).map { day ->
                val date = shown.atDay(day)
                dayOf(date, byDate[date.toString()])
            }
    }

    private fun dayOf(
        date: LocalDate,
        item: DailyRatePriceResponse?,
    ): PriceDay =
        PriceDay(
            date = date,
            oneAdult = item?.oneAdult?.known()?.let(::brl),
            twoAdults = item?.twoAdults?.known()?.let(::brl),
            extraAdult = item?.extraAdult?.known()?.let(::brl),
            children = item?.children.orEmpty().map { PriceChild(it.label, brl(it.amount)) },
            noPrice = item == null,
            unpricedByDerivation =
                item
                    ?.unpricedByDerivation
                    ?.known()
                    ?.let(::unpricedLabels)
                    .orEmpty(),
            obsolete =
                item?.obsoleteChildren.orEmpty().map {
                    "${childBandLabel(it.minAge, it.maxAge)}: ${brl(it.amount)}"
                },
        )

    private fun unpricedLabels(unpriced: UnpricedByDerivationResponse): List<String> =
        listOfNotNull(
            RateRegistryText.ONE_ADULT.takeIf { unpriced.oneAdult },
            RateRegistryText.TWO_ADULTS.takeIf { unpriced.twoAdults },
            RateRegistryText.EXTRA_ADULT.takeIf { unpriced.extraAdult },
        ) + unpriced.children.map { childBandLabel(it.minAge, it.maxAge) }

    private fun brl(amount: String): String =
        runCatching { MoneyInput.format(Money.parse(amount)) }.getOrDefault(amount)
}
