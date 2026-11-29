package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.CleaningLocation
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.ScheduledCleaningInput
import com.zeny.desktop.core.facade.ScheduledCleaningUpdateInput
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.AreaResponse
import com.zeny.desktop.sdk.model.CleaningTypeResponse
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.ScheduledCleaningResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import java.time.LocalDate

private const val SCHEDULE_LOCATION = "location"
private const val SCHEDULE_TYPE = "cleaningTypeId"
private const val SCHEDULE_FREQUENCY = "frequencyDays"
private const val SCHEDULE_LAST_DONE = "lastDoneOn"
private const val DEFAULT_FREQUENCY = "7"
private val FREQUENCY_RANGE = 1..365

/**
 * O que o formulário da faxina manda: o [location] e a [lastDoneOn] só na criação (na alteração vão `null` e nunca
 * seguem), mais o tipo e a frequência.
 */
data class ScheduledCleaningForm(
    val location: CleaningLocation?,
    val cleaningTypeId: String,
    val frequencyDays: Int,
    val lastDoneOn: LocalDate?,
)

/**
 * A aba "Faxinas programadas" da seção "Governança": a lista em ordem de próxima data (a do servidor, ativas e
 * inativas) e o formulário. Programar pede exatamente um local (UH ou área comum), o tipo de limpeza ativo, a
 * frequência (inteiro de 1 a 365) e a última faxina opcional (até a data operacional); alterar só oferece o tipo e a
 * frequência, com o local e a última faxina só para ler. A próxima data mostrada é sempre a que o servidor devolve,
 * nunca calculada aqui; reativar mantém a data antiga. Sem `rooms.registry.read`, o local aparece pelo identificador
 * curto e o formulário diz por que não lista as UHs e as áreas. Se a data operacional não vier, o servidor decide a
 * última faxina no futuro (`422`). Escreve com `housekeeping.config.manage`.
 */
