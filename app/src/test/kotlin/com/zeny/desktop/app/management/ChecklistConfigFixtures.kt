package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.ChecklistRoutineInput
import com.zeny.desktop.core.facade.ChecklistTemplateInput
import com.zeny.desktop.core.facade.Department
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.ApplicabilityRuleDto
import com.zeny.desktop.sdk.model.AreaResponse
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistRoutineResponse
import com.zeny.desktop.sdk.model.ChecklistSectionDto
import com.zeny.desktop.sdk.model.ChecklistSubjectDto
import com.zeny.desktop.sdk.model.ChecklistTemplateResponse
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import com.zeny.desktop.sdk.model.ChecklistVersionResponse
import com.zeny.desktop.sdk.model.ChecklistVersionSummaryResponse
import com.zeny.desktop.sdk.model.ChoiceOptionDto
import com.zeny.desktop.sdk.model.CleaningTypeResponse
import com.zeny.desktop.sdk.model.ItemActionDto
import com.zeny.desktop.sdk.model.ItemConditionDto
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import java.time.DayOfWeek
import kotlin.uuid.Uuid

internal const val TEMPLATE_A = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc101"
internal const val TEMPLATE_B = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc102"
internal const val TEMPLATE_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc103"
internal const val ROUTINE_A = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc201"
internal const val ROUTINE_B = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc202"
internal const val ROUTINE_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc203"
internal const val DEPARTMENT_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc301"
internal const val DEPARTMENT_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc302"
private const val STAMP = "2026-11-12T10:00:00Z"

@Suppress("LongParameterList") // o item lido, campo a campo
internal fun readItemDto(
    key: String,
    type: ChecklistItemDto.Type = ChecklistItemDto.Type.CHECK,
    label: String = "Rótulo $key",
    options: List<Pair<String, String>> = emptyList(),
    actions: List<ItemActionDto> = emptyList(),
    visibleWhen: ItemConditionDto? = null,
    required: Boolean = false,
    unit: String? = null,
) = ChecklistItemDto(
    actions = actions,
    key = key,
    label = label,
    options = options.map { (optionLabel, value) -> ChoiceOptionDto(optionLabel, value) },
    required = required,
    type = type,
    unit = Option.Some(unit),
    visibleWhen = Option.Some(visibleWhen),
)

internal fun sectionDto(
    title: String,
    items: List<ChecklistItemDto>,
) = ChecklistSectionDto(items, title)

@Suppress("LongParameterList") // o modelo lido, campo a campo
internal fun checklistTemplateResponse(
    id: String = TEMPLATE_A,
    name: String = "Limpeza de saída",
    context: ChecklistTemplateResponse.Context = ChecklistTemplateResponse.Context.HOUSEKEEPING,
    sections: List<ChecklistSectionDto> = emptyList(),
    applicability: List<ApplicabilityRuleDto> = emptyList(),
    active: Boolean = true,
    publishedVersion: Int? = null,
    unpublished: Boolean = true,
) = ChecklistTemplateResponse(
    active = active,
    applicability = applicability,
    context = context,
    createdAt = STAMP,
    hasUnpublishedChanges = unpublished,
    id = Uuid.parse(id),
    name = name,
    publishedAt = Option.Some(publishedVersion?.let { STAMP }),
    publishedVersion = Option.Some(publishedVersion),
    sections = sections,
    updatedAt = STAMP,
)

internal fun ChecklistTemplateResponse.summary() =
    ChecklistTemplateSummaryResponse(
        active = active,
        context = ChecklistTemplateSummaryResponse.Context.fromSerial(context.value),
        createdAt = createdAt,
        hasUnpublishedChanges = hasUnpublishedChanges,
        id = id,
        name = name,
        publishedAt = publishedAt,
        publishedVersion = publishedVersion,
        updatedAt = updatedAt,
        version = 1,
    )

