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

private val SHIFT_TEXTS =
    RegistryListTexts("shifts", StaffConfigText.SHIFT_NEW, StaffConfigText.SHIFT_READ_ONLY)

/** A aba "Turnos": a lista por setor com os horários e o formulário (setor só na criação, nome e horários). */
@Composable
fun ShiftsScreen(state: ShiftsState) {
    RegistryListScreen(
        state = state,
        texts = SHIFT_TEXTS,
        rowText = { "${it.name} · ${state.departmentNameOf(it)}" },
        rowDetail = state::summaryOf,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = SHIFT_TEXTS.tag
            val enabled = !state.opening && !state.saving
            val errors = state.fieldErrors
            DepartmentChoice(state, tag, enabled)
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, errors["name"], enabled) { state.name = it }
            RegistryField(tag, "start", StaffConfigText.START, state.start, errors["start"], enabled) {
                state.start = it
            }
            RegistryField(tag, "end", StaffConfigText.END, state.end, errors["end"], enabled) { state.end = it }
            RegistryFormActions(state, tag)
        }
    }
}

/** O setor: as opções ao criar; ao editar, só o nome do setor, que não muda. */
@Composable
private fun DepartmentChoice(
    state: ShiftsState,
    tag: String,
    enabled: Boolean,
) {
    Text(StaffConfigText.DEPARTMENT)
    val chosen = state.departmentId
    if (!state.departmentEditable) {
        val name =
            state.departments.firstOrNull { it.id.toString() == chosen }?.name ?: chosen.orEmpty().take(ID_PREFIX)
        Text("$name. ${StaffConfigText.DEPARTMENT_FIXED}", modifier = Modifier.testTag("$tag-department-fixed"))
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.departments.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = chosen == id,
                onClick = { state.chooseDepartment(id) },
                label = { Text(it.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-department-$id"),
            )
        }
    }
    if (!state.departmentsRead) {
        Text(StaffConfigText.DEPARTMENTS_UNAVAILABLE, modifier = Modifier.testTag("$tag-departments-unavailable"))
    }
    state.fieldErrors["departmentId"]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error-departmentId"))
    }
}

private const val ID_PREFIX = 8
