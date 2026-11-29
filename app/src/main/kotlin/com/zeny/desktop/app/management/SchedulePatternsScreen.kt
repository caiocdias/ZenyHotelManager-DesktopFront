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
import com.zeny.desktop.core.facade.PatternKind
import com.zeny.desktop.design.input.DateField
import java.time.DayOfWeek

private val PATTERN_TEXTS =
    RegistryListTexts("patterns", StaffConfigText.PATTERN_NEW, StaffConfigText.PATTERN_READ_ONLY)

private fun deactivateQuestion(name: String): String =
    "Desativar o padrão \"$name\"? ${StaffConfigText.PATTERN_DEACTIVATE_QUESTION_TAIL}"

/** A aba "Padrões": o aviso de que a escala só muda ao gerar, o filtro por colaborador, a lista e o formulário. */
@Composable
fun SchedulePatternsScreen(state: SchedulePatternsState) {
    val tag = PATTERN_TEXTS.tag
    RegistryListScreen(
        state = state,
        texts = PATTERN_TEXTS,
        rowText = { "${state.employeeNameOf(it)} · ${StaffConfigText.patternKind(it.kind.value)}" },
        rowDetail = state::summaryOf,
        beforeList = {
            Text(StaffConfigText.PATTERN_REMINDER, modifier = Modifier.testTag("$tag-reminder"))
            if (!state.formOpen && state.choicesAllowed) EmployeeFilter(state, tag)
        },
        deactivateQuestion = ::deactivateQuestion,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val enabled = !state.opening && !state.saving
            val errors = state.fieldErrors
            EmployeeChoice(state, tag, enabled)
            KindChoice(state, tag, enabled)
            ShiftChoice(state, tag, enabled)
            DateField(
                state.startsOn,
                { state.startsOn = it },
                StaffConfigText.STARTS_ON,
                errors["startsOn"],
                Modifier.testTag("$tag-startsOn"),
                enabled,
            )
            DateField(
                state.endsOn,
                { state.endsOn = it },
                StaffConfigText.ENDS_ON,
                errors["endsOn"],
                Modifier.testTag("$tag-endsOn"),
                enabled,
            )
            if (state.kind == PatternKind.FIXED) WeekdayChoice(state, tag, enabled)
            RegistryFormActions(state, tag)
        }
    }
}

@Composable
private fun EmployeeFilter(
    state: SchedulePatternsState,
    tag: String,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
            selected = state.employeeFilter == null,
            onClick = { state.chooseEmployeeFilter(null) },
            label = { Text(StaffConfigText.ALL_EMPLOYEES) },
            modifier = Modifier.testTag("$tag-filter-all"),
        )
        state.employees.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.employeeFilter == id,
                onClick = { state.chooseEmployeeFilter(id) },
                label = { Text(it.name) },
                modifier = Modifier.testTag("$tag-filter-$id"),
            )
        }
    }
}

@Composable
private fun EmployeeChoice(
    state: SchedulePatternsState,
    tag: String,
    enabled: Boolean,
) {
    Text(StaffConfigText.EMPLOYEE)
    val chosen = state.employeeId
    if (!state.employeeEditable) {
        val name = state.employees.firstOrNull { it.id.toString() == chosen }?.name ?: chosen.orEmpty().take(ID_PREFIX)
        Text("$name. ${StaffConfigText.EMPLOYEE_FIXED}", modifier = Modifier.testTag("$tag-employee-fixed"))
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.activeEmployees.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = chosen == id,
                onClick = { state.chooseEmployee(id) },
                label = { Text(it.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-employee-$id"),
            )
        }
    }
    if (!state.choicesAllowed) {
        Text(StaffConfigText.CHOICES_NEED_EMPLOYEES_READ, modifier = Modifier.testTag("$tag-choices-not-allowed"))
    } else if (!state.employeesRead) {
        Text(StaffConfigText.EMPLOYEES_UNAVAILABLE, modifier = Modifier.testTag("$tag-employees-unavailable"))
    }
    ErrorText(state.fieldErrors["employeeId"], "$tag-error-employeeId")
}

@Composable
private fun KindChoice(
    state: SchedulePatternsState,
    tag: String,
    enabled: Boolean,
) {
    Text(StaffConfigText.KIND)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PatternKind.entries.forEach {
            FilterChip(
                selected = state.kind == it,
                onClick = { state.chooseKind(it) },
                label = { Text(StaffConfigText.patternKind(it.name)) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-kind-${it.name}"),
            )
        }
    }
}

@Composable
private fun ShiftChoice(
    state: SchedulePatternsState,
    tag: String,
    enabled: Boolean,
) {
    Text(StaffConfigText.SHIFT)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.shiftsOffered.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.shiftId == id,
                onClick = { state.chooseShift(id) },
                label = { Text("${it.name} (${hourMinute(it.start)} às ${hourMinute(it.end)})") },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-shift-$id"),
            )
        }
    }
    // sem `staff.employees.read`, o aviso de permissão já está no colaborador
    if (state.choicesAllowed && !state.shiftsRead) {
        Text(StaffConfigText.SHIFTS_UNAVAILABLE, modifier = Modifier.testTag("$tag-shifts-unavailable"))
    } else if (state.choicesAllowed && state.employeeId != null && state.shiftsOffered.isEmpty()) {
        Text(StaffConfigText.NO_SHIFTS, modifier = Modifier.testTag("$tag-no-shifts"))
    }
    ErrorText(state.fieldErrors["shiftId"], "$tag-error-shiftId")
}

@Composable
private fun WeekdayChoice(
    state: SchedulePatternsState,
    tag: String,
    enabled: Boolean,
) {
    Text(StaffConfigText.WEEKDAYS)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DayOfWeek.entries.forEach {
            FilterChip(
                selected = it in state.weekdays,
                onClick = { state.toggleWeekday(it) },
                label = { Text(StaffConfigText.weekday(it)) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-weekday-${it.name}"),
            )
        }
    }
    ErrorText(state.fieldErrors["weekdays"], "$tag-error-weekdays")
}

@Composable
private fun ErrorText(
    text: String?,
    tag: String,
) {
    text?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(tag)) }
}

private const val ID_PREFIX = 8