@Suppress("LongParameterList") // a rotina lida, campo a campo
internal fun checklistRoutineResponse(
    id: String = ROUTINE_A,
    name: String = "Faxina da manhã",
    templateId: String = TEMPLATE_B,
    departmentId: String = DEPARTMENT_1,
    frequency: ChecklistRoutineResponse.Frequency = ChecklistRoutineResponse.Frequency.DAILY,
    weekdays: List<DayOfWeek> = emptyList(),
    dueAt: String = "06:00",
    location: ChecklistSubjectDto? = null,
    active: Boolean = true,
) = ChecklistRoutineResponse(
    active = active,
    createdAt = STAMP,
    departmentId = Uuid.parse(departmentId),
    dueAt = dueAt,
    frequency = frequency,
    id = Uuid.parse(id),
    location = Option.Some(location),
    name = name,
    templateId = Uuid.parse(templateId),
    updatedAt = STAMP,
    version = 1,
    weekdays = weekdays.map { ChecklistRoutineResponse.WeekdaysItem.fromSerial(it.name) },
)

/** Servidor de mentira dos modelos de checklist: a lista é o estado; cada escrita é registrada. */
internal class FakeChecklistConfigSource : ChecklistConfigSource {
    val templates =
        mutableListOf(
            checklistTemplateResponse(
                TEMPLATE_B,
                "Vistoria",
                ChecklistTemplateResponse.Context.INSPECTION,
                sections = listOf(sectionDto("Quarto", listOf(readItemDto("limpo")))),
                publishedVersion = 2,
            ),
            checklistTemplateResponse(
                TEMPLATE_A,
                "limpeza de saída",
                sections =
                    listOf(
                        sectionDto(
                            "Banheiro",
                            listOf(readItemDto("toalhas"), readItemDto("foto", ChecklistItemDto.Type.PHOTO)),
                        ),
                    ),
                active = false,
            ),
        )
    var roomTypes = listOf(roomTypeResponse(ROOM_TYPE_STANDARD, "Standard"), roomTypeResponse(ROOM_TYPE_SUITE, "Suíte"))
    var areas = listOf(areaResponse(AREA_1, "Piscina"))
    var cleaningTypes = listOf(cleaningTypeResponse())
    val routines = mutableListOf(checklistRoutineResponse())
    var departments = listOf(Department(DEPARTMENT_1, "Governança"), Department(DEPARTMENT_2, "Manutenção"))
    var rooms = listOf(roomResponse())
    val routineCreates = mutableListOf<ChecklistRoutineInput>()
    val routineUpdates = mutableListOf<Triple<String, String, ChecklistRoutineInput>>()
    var routineOneReads = 0
    var routineListReads = 0
    var roomTypesFail = false
    var listReads = 0
    var roomTypeReads = 0
    val oneReads = mutableListOf<String>()
    val creates = mutableListOf<ChecklistTemplateInput>()
    val updates = mutableListOf<Triple<String, String, ChecklistTemplateInput>>()
    val toggles = mutableListOf<String>()
    val publishes = mutableListOf<Pair<String, String>>()
    val frozen = mutableMapOf<String, MutableList<ChecklistVersionResponse>>()
    var versionReads = 0
    var gate: CompletableDeferred<Unit>? = null
    var failWith: Exception? = null

    override suspend fun templates(): List<ChecklistTemplateSummaryResponse> {
        listReads++
        return templates.map { it.summary() }
    }

    override suspend fun template(id: String): RegistryVersion<ChecklistTemplateResponse> {
        oneReads += id
        return RegistryVersion(templates.first { it.id.toString() == id }, "\"t${oneReads.size}\"")
    }

    override suspend fun createTemplate(input: ChecklistTemplateInput): RegistryVersion<ChecklistTemplateResponse> {
        creates += input
        gate?.await()
        failWith?.let { throw it }
        val created =
            checklistTemplateResponse(TEMPLATE_NEW, input.name, input.context, input.sections, input.applicability)
        templates += created
        return RegistryVersion(created, "\"c1\"")
    }

    override suspend fun updateTemplate(
        id: String,
        etag: String,
        input: ChecklistTemplateInput,
    ): RegistryVersion<ChecklistTemplateResponse> {
        updates += Triple(id, etag, input)
        failWith?.let { throw it }
        val old = templates.first { it.id.toString() == id }
        val saved =
            old.copy(
                name = input.name,
                sections = input.sections,
                applicability = input.applicability,
                hasUnpublishedChanges = true,
            )
        templates.replaceAll { if (it.id == old.id) saved else it }
        return RegistryVersion(saved, "\"u${updates.size}\"")
    }

    override suspend fun deactivateTemplate(id: String): ChecklistTemplateResponse = toggle(id, false)

