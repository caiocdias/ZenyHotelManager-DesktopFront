package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.reception.ReservationDetailPanel
import com.zeny.desktop.app.reception.ReservationDetailState
import com.zeny.desktop.core.facade.FnrhSubmissionStatus
import com.zeny.desktop.design.feedback.ConfirmDialog
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.LoadingState

private const val TAG = "fnrh"

/**
 * A aba "Fila de envio": o status, o filtro por situação, os envios com "Carregar mais" e, ao lado, a reserva aberta
 * pelo código (só com o [detail], que depende de `reservations.reservations.read`; sem ele, o código é só texto).
 */
@Composable
internal fun FnrhQueueScreen(
    state: FnrhQueueState,
    detail: ReservationDetailState?,
) {
    Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusBlock(state)
            Filters(state)
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error"))
            }
            state.notice?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-notice"))
            }
            state.rows.forEach { Submission(state, it, detail) }
            if (state.loading) LoadingState()
            if (!state.loading && state.error == null && state.rows.isEmpty()) EmptyState(FnrhText.EMPTY)
            if (state.hasMore && !state.loading) {
                OutlinedButton(onClick = state::loadMore, modifier = Modifier.testTag("$TAG-more")) {
                    Text(FnrhText.LOAD_MORE)
                }
            }
        }
        if (detail?.openId != null) ReservationDetailPanel(detail)
    }
    if (state.pendingDismissal != null) {
        ConfirmDialog(
            title = FnrhText.DISMISS,
            message = FnrhText.DISMISS_WARNING,
            confirmLabel = FnrhText.DISMISS,
            destructive = true,
            onConfirm = state::confirmDismissal,
            onDismiss = state::cancelDismissal,
        )
    }
}

@Composable
private fun StatusBlock(state: FnrhQueueState) {
    state.statusError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-status-error"))
    }
    state.status?.let {
        Column(Modifier.testTag("$TAG-status"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                it.integration,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("$TAG-state"),
            )
            Text(it.environment, modifier = Modifier.testTag("$TAG-environment"))
            Text(it.lastSuccess, modifier = Modifier.testTag("$TAG-last-success"))
            Text(it.lastFailure, modifier = Modifier.testTag("$TAG-last-failure"))
        }
    }
}

@Composable
private fun Filters(state: FnrhQueueState) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val choices = listOf<FnrhSubmissionStatus?>(null) + FnrhSubmissionStatus.entries
        choices.forEach { choice ->
            FilterChip(
                selected = state.filter == choice,
                onClick = { state.chooseFilter(choice) },
                label = { Text(choice?.let { FnrhText.status(it.name) } ?: FnrhText.ALL_STATUSES) },
                modifier = Modifier.testTag("$TAG-filter-${choice?.name ?: "ALL"}"),
            )
        }
    }
}

@Composable
private fun Submission(
    state: FnrhQueueState,
    row: FnrhQueueRow,
    detail: ReservationDetailState?,
) {
    Column(Modifier.fillMaxWidth().testTag("$TAG-row-${row.id}"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (detail != null) {
            TextButton(
                onClick = { detail.open(row.reservationId) },
                modifier = Modifier.testTag("$TAG-open-${row.id}"),
            ) { Text("Reserva ${row.reservationCode}") }
        } else {
            Text("Reserva ${row.reservationCode}", modifier = Modifier.testTag("$TAG-code-${row.id}"))
        }
        Text(
            row.summary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("$TAG-summary-${row.id}"),
        )
        row.errors.forEachIndexed { index, text ->
            Text(
                text,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("$TAG-error-${row.id}-$index"),
            )
        }
        if (row.canAct) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { state.retry(row.id) }, modifier = Modifier.testTag("$TAG-retry-${row.id}")) {
                    Text(FnrhText.RETRY)
                }
                OutlinedButton(
                    onClick = { state.requestDismiss(row.id) },
                    modifier = Modifier.testTag("$TAG-dismiss-${row.id}"),
                ) { Text(FnrhText.DISMISS) }
            }
        }
    }
    HorizontalDivider()
}
