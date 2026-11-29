package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.design.input.DateField

private const val TAG = "schedule-build"

/** A aba "Montar escala": gerar a escala de um período e lançar uma entrada avulsa. */
@Composable
fun ScheduleBuildScreen(state: ScheduleBuildState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(StaffConfigText.BUILD_REMINDER, modifier = Modifier.testTag("$TAG-reminder"))
        if (!state.canManage) {
            Text(StaffConfigText.BUILD_READ_ONLY, modifier = Modifier.testTag("$TAG-read-only"))
            return@Column
        }
        if (!state.choicesAllowed) {
            Text(StaffConfigText.CHOICES_NEED_EMPLOYEES_READ, modifier = Modifier.testTag("$TAG-choices-not-allowed"))
        } else if (!state.choicesRead) {
            Text(StaffConfigText.CHOICES_UNAVAILABLE, modifier = Modifier.testTag("$TAG-choices-unavailable"))
        }
        GenerateForm(state)
        EntryForm(state)
    }
}

@Composable
private fun GenerateForm(state: ScheduleBuildState) {
    val enabled = !state.generating && !state.recording && !state.loading
    Text(StaffConfigText.GENERATE_TITLE, style = MaterialTheme.typography.titleMedium)
    DateField(
        state.generateFrom,
        { state.generateFrom = it },
        StaffConfigText.GENERATE_FROM,
        state.generateErrors["from"],
        Modifier.testTag("$TAG-from"),
        enabled,
    )
    DateField(
        state.generateTo,
        { state.generateTo = it },
        StaffConfigText.GENERATE_TO,
        state.generateErrors["to"],
        Modifier.testTag("$TAG-to"),
        enabled,
    )
    GenerateScope(state, enabled)
    Button(onClick = state::generate, enabled = enabled, modifier = Modifier.testTag("$TAG-generate")) {
        Text(if (state.generating) StaffConfigText.GENERATING else StaffConfigText.GENERATE_ACTION)
    }
    state.generationResult?.let { Text(it, modifier = Modifier.testTag("$TAG-generation-result")) }
    state.generateMessage?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-generation-message"))
    }
}

/** O setor ou o colaborador a que a geração se limita; sem escolha, todos. */
@Composable
private fun GenerateScope(
    state: ScheduleBuildState,
    enabled: Boolean,
) {
    Text(StaffConfigText.ONLY_DEPARTMENT)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
            selected = state.generateDepartmentId == null,
            onClick = { state.chooseGenerateDepartment(null) },
            label = { Text(StaffConfigText.ALL_DEPARTMENTS) },
            enabled = enabled,
            modifier = Modifier.testTag("$TAG-department-all"),
        )
        state.departments.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.generateDepartmentId == id,
                onClick = { state.chooseGenerateDepartment(id) },
                label = { Text(it.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$TAG-department-$id"),
            )
        }
    }
    Text(StaffConfigText.ONLY_EMPLOYEE)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
            selected = state.generateEmployeeId == null,
            onClick = { state.chooseGenerateEmployee(null) },
            label = { Text(StaffConfigText.ALL_EMPLOYEES) },
            enabled = enabled,
            modifier = Modifier.testTag("$TAG-employee-all"),
        )
        state.activeEmployees.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.generateEmployeeId == id,
                onClick = { state.chooseGenerateEmployee(id) },
                label = { Text(it.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$TAG-employee-$id"),
            )
        }
    }
}

@Composable
private fun EntryForm(state: ScheduleBuildState) {
    val enabled = !state.generating && !state.recording && !state.loading
    Text(StaffConfigText.ENTRY_TITLE, style = MaterialTheme.typography.titleMedium)
    EntryChoices(state, enabled)
    EntryDetails(state, enabled)
    Button(onClick = state::record, enabled = enabled, modifier = Modifier.testTag("$TAG-record")) {
        Text(if (state.recording) StaffConfigText.RECORDING else StaffConfigText.ENTRY_ACTION)
    }
    state.recordResult?.let { Text(it, modifier = Modifier.testTag("$TAG-record-result")) }
    state.recordMessage?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-record-message"))
    }
}

/** O colaborador, o tipo e, em turno e troca, o turno da entrada. */
@Composable
private fun EntryChoices(
    state: ScheduleBuildState,
    enabled: Boolean,
) {
    val errors = state.entryErrors
    Text(StaffConfigText.EMPLOYEE)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.activeEmployees.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.entryEmployeeId == id,
                onClick = { state.chooseEntryEmployee(id) },
                label = { Text(it.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$TAG-entry-employee-$id"),
            )
        }
    }
    ErrorText(errors["employeeId"], "$TAG-error-employeeId")
    Text(StaffConfigText.ENTRY_KIND)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ScheduleKind.entries.forEach {
            FilterChip(
                selected = state.entryKind == it,
                onClick = { state.chooseEntryKind(it) },
                label = { Text(StaffConfigText.entryKind(it.name)) },
                enabled = enabled,
                modifier = Modifier.testTag("$TAG-kind-${it.name}"),
            )
        }
    }
    if (state.entryNeedsShift) {
        Text(StaffConfigText.SHIFT)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            state.shifts.forEach {
                val id = it.id.toString()
                val department = state.departmentNameOf(it).let { name -> if (name.isEmpty()) "" else " · $name" }
                FilterChip(
                    selected = state.entryShiftId == id,
                    onClick = { state.chooseEntryShift(id) },
                    label = { Text("${it.name}$department (${hourMinute(it.start)} às ${hourMinute(it.end)})") },
                    enabled = enabled,
                    modifier = Modifier.testTag("$TAG-entry-shift-$id"),
                )
            }
        }
        ErrorText(errors["shiftId"], "$TAG-error-shiftId")
    } else {
        Text(StaffConfigText.ENTRY_SHIFT_REQUIRED_HINT, modifier = Modifier.testTag("$TAG-no-shift-hint"))
    }
}

/** A data (ou o intervalo) e a nota da entrada. */
@Composable
private fun EntryDetails(
    state: ScheduleBuildState,
    enabled: Boolean,
) {
    val errors = state.entryErrors
    DateField(
        state.entryFrom,
        { state.entryFrom = it },
        StaffConfigText.ENTRY_FROM,
        errors["from"],
        Modifier.testTag("$TAG-entry-from"),
        enabled,
    )
    DateField(
        state.entryTo,
        { state.entryTo = it },
        StaffConfigText.ENTRY_TO,
        errors["to"],
        Modifier.testTag("$TAG-entry-to"),
        enabled,
    )
    OutlinedTextField(
        value = state.entryNote,
        onValueChange = { state.entryNote = it },
        label = { Text(StaffConfigText.ENTRY_NOTE) },
        readOnly = !enabled,
        isError = errors["note"] != null,
        supportingText =
            errors["note"]?.let { message -> { Text(message, modifier = Modifier.testTag("$TAG-error-note")) } },
        modifier = Modifier.fillMaxWidth().testTag("$TAG-entry-note"),
    )
}

@Composable
private fun ErrorText(
    text: String?,
    tag: String,
) {
    text?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(tag)) }
}