    override suspend fun reactivateTemplate(id: String): ChecklistTemplateResponse = toggle(id, true)

    override suspend fun publishTemplate(
        id: String,
        etag: String,
    ): ChecklistVersionResponse {
        publishes += id to etag
        gate?.await()
        failWith?.let { throw it }
        val old = templates.first { it.id.toString() == id }
        val number = (old.publishedVersion as? Option.Some)?.value.let { (it ?: 0) + 1 }
        val version =
            ChecklistVersionResponse(
                applicability = old.applicability,
                context = ChecklistVersionResponse.Context.fromSerial(old.context.value),
                id = Uuid.parse(TEMPLATE_NEW),
                name = old.name,
                number = number,
                publishedAt = STAMP,
                sections = old.sections,
                templateId = old.id,
            )
        frozen.getOrPut(id) { mutableListOf() }.add(0, version)
        templates.replaceAll {
            if (it === old) {
                old.copy(publishedVersion = Option.Some(number), hasUnpublishedChanges = false)
            } else {
                it
            }
        }
        return version
    }

    override suspend fun versions(id: String): List<ChecklistVersionSummaryResponse> {
        versionReads++
        failWith?.let { throw it }
        return frozen[id].orEmpty().map {
            ChecklistVersionSummaryResponse(
                id = it.id,
                name = it.name,
                number = it.number,
                publishedAt = it.publishedAt,
            )
        }
    }

    override suspend fun version(
        id: String,
        number: Int,
    ): ChecklistVersionResponse = frozen.getValue(id).first { it.number == number }

    override suspend fun routines(): List<ChecklistRoutineResponse> {
        routineListReads++
        return routines.toList()
    }

    override suspend fun routine(id: String): RegistryVersion<ChecklistRoutineResponse> {
        routineOneReads++
        return RegistryVersion(routines.first { it.id.toString() == id }, "\"r$routineOneReads\"")
    }

    override suspend fun createRoutine(input: ChecklistRoutineInput): RegistryVersion<ChecklistRoutineResponse> {
        routineCreates += input
        gate?.await()
        failWith?.let { throw it }
        val created = routineOf(ROUTINE_NEW, input)
        routines += created
        return RegistryVersion(created, "\"rc\"")
    }

    override suspend fun updateRoutine(
        id: String,
        etag: String,
        input: ChecklistRoutineInput,
    ): RegistryVersion<ChecklistRoutineResponse> {
        routineUpdates += Triple(id, etag, input)
        gate?.await()
        failWith?.let { throw it }
        val saved = routineOf(id, input)
        routines.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"ru${routineUpdates.size}\"")
    }

    override suspend fun deactivateRoutine(id: String): ChecklistRoutineResponse = toggleRoutine(id, false)

    override suspend fun reactivateRoutine(id: String): ChecklistRoutineResponse = toggleRoutine(id, true)

    override suspend fun departments(): List<Department> = departments

    override suspend fun rooms(): List<RoomResponse> = rooms

    private fun routineOf(
        id: String,
        input: ChecklistRoutineInput,
    ) = checklistRoutineResponse(
        id,
        input.name,
        input.templateId,
        input.departmentId,
        input.frequency,
        input.weekdays,
        input.dueAt,
        input.location,
    )

    private fun toggleRoutine(
        id: String,
        active: Boolean,
    ): ChecklistRoutineResponse {
        toggles += "${if (active) "reactivate" else "deactivate"}-routine:$id"
        failWith?.let { throw it }
        val old = routines.first { it.id.toString() == id }
        return old.copy(active = active).also { new -> routines.replaceAll { if (it === old) new else it } }
    }

    override suspend fun roomTypes(): List<RoomTypeResponse> {
        roomTypeReads++
        check(!roomTypesFail) { "sem leitura" }
        return roomTypes
    }

    override suspend fun areas(): List<AreaResponse> = areas

    override suspend fun cleaningTypes(): List<CleaningTypeResponse> = cleaningTypes

    private fun toggle(
        id: String,
        active: Boolean,
    ): ChecklistTemplateResponse {
        toggles += "${if (active) "reactivate" else "deactivate"}:$id"
        failWith?.let { throw it }
        val old = templates.first { it.id.toString() == id }
        return old.copy(active = active).also { new -> templates.replaceAll { if (it === old) new else it } }
    }
}
