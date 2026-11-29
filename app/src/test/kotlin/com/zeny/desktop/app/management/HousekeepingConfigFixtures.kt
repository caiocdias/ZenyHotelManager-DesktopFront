package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CleaningLocation
import com.zeny.desktop.core.facade.CleaningTypeInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.ScheduledCleaningInput
import com.zeny.desktop.core.facade.ScheduledCleaningUpdateInput
import com.zeny.desktop.sdk.model.AreaResponse
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import com.zeny.desktop.sdk.model.CleaningCreditResponse
import com.zeny.desktop.sdk.model.CleaningTypeResponse
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import com.zeny.desktop.sdk.model.ScheduledCleaningResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import java.time.LocalDate
import kotlin.uuid.Uuid

internal const val CLEANING_TYPE_CHECKOUT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bb101"
internal const val CLEANING_TYPE_TURNDOWN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bb102"
internal const val CLEANING_TYPE_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bb103"
internal const val ROOM_TYPE_STANDARD = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bb201"
internal const val ROOM_TYPE_SUITE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bb202"
internal const val ROOM_TYPE_OLD = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bb203"
internal const val TEMPLATE_CLEANING = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bb301"
internal const val TEMPLATE_OTHER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bb302"
internal const val SCHEDULE_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bb401"
internal const val SCHEDULE_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bb402"
private const val STAMP = "2026-11-12T10:00:00Z"

@Suppress("LongParameterList") // o tipo lido, campo a campo
internal fun cleaningTypeResponse(
    id: String = CLEANING_TYPE_CHECKOUT,
    code: String = "CHECKOUT",
    name: String = "Saída",
    key: String? = "CHECKOUT",
    priority: Int = 3,
    requiresInspection: Boolean = true,
    linenChange: Int? = null,
    template: String? = null,
    credits: List<Pair<String, Int>> = listOf(ROOM_TYPE_STANDARD to 3),
    missing: List<String> = emptyList(),
    active: Boolean = true,
) = CleaningTypeResponse(
    active = active,
    checklistTemplateId = Option.Some(template?.let(Uuid::parse)),
    code = code,
    createdAt = STAMP,
    credits = credits.map { (room, value) -> CleaningCreditResponse(value, Uuid.parse(room)) },
    defaultPriority = priority,
    id = Uuid.parse(id),
    key = Option.Some(key),
    linenChangeEveryNights = Option.Some(linenChange),
    missingCreditRoomTypeIds = missing.map(Uuid::parse),
    name = name,
    requiresInspection = requiresInspection,
    updatedAt = STAMP,
)

@Suppress("LongParameterList") // a faxina lida, campo a campo
internal fun scheduledResponse(
    id: String = SCHEDULE_1,
    room: String? = ROOM_1,
    area: String? = null,
    type: String = CLEANING_TYPE_CHECKOUT,
    frequency: Int = 7,
    lastDone: String? = "2026-11-10",
    nextDue: String = "2026-11-17",
    active: Boolean = true,
) = ScheduledCleaningResponse(
    active = active,
    areaId = Option.Some(area?.let(Uuid::parse)),
    cleaningTypeId = Uuid.parse(type),
    createdAt = STAMP,
    frequencyDays = frequency,
    id = Uuid.parse(id),
    lastDoneOn = Option.Some(lastDone),
    nextDueOn = nextDue,
    roomId = Option.Some(room?.let(Uuid::parse)),
    updatedAt = STAMP,
)

internal fun templateSummary(
    id: String,
    name: String,
) = ChecklistTemplateSummaryResponse(
    active = true,
    context = ChecklistTemplateSummaryResponse.Context.HOUSEKEEPING,
    createdAt = STAMP,
    hasUnpublishedChanges = false,
    id = Uuid.parse(id),
    name = name,
    publishedVersion = Option.Some(1),
    updatedAt = STAMP,
    version = 1,
)

