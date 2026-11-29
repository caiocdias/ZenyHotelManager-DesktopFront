package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.sdk.model.ChecklistRoutineResponse
import com.zeny.desktop.sdk.model.ChecklistRoutineResponse.Frequency
import java.time.DayOfWeek

private val ROUTINE_TEXTS =
    RegistryListTexts("checklist-routines", ChecklistConfigText.ROUTINE_NEW, ChecklistConfigText.ROUTINE_READ_ONLY)

/** A aba "Rotinas": a lista com modelo, setor, frequência, horário e local, e o formulário. */
@Composable
fun ChecklistRoutinesScreen(state: ChecklistRoutinesState) {
    RegistryListScreen(
        state = state,
        texts = ROUTINE_TEXTS,
        rowText = { it.name },
        rowDetail = { routineSummary(state, it) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = ROUTINE_TEXTS.tag
            val enabled = !state.opening && !state.saving
            val errors = state.fieldErrors
            RegistryField(
                tag,
                "name",
                ChecklistConfigText.ROUTINE_NAME,
                state.name,
                errors["name"],
                enabled,
            ) { state.name = it }
            TemplateChoice(state, tag, enabled)
            errors["templateId"]?.let { FieldError(it, "$tag-error-templateId") }
            DepartmentChoice(state, tag, enabled)
            errors["departmentId"]?.let { FieldError(it, "$tag-error-departmentId") }
            FrequencyChoice(state, tag, enabled)
            errors["weekdays"]?.let { FieldError(it, "$tag-error-weekdays") }
            RegistryField(
                tag,
                "dueAt",
                ChecklistConfigText.DUE_AT,
                state.dueAtText,
                errors["dueAt"],
                enabled,
            ) { state.dueAtText = it }
            LocationChoice(state, tag, enabled)
            errors["location"]?.let { FieldError(it, "$tag-error-location") }
            RegistryFormActions(state, tag)
        }
    }
}

@Composable
private fun FieldError(
    message: String,
    tag: String,
) {
    Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(tag))
}

/** Os modelos que se oferecem (ativos e publicados, mais o lido); sem a leitura, o aviso. */
@Composable
private fun TemplateChoice(
    state: ChecklistRoutinesState,
    tag: String,
    enabled: Boolean,
) {
    Text(ChecklistConfigText.TEMPLATE)
    if (!state.canListTemplates) {
        Text(state.templatesNote, modifier = Modifier.testTag("$tag-templates-no-read"))
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.offeredTemplates.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.templateId == id,
                onClick = { state.chooseTemplate(id) },
                label = { Text(it.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-template-$id"),
            )
        }
    }
}

@Composable
private fun DepartmentChoice(
    state: ChecklistRoutinesState,
    tag: String,
    enabled: Boolean,
) {
    Text(ChecklistConfigText.DEPARTMENT)
    if (!state.canListDepartments) {
        Text(state.departmentsNote, modifier = Modifier.testTag("$tag-departments-no-read"))
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.offeredDepartments.forEach {
            FilterChip(
                selected = state.departmentId == it.id,
                onClick = { state.chooseDepartment(it.id) },
                label = { Text(it.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-department-${it.id}"),
            )
        }
    }
}

/** "Diária" ou "Semanal" e, na semanal, os dias (segunda primeiro). */
@Composable
private fun FrequencyChoice(
    state: ChecklistRoutinesState,
    tag: String,
    enabled: Boolean,
) {
    Text(ChecklistConfigText.FREQUENCY)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = state.frequency == Frequency.DAILY,
                onClick = { state.frequency = Frequency.DAILY },
                label = { Text(ChecklistConfigText.FREQUENCY_DAILY) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-frequency-DAILY"),
            )
            FilterChip(
                selected = state.frequency == Frequency.WEEKLY,
                onClick = { state.frequency = Frequency.WEEKLY },
                label = { Text(ChecklistConfigText.FREQUENCY_WEEKLY) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-frequency-WEEKLY"),
            )
        }
        if (state.frequency == Frequency.WEEKLY) {
            Text(ChecklistConfigText.WEEKDAYS)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DayOfWeek.entries.forEach { day ->
                    FilterChip(
                        selected = day in state.weekdays,
                        onClick = { state.toggleWeekday(day) },
                        label = { Text(ChecklistConfigText.weekday(day)) },
                        enabled = enabled,
                        modifier = Modifier.testTag("$tag-weekday-${day.name}"),
                    )
                }
            }
        }
    }
}

/** O local opcional: "Sem local", as UHs e as áreas ativas; sem `rooms.registry.read`, só o aviso e o local lido. */
@Composable
private fun LocationChoice(
    state: ChecklistRoutinesState,
    tag: String,
    enabled: Boolean,
) {
    Text(ChecklistConfigText.LOCATION)
    FilterChip(
        selected = state.location == null,
        onClick = state::clearLocation,
        label = { Text(ChecklistConfigText.LOCATION_NONE) },
        enabled = enabled,
        modifier = Modifier.testTag("$tag-location-none"),
    )
    if (state.locationLabel.isNotEmpty()) {
        Text(
            "${ChecklistConfigText.LOCATION_CURRENT}: ${state.locationLabel}",
            modifier = Modifier.testTag("$tag-location-current"),
        )
    }
    if (!state.canListLocations) {
        Text(state.locationsNote, modifier = Modifier.testTag("$tag-locations-no-read"))
        return
    }
    Text(ChecklistConfigText.LOCATION_ROOMS)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.offeredRooms.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.location?.id.toString() == id,
                onClick = { state.chooseRoom(id) },
                label = { Text(it.number) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-room-$id"),
            )
        }
    }
    Text(ChecklistConfigText.LOCATION_AREAS)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.offeredAreas.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.location?.id.toString() == id,
                onClick = { state.chooseArea(id) },
                label = { Text(it.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-area-$id"),
            )
        }
    }
}

/** "Vistoria · Governança · Semanal: seg, qua · 06:00 · Área Piscina". */
private fun routineSummary(
    state: ChecklistRoutinesState,
    item: ChecklistRoutineResponse,
): String =
    listOf(
        state.templateNameOf(item),
        state.departmentNameOf(item),
        state.frequencyOf(item),
        hourMinute(item.dueAt),
        state.locationOf(item),
    ).filter { it.isNotEmpty() }.joinToString(" · ")
