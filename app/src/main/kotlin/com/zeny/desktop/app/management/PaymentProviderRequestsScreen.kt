package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.PaymentRequestStatus
import com.zeny.desktop.design.feedback.ConfirmDialog
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.LoadingState

private const val TAG = "payment-requests"

/** A aba "Pedidos ao provedor": o filtro por situação, os pedidos com "Reenviar" e "Encerrar" e "Carregar mais". */
@Composable
internal fun PaymentProviderRequestsScreen(state: PaymentProviderRequestsState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(onClick = state::refresh, modifier = Modifier.testTag("$TAG-refresh")) {
            Text(PaymentProvidersText.REFRESH)
        }
        Filters(state)
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error"))
        }
        state.notice?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-notice"))
        }
        state.rows.forEach { Request(state, it) }
        if (state.loading) LoadingState()
        if (!state.loading && state.error == null && state.rows.isEmpty()) EmptyState(PaymentProvidersText.NO_REQUESTS)
        if (state.hasMore && !state.loading) {
            OutlinedButton(onClick = state::loadMore, modifier = Modifier.testTag("$TAG-more")) {
                Text(PaymentProvidersText.LOAD_MORE)
            }
        }
    }
    if (state.pendingDismissal != null) {
        ConfirmDialog(
            title = PaymentProvidersText.DISMISS,
            message = PaymentProvidersText.DISMISS_WARNING,
            confirmLabel = PaymentProvidersText.DISMISS,
            destructive = true,
            onConfirm = state::confirmDismissal,
            onDismiss = state::cancelDismissal,
        )
    }
}

@Composable
private fun Filters(state: PaymentProviderRequestsState) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val choices = listOf<PaymentRequestStatus?>(null) + PaymentRequestStatus.entries
        choices.forEach { choice ->
            FilterChip(
                selected = state.filter == choice,
                onClick = { state.chooseFilter(choice) },
                label = {
                    Text(choice?.let { PaymentProvidersText.status(it.name) } ?: PaymentProvidersText.ALL_STATUSES)
                },
                modifier = Modifier.testTag("$TAG-filter-${choice?.name ?: "ALL"}"),
            )
        }
    }
}

@Composable
private fun Request(
    state: PaymentProviderRequestsState,
    row: PaymentRequestRow,
) {
    Column(Modifier.fillMaxWidth().testTag("$TAG-row-${row.id}"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "${row.operation} · ${row.provider} · ${row.status}",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.testTag("$TAG-title-${row.id}"),
        )
        Text(
            "${row.attempts} · ${row.nextAttempt} · ${row.sentAt}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("$TAG-summary-${row.id}"),
        )
        row.lastFailure?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("$TAG-failure-${row.id}"),
            )
        }
        row.inFlightNote?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("$TAG-in-flight-${row.id}"),
            )
        }
        if (row.canAct) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { state.retry(row.id) }, modifier = Modifier.testTag("$TAG-retry-${row.id}")) {
                    Text(PaymentProvidersText.RETRY)
                }
                OutlinedButton(
                    onClick = { state.requestDismiss(row.id) },
                    modifier = Modifier.testTag("$TAG-dismiss-${row.id}"),
                ) { Text(PaymentProvidersText.DISMISS) }
            }
        }
    }
    HorizontalDivider()
}
