package com.zeny.desktop.app.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.input.DateField

private val DATE_WIDTH = 180.dp

/**
 * A área "Escala": a data (o campo, "Dia anterior", "Próximo dia" e "Hoje") e, por setor, os turnos com os
 * colaboradores e as ausências; o vazio, a leitura em voo e a falha com "Tentar de novo".
 */
@Composable
fun ScheduleScreen(state: ScheduleState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(ScheduleText.AREA, style = MaterialTheme.typography.titleLarge)
        DatePicker(state)
        val error = state.error
        when {
            error != null -> {
                Text(
                    error.userMessage,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("schedule-error"),
                )
                Button(onClick = state::retry, modifier = Modifier.testTag("schedule-retry")) {
                    Text(ScheduleText.RETRY)
                }
            }

            state.loading -> {
                LoadingState()
            }

            state.empty -> {
                Text(ScheduleText.EMPTY, Modifier.testTag("schedule-empty"))
            }

            else -> {
                state.departments.forEachIndexed { index, department -> DepartmentBlock(index, department) }
            }
        }
    }
}

@Composable
private fun DatePicker(state: ScheduleState) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = state::previous, modifier = Modifier.testTag("schedule-previous")) {
            Text(ScheduleText.PREVIOUS)
        }
        DateField(
            value = state.dateText,
            onValueChange = state::setDate,
            label = ScheduleText.DATE,
            modifier = Modifier.width(DATE_WIDTH).testTag("schedule-date"),
        )
        OutlinedButton(onClick = state::next, modifier = Modifier.testTag("schedule-next")) {
            Text(ScheduleText.NEXT)
        }
        OutlinedButton(onClick = state::today, modifier = Modifier.testTag("schedule-today")) {
            Text(ScheduleText.TODAY)
        }
    }
    state.dateError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error-date"))
    }
}

@Composable
private fun DepartmentBlock(
    index: Int,
    department: ScheduleDepartment,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            department.name,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.testTag("schedule-department-$index"),
        )
        department.shifts.forEachIndexed { shiftIndex, shift ->
            Text(
                shift.title,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.testTag("schedule-shift-$index-$shiftIndex"),
            )
            shift.people.forEachIndexed { personIndex, person ->
                Text(
                    person.mark?.let { "${person.name} · $it" } ?: person.name,
                    modifier =
                        Modifier
                            .padding(start = 16.dp)
                            .testTag("schedule-person-$index-$shiftIndex-$personIndex"),
                )
            }
        }
        if (department.absences.isNotEmpty()) {
            Column(Modifier.semantics(mergeDescendants = true) {}.testTag("schedule-absences-$index")) {
                Text(ScheduleText.ABSENCES, style = MaterialTheme.typography.titleSmall)
                department.absences.forEach {
                    Text("${it.name} · ${it.kind}", Modifier.padding(start = 16.dp))
                }
            }
        }
    }
}
