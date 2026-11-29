package com.zeny.desktop.app.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import com.zeny.desktop.app.reception.RegistrationCardDialog
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.input.DateField

/** O arquivo do fechamento: o campo de data, "Buscar", a lista com "Abrir" e o PDF no visualizador. */
@Composable
fun ArchiveScreen(state: ArchiveState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            DateField(
                value = state.dateText,
                onValueChange = state::onDateText,
                label = ReportsText.ARCHIVE_DATE,
                error = state.dateError,
                modifier = Modifier.testTag("reports-archive-date"),
            )
            OutlinedButton(
                onClick = state::search,
                enabled = !state.loading,
                modifier = Modifier.testTag("reports-archive-search"),
            ) { Text(ReportsText.SEARCH) }
        }
        val error = state.error
        val lines = state.lines
        when {
            error != null -> {
                Text(
                    error,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("reports-archive-error"),
                )
                OutlinedButton(onClick = state::search, modifier = Modifier.testTag("reports-archive-retry")) {
                    Text(ReportsText.RETRY)
                }
            }

            lines != null && lines.isEmpty() -> {
                Text(ReportsText.NO_ARCHIVE, modifier = Modifier.testTag("reports-archive-empty"))
            }

            lines != null -> {
                lines.forEachIndexed { i, line ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${line.kind} · ${line.createdAt}", modifier = Modifier.testTag("reports-archive-line-$i"))
                        if (line.canOpen) {
                            OutlinedButton(
                                onClick = { state.open(line.fileId) },
                                modifier = Modifier.testTag("reports-archive-open-$i"),
                            ) { Text(ReportsText.OPEN) }
                        }
                    }
                }
            }

            state.loading -> {
                LoadingState()
            }
        }
    }
    state.viewer?.let { RegistrationCardDialog(it, onClose = state::closeViewer) }
}