@Suppress("TooManyFunctions") // a base pede uma função por papel; o resto é o formulário
class ScheduledCleaningsState(
    private val source: HousekeepingConfigSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<ScheduledCleaningResponse, ScheduledCleaningForm>(
        scope,
        permissions,
        HOUSEKEEPING_CONFIG_MANAGE,
        setOf(SCHEDULE_LOCATION, SCHEDULE_TYPE, SCHEDULE_FREQUENCY, SCHEDULE_LAST_DONE, "roomId", "areaId"),
        mapOf(
            "SCHEDULED_CLEANING_ALREADY_EXISTS" to SCHEDULE_TYPE,
            "CLEANING_TYPE_INACTIVE" to SCHEDULE_TYPE,
            "SCHEDULED_CLEANING_UNKNOWN_CLEANING_TYPE" to SCHEDULE_TYPE,
            "SCHEDULED_CLEANING_LOCATION_INACTIVE" to SCHEDULE_LOCATION,
            "SCHEDULED_CLEANING_LOCATION_INVALID" to SCHEDULE_LOCATION,
            "SCHEDULED_CLEANING_UNKNOWN_LOCATION" to SCHEDULE_LOCATION,
            "SCHEDULED_CLEANING_LAST_DONE_IN_FUTURE" to SCHEDULE_LAST_DONE,
        ),
    ) {
    /** A UH escolhida; `null` sem UH. Com [areaId] também preenchido, o envio é recusado. */
    var roomId by mutableStateOf<String?>(null)

    /** A área escolhida; `null` sem área. */
    var areaId by mutableStateOf<String?>(null)
    var frequency by mutableStateOf(DEFAULT_FREQUENCY)

    /** A última faxina digitada (dd/mm/aaaa, vazia: nunca feita); na alteração, só para ler. */
    var lastDoneText by mutableStateOf("")

    /** O tipo de limpeza escolhido; `null` enquanto não escolhido. */
    var cleaningTypeId by mutableStateOf<String?>(null)
        private set

    /** O formulário aberto altera uma faxina que já existe: só o tipo e a frequência mudam. */
    var editing by mutableStateOf(false)
        private set

    /** O local da faxina em alteração, só para ler ("UH 101", "Área Piscina"). */
    var locationLabel by mutableStateOf("")
        private set
    private var allTypes by mutableStateOf<List<CleaningTypeResponse>>(emptyList())
    private var rooms by mutableStateOf<List<RoomResponse>>(emptyList())
    private var areas by mutableStateOf<List<AreaResponse>>(emptyList())
    private var operationalDate: LocalDate? = null

    /** `false` quando a leitura dos tipos de limpeza falhou: o formulário não tem o que oferecer e diz por quê. */
    var typesRead by mutableStateOf(true)
        private set

    /** Lê as UHs e as áreas: exige `rooms.registry.read`; sem ela, o local fica pelo identificador curto. */
    val canListLocations = ROOMS_REGISTRY_READ in permissions

    /** O aviso do formulário sobre os locais que não dá para listar; vazio quando dá. */
    val locationsNote: String = if (canListLocations) "" else HousekeepingConfigText.LOCATIONS_NO_READ

    /** Os tipos que o formulário oferece: os ativos, mais o tipo da faxina aberta, mesmo inativo. */
    val offeredTypes: List<CleaningTypeResponse>
        get() = allTypes.filter { it.active || it.id.toString() == cleaningTypeId }

    val offeredRooms: List<RoomResponse> get() = rooms.filter { it.active }
    val offeredAreas: List<AreaResponse> get() = areas.filter { it.active }

    override val createdText = HousekeepingConfigText.SCHEDULE_CREATED
    override val savedText = HousekeepingConfigText.SCHEDULE_SAVED
    override val deactivatedText = HousekeepingConfigText.SCHEDULE_DEACTIVATED
    override val reactivatedText = HousekeepingConfigText.SCHEDULE_REACTIVATED

    init {
        reload()
    }

    /** Escolhe a UH e solta a área: o local é um só. */
    fun chooseRoom(id: String) {
        roomId = id
        areaId = null
    }

    /** Escolhe a área e solta a UH: o local é um só. */
    fun chooseArea(id: String) {
        areaId = id
        roomId = null
    }

    fun chooseType(id: String) {
        cleaningTypeId = id
    }

    /** O local da faxina: "UH 101" ou "Área Piscina"; sem a leitura, o identificador curto. */
    fun locationOf(item: ScheduledCleaningResponse): String {
        val room = (item.roomId as? Option.Some)?.value?.toString()
        val area = (item.areaId as? Option.Some)?.value?.toString()
        val roomNumber = rooms.firstOrNull { it.id.toString() == room }?.number
        val areaName = areas.firstOrNull { it.id.toString() == area }?.name
        return when {
            room != null -> "${HousekeepingConfigText.ROOM_PREFIX} ${roomNumber ?: HousekeepingConfigText.shortId(
                room,
            )}"

            area != null -> "${HousekeepingConfigText.AREA_PREFIX} ${areaName ?: HousekeepingConfigText.shortId(area)}"

            else -> ""
        }
    }

    /** O tipo de limpeza da faxina pelo nome; sem o tipo na lista, o identificador curto. */
    fun typeNameOf(item: ScheduledCleaningResponse): String {
        val id = item.cleaningTypeId.toString()
        return allTypes.firstOrNull { it.id.toString() == id }?.name ?: HousekeepingConfigText.shortId(id)
    }

    override suspend fun loadChoices() {
        val types = readOr<List<CleaningTypeResponse>?>(null) { source.cleaningTypes() }
        typesRead = types != null
        allTypes = types.orEmpty()
        operationalDate = readOr(null) { source.operationalDate() }
        if (canListLocations) {
            rooms = readOr(emptyList()) { source.rooms() }
            areas = readOr(emptyList()) { source.areas() }
        }
    }

    override suspend fun fetchAll(): List<ScheduledCleaningResponse> =
        source.scheduledCleanings().sortedWith(compareBy({ it.nextDueOn }, { it.id.toString() }))

    override suspend fun fetchOne(id: String): RegistryVersion<ScheduledCleaningResponse> = source.scheduledCleaning(id)

    override suspend fun create(input: ScheduledCleaningForm): RegistryVersion<ScheduledCleaningResponse> =
        source.createScheduledCleaning(
            ScheduledCleaningInput(
                checkNotNull(input.location),
                input.cleaningTypeId,
                input.frequencyDays,
                input.lastDoneOn,
            ),
        )

    override suspend fun update(
        id: String,
        input: ScheduledCleaningForm,
        etag: String,
    ): RegistryVersion<ScheduledCleaningResponse> =
        source.updateScheduledCleaning(
            id,
            etag,
            ScheduledCleaningUpdateInput(input.cleaningTypeId, input.frequencyDays),
        )

    override suspend fun setActive(
        item: ScheduledCleaningResponse,
        active: Boolean,
    ): ScheduledCleaningResponse =
        if (active) {
            source.reactivateScheduledCleaning(item.id.toString())
        } else {
            source.deactivateScheduledCleaning(item.id.toString())
        }

    override fun idOf(item: ScheduledCleaningResponse): String = item.id.toString()

    override fun isActive(item: ScheduledCleaningResponse): Boolean = item.active

    override fun nameOf(item: ScheduledCleaningResponse): String = "${locationOf(item)} · ${typeNameOf(item)}"

    override fun fill(item: ScheduledCleaningResponse?) {
        editing = item != null
        roomId = item?.roomId?.let { (it as? Option.Some)?.value }?.toString()
        areaId = item?.areaId?.let { (it as? Option.Some)?.value }?.toString()
        cleaningTypeId = item?.cleaningTypeId?.toString()
        frequency = item?.frequencyDays?.toString() ?: DEFAULT_FREQUENCY
        lastDoneText =
            item
                ?.lastDoneOn
                ?.let { (it as? Option.Some)?.value }
                ?.let(::formatIso)
                .orEmpty()
        locationLabel = item?.let(::locationOf).orEmpty()
    }

    override fun checked(errors: MutableMap<String, String>): ScheduledCleaningForm? {
        val type = cleaningTypeId
        if (type == null) errors[SCHEDULE_TYPE] = HousekeepingConfigText.CLEANING_TYPE_REQUIRED
        val days = strictInt(frequency, FREQUENCY_RANGE)
        if (days == null) errors[SCHEDULE_FREQUENCY] = HousekeepingConfigText.FREQUENCY_INVALID
        var location: CleaningLocation? = null
        var lastDone: LocalDate? = null
        if (!editing) {
            location = checkedLocation()
            if (location == null) errors[SCHEDULE_LOCATION] = HousekeepingConfigText.LOCATION_REQUIRED
            lastDone = checkedLastDone(errors)
        }
        if (errors.isNotEmpty()) return null
        return ScheduledCleaningForm(location, checkNotNull(type), checkNotNull(days), lastDone)
    }

    private fun checkedLocation(): CleaningLocation? {
        val room = roomId
        val area = areaId
        return when {
            room != null && area == null -> CleaningLocation.Room(room)
            area != null && room == null -> CleaningLocation.Area(area)
            else -> null
        }
    }

    /** A última faxina: vazia é `null`; data inválida ou depois da data operacional (quando se sabe) é recusada. */
    private fun checkedLastDone(errors: MutableMap<String, String>): LocalDate? {
        val parsed = DateInput.parse(lastDoneText).takeIf { lastDoneText.isNotBlank() }
        val date = (parsed as? InputResult.Valid)?.value?.value
        val today = operationalDate
        when {
            parsed != null && date == null -> {
                errors[SCHEDULE_LAST_DONE] = GroupsText.INVALID_DATE
            }

            date != null && today != null && date.isAfter(today) -> {
                errors[SCHEDULE_LAST_DONE] =
                    checkNotNull(HousekeepingConfigText.refusal("SCHEDULED_CLEANING_LAST_DONE_IN_FUTURE"))
            }
        }
        return date
    }

    private fun formatIso(iso: String): String = DateInput.format(BusinessDate(LocalDate.parse(iso)))
}
