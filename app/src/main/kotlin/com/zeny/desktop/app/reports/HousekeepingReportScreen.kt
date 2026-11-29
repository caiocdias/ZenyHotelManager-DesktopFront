package com.zeny.desktop.app.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.input.DateField

/** O relatório de governança do período: camareiras, tipos de limpeza e inspeções voluntárias. */
@Composable
fun HousekeepingReportScreen(state: PeriodReportState<HousekeepingView>) {
    PeriodReportFrame(state, "reports-housekeeping", { it.empty }) { view ->
        Text(ReportsText.BY_ATTENDANT, style = MaterialTheme.typography.titleMedium)
        view.attendants.forEachIndexed {
            i,
            line,
            ->
            Text(line, modifier = Modifier.testTag("reports-housekeeping-attendant-$i"))
        }
        Text(ReportsText.BY_CLEANING_TYPE, style = MaterialTheme.typography.titleMedium)
        view.cleaningTypes.forEachIndexed {
            i,
            line,
            ->
            Text(line, modifier = Modifier.testTag("reports-housekeeping-cleaning-$i"))
        }
        Text(view.voluntary, modifier = Modifier.testTag("reports-housekeeping-voluntary"))
    }
}

/**
 * A moldura dos relatórios de período: "De", "Até", "Aplicar", "Salvar CSV", "Salvar XLSX", a mensagem de salvo, as
 * falhas e o vazio; o corpo do relatório vem em [body]. Os [tag]s saem de `<tag>-from`, `-to`, `-apply`, `-save-csv`,
 * `-save-xlsx`, `-saved`, `-export-error`, `-error`, `-retry` e `-empty`.
 */
@Composable
internal fun <V : Any> PeriodReportFrame(
    state: PeriodReportState<V>,
    tag: String,
    isEmpty: (V) -> Boolean,
    body: @Composable (V) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PeriodControls(state, tag)
        state.savedMessage?.let { Text(it, modifier = Modifier.testTag("$tag-saved")) }
        state.exportError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-export-error"))
        }
        val error = state.error
        val view = state.view
        when {
            error != null -> {
                Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error"))
                OutlinedButton(onClick = state::apply, modifier = Modifier.testTag("$tag-retry")) {
                    Text(ReportsText.RETRY)
                }
            }

            view != null && isEmpty(view) -> {
                Text(ReportsText.NO_DATA, modifier = Modifier.testTag("$tag-empty"))
            }

            view != null -> {
                body(view)
            }

            state.loading -> {
                LoadingState()
            }
        }
    }
}

@Composable
private fun <V : Any> PeriodControls(
    state: PeriodReportState<V>,
    tag: String,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DateField(
            value = state.from,
            onValueChange = { state.from = it },
            label = ReportsText.FROM,
            error = state.fromError,
            modifier = Modifier.testTag("$tag-from"),
        )
        DateField(
            value = state.to,
            onValueChange = { state.to = it },
            label = ReportsText.TO,
            error = state.toError,
            modifier = Modifier.testTag("$tag-to"),
        )
        OutlinedButton(
            onClick = state::apply,
            enabled = !state.loading,
            modifier = Modifier.align(Alignment.Top).testTag("$tag-apply"),
        ) { Text(ReportsText.APPLY) }
        if (state.canExport) {
            val enabled = !state.saving && state.view != null
            OutlinedButton(
                onClick = { state.save(ExportFormat.CSV) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-save-csv"),
            ) { Text(ReportsText.SAVE_CSV) }
            OutlinedButton(
                onClick = { state.save(ExportFormat.XLSX) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-save-xlsx"),
            ) { Text(ReportsText.SAVE_XLSX) }
        }
    }
}
