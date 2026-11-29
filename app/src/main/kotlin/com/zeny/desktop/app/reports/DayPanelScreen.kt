package com.zeny.desktop.app.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.DayPanelRooms
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.design.feedback.LoadingState

/** O painel do dia: os dias, "Atualizar", "Salvar CSV" e "Salvar XLSX", a grade das UHs de hoje e uma linha por dia. */
@Composable
fun DayPanelScreen(state: DayPanelState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Controls(state)
        state.savedMessage?.let { Text(it, modifier = Modifier.testTag("reports-day-panel-saved")) }
        state.exportError?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("reports-day-panel-export-error"),
            )
        }
        val error = state.error
        val view = state.view
        when {
            error != null -> {
                Text(
                    error,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("reports-day-panel-error"),
                )
                OutlinedButton(onClick = state::refresh, modifier = Modifier.testTag("reports-day-panel-retry")) {
                    Text(ReportsText.RETRY)
                }
            }

            view != null -> {
                Text(ReportsText.ROOMS_TODAY, style = MaterialTheme.typography.titleMedium)
                RoomsGrid(view.rooms)
                Text(ReportsText.BY_DAY, style = MaterialTheme.typography.titleMedium)
                view.lines.forEachIndexed { i, line -> Text(line, modifier = Modifier.testTag("reports-day-line-$i")) }
            }

            state.loading -> {
                LoadingState()
            }
        }
    }
}

@Composable
private fun Controls(state: DayPanelState) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DaysPicker(state.days, state::selectDays)
        OutlinedButton(
            onClick = state::refresh,
            enabled = !state.loading,
            modifier = Modifier.testTag("reports-day-panel-refresh"),
        ) { Text(ReportsText.REFRESH) }
        if (state.canExport) {
            val enabled = !state.saving && state.view != null
            OutlinedButton(
                onClick = { state.save(ExportFormat.CSV) },
                enabled = enabled,
                modifier = Modifier.testTag("reports-day-panel-save-csv"),
            ) { Text(ReportsText.SAVE_CSV) }
            OutlinedButton(
                onClick = { state.save(ExportFormat.XLSX) },
                enabled = enabled,
                modifier = Modifier.testTag("reports-day-panel-save-xlsx"),
            ) { Text(ReportsText.SAVE_XLSX) }
        }
    }
}

/** O seletor de 1 a 30 dias. */
@Composable
private fun DaysPicker(
    days: Int,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag("reports-days")) {
            Text("${ReportsText.DAYS}: $days")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (n in MIN_DAYS..MAX_DAYS) {
                DropdownMenuItem(
                    text = { Text("$n") },
                    onClick = {
                        open = false
                        onSelect(n)
                    },
                    modifier = Modifier.testTag("reports-days-$n"),
                )
            }
        }
    }
}

@Composable
private fun RoomsGrid(rooms: DayPanelRooms) {
    val cells =
        listOf(
            "Ativas" to rooms.active,
            "Ocupadas" to rooms.occupied,
            "Vagas" to rooms.vacant,
            "Limpas" to rooms.clean,
            "Sujas" to rooms.dirty,
            "Inspecionadas" to rooms.inspected,
            "Aguardando inspeção" to rooms.inspectionPending,
            "Fora de ordem" to rooms.outOfOrder,
            "Fora de serviço" to rooms.outOfService,
        )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cells.forEachIndexed { i, (label, value) ->
            Column(Modifier.semantics(mergeDescendants = true) {}.testTag("reports-room-$i")) {
                Text("$value", style = MaterialTheme.typography.headlineSmall)
                Text(label, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
