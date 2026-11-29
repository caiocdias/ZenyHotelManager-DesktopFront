package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.PrintJobStatus
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.LoadingState

private const val TAG = "print-jobs"

/** A aba "Fila": os filtros, os trabalhos e "Carregar mais". */
@Composable
internal fun PrintJobsScreen(state: PrintJobsState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(onClick = state::reload, modifier = Modifier.testTag("$TAG-refresh")) {
            Text(PrintingText.REFRESH)
        }
        Filters(state)
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error"))
        }
        state.rows.forEach { Job(it) }
        if (state.loading) LoadingState()
        if (!state.loading && state.error == null && state.rows.isEmpty()) EmptyState(PrintingText.EMPTY_JOBS)
        if (state.hasMore && !state.loading) {
            OutlinedButton(onClick = state::loadMore, modifier = Modifier.testTag("$TAG-more")) {
                Text(PrintingText.LOAD_MORE)
            }
        }
    }
}

@Composable
private fun Filters(state: PrintJobsState) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val statuses = listOf<PrintJobStatus?>(null) + PrintJobStatus.entries
        statuses.forEach { choice ->
            FilterChip(
                selected = state.statusFilter == choice,
                onClick = { state.chooseStatus(choice) },
                label = { Text(choice?.let { PrintingText.status(it.name) } ?: PrintingText.ALL_STATUSES) },
                modifier = Modifier.testTag("$TAG-status-${choice?.name ?: "ALL"}"),
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val choices = listOf<String?>(null) + state.printers.map { it.id }
        choices.forEach { id ->
            FilterChip(
                selected = state.printerFilter == id,
                onClick = { state.choosePrinter(id) },
                label = { Text(state.printers.firstOrNull { it.id == id }?.name ?: PrintingText.ALL_PRINTERS) },
                modifier = Modifier.testTag("$TAG-printer-${id ?: "ALL"}"),
            )
        }
    }
}

@Composable
private fun Job(row: PrintJobRow) {
    Column(Modifier.fillMaxWidth().testTag("$TAG-row-${row.id}"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(row.document, style = MaterialTheme.typography.titleSmall)
        Text("${row.printerName} · ${row.status} · ${row.createdAt}")
        row.detail?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("$TAG-detail-${row.id}"))
        }
    }
    HorizontalDivider()
}