/** Servidor de mentira da governança: a lista é o estado; cada chamada de escrita é registrada. */
internal class FakeHousekeepingConfigSource : HousekeepingConfigSource {
    val types =
        mutableListOf(
            cleaningTypeResponse(),
            cleaningTypeResponse(
                CLEANING_TYPE_TURNDOWN,
                "TURNDOWN",
                "Abertura de cama",
                key = "TURNDOWN",
                credits = emptyList(),
                missing = listOf(ROOM_TYPE_STANDARD, ROOM_TYPE_SUITE),
                active = false,
            ),
        )
    var roomTypes =
        listOf(
            roomTypeResponse(id = ROOM_TYPE_STANDARD, name = "Standard"),
            roomTypeResponse(id = ROOM_TYPE_SUITE, name = "Suíte"),
            roomTypeResponse(id = ROOM_TYPE_OLD, name = "Antigo", active = false),
        )
    var templates =
        listOf(templateSummary(TEMPLATE_CLEANING, "Limpeza padrão"), templateSummary(TEMPLATE_OTHER, "Limpeza rápida"))
    val schedules = mutableListOf<ScheduledCleaningResponse>()
    var rooms = listOf(roomResponse(ROOM_1, "101"), roomResponse(ROOM_2, "102", active = false))
    var areas = listOf(areaResponse(AREA_1, "Piscina"), areaResponse(AREA_2, "Cozinha", active = false))
    var operationalDate: LocalDate = LocalDate.parse("2026-11-12")
    var operationalFails = false
    var scheduleReads = 0
    val scheduleOneReads = mutableListOf<String>()
    val scheduleCreates = mutableListOf<ScheduledCleaningInput>()
    val scheduleUpdates = mutableListOf<Triple<String, String, ScheduledCleaningUpdateInput>>()
    val scheduleToggles = mutableListOf<String>()
    var typeReads = 0
    var templateReads = 0
    val oneReads = mutableListOf<String>()
    val creates = mutableListOf<CleaningTypeInput>()
    val updates = mutableListOf<Triple<String, String, CleaningTypeInput>>()
    val toggles = mutableListOf<String>()

    /** Com valor, a criação espera por ele. */
    var gate: CompletableDeferred<Unit>? = null
    var failWith: Exception? = null

    override suspend fun cleaningTypes(activeOnly: Boolean): List<CleaningTypeResponse> {
        if (cleaningTypesFail) error("sem leitura")
        typeReads++
        return types.filter { !activeOnly || it.active }
    }

    override suspend fun cleaningType(id: String): RegistryVersion<CleaningTypeResponse> {
        oneReads += id
        return RegistryVersion(types.first { it.id.toString() == id }, "\"ct${oneReads.size}\"")
    }

    override suspend fun createCleaningType(input: CleaningTypeInput): RegistryVersion<CleaningTypeResponse> {
        creates += input
        gate?.await()
        failWith?.let { throw it }
        val created = typeOf(CLEANING_TYPE_NEW, input, key = null)
        types += created
        return RegistryVersion(created, "\"ctc1\"")
    }

    override suspend fun updateCleaningType(
        id: String,
        etag: String,
        input: CleaningTypeInput,
    ): RegistryVersion<CleaningTypeResponse> {
        updates += Triple(id, etag, input)
        failWith?.let { throw it }
        val old = types.first { it.id.toString() == id }
        val saved = typeOf(id, input, (old.key as? Option.Some)?.value)
        types.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"ctu${updates.size}\"")
    }

    override suspend fun deactivateCleaningType(id: String): CleaningTypeResponse = toggle(id, false)

    override suspend fun reactivateCleaningType(id: String): CleaningTypeResponse = toggle(id, true)

    override suspend fun housekeepingTemplates(): List<ChecklistTemplateSummaryResponse> {
        templateReads++
        return templates
    }

    var roomTypesFailWith: Exception? = null
    var cleaningTypesFail = false
    var roomTypeReads = 0

    override suspend fun roomTypes(): List<RoomTypeResponse> {
        roomTypeReads++
        roomTypesFailWith?.let { throw it }
        return roomTypes
    }

    override suspend fun scheduledCleanings(): List<ScheduledCleaningResponse> {
        scheduleReads++
        return schedules.toList()
    }

    override suspend fun scheduledCleaning(id: String): RegistryVersion<ScheduledCleaningResponse> {
        scheduleOneReads += id
        return RegistryVersion(schedules.first { it.id.toString() == id }, "\"sc${scheduleOneReads.size}\"")
    }

    override suspend fun createScheduledCleaning(
        input: ScheduledCleaningInput,
    ): RegistryVersion<ScheduledCleaningResponse> {
        scheduleCreates += input
        gate?.await()
        failWith?.let { throw it }
        val room = (input.location as? CleaningLocation.Room)?.roomId
        val area = (input.location as? CleaningLocation.Area)?.areaId
        val created =
            scheduledResponse(
                SCHEDULE_2,
                room,
                area,
                input.cleaningTypeId,
                input.frequencyDays,
                input.lastDoneOn?.toString(),
                dueOf(input.lastDoneOn, input.frequencyDays),
            )
        schedules += created
        return RegistryVersion(created, "\"scc1\"")
    }

    override suspend fun updateScheduledCleaning(
        id: String,
        etag: String,
        input: ScheduledCleaningUpdateInput,
    ): RegistryVersion<ScheduledCleaningResponse> {
        scheduleUpdates += Triple(id, etag, input)
        failWith?.let { throw it }
        val old = schedules.first { it.id.toString() == id }
        val last = (old.lastDoneOn as? Option.Some)?.value?.let(LocalDate::parse)
        val saved =
            old.copy(
                cleaningTypeId = Uuid.parse(input.cleaningTypeId),
                frequencyDays = input.frequencyDays,
                nextDueOn = dueOf(last, input.frequencyDays),
            )
        schedules.replaceAll { if (it.id == old.id) saved else it }
        return RegistryVersion(saved, "\"scu${scheduleUpdates.size}\"")
    }

    override suspend fun deactivateScheduledCleaning(id: String): ScheduledCleaningResponse = toggleSchedule(id, false)

    override suspend fun reactivateScheduledCleaning(id: String): ScheduledCleaningResponse = toggleSchedule(id, true)

    override suspend fun rooms(): List<RoomResponse> = rooms

    override suspend fun areas(): List<AreaResponse> = areas

    override suspend fun operationalDate(): LocalDate {
        check(!operationalFails) { "sem data operacional" }
        return operationalDate
    }

    private fun dueOf(
        last: LocalDate?,
        frequency: Int,
    ): String = (last?.plusDays(frequency.toLong()) ?: operationalDate).toString()

    private fun toggleSchedule(
        id: String,
        active: Boolean,
    ): ScheduledCleaningResponse {
        scheduleToggles += "${if (active) "reactivate" else "deactivate"}:$id"
        failWith?.let { throw it }
        val old = schedules.first { it.id.toString() == id }
        return old.copy(active = active).also { new -> schedules.replaceAll { if (it === old) new else it } }
    }

    private fun toggle(
        id: String,
        active: Boolean,
    ): CleaningTypeResponse {
        toggles += "${if (active) "reactivate" else "deactivate"}:$id"
        failWith?.let { throw it }
        if (!active && schedules.any { it.active && it.cleaningTypeId.toString() == id }) {
            throw ApiError.Problem(422, "CLEANING_TYPE_HAS_ACTIVE_SCHEDULES", null, emptyList())
        }
        val old = types.first { it.id.toString() == id }
        return old.copy(active = active).also { new -> types.replaceAll { if (it === old) new else it } }
    }

    private fun typeOf(
        id: String,
        input: CleaningTypeInput,
        key: String?,
    ) = cleaningTypeResponse(
        id,
        input.code,
        input.name,
        key,
        input.defaultPriority,
        input.requiresInspection,
        input.linenChangeEveryNights,
        input.checklistTemplateId,
        input.credits.map { it.roomTypeId to it.credits },
    )
}
