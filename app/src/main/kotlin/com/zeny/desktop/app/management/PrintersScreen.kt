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
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.PrinterKind
import com.zeny.desktop.design.feedback.ConfirmDialog
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.LoadingState

private const val TAG = "printers"

/** A aba "Impressoras": a lista e, com `printing.agents.manage`, o formulário, "Alterar" e "Desativar". */
@Composable
internal fun PrintersScreen(state: PrintersState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error"))
        }
        state.message?.let { Text(it, modifier = Modifier.testTag("$TAG-message")) }
        OutlinedButton(onClick = state::reload, modifier = Modifier.testTag("$TAG-refresh")) {
            Text(PrintingText.REFRESH)
        }
        if (state.loading) LoadingState()
        if (!state.loading && state.error == null && state.rows.isEmpty()) EmptyState(PrintingText.EMPTY_PRINTERS)
        state.rows.forEach { PrinterRowView(state, it) }
        if (state.canManage && !state.formOpen) {
            Button(onClick = state::startCreate, modifier = Modifier.testTag("$TAG-new")) {
                Text(PrintingText.NEW_PRINTER)
            }
        }
        if (state.formOpen) PrinterForm(state)
    }
    state.pendingDeactivate?.let {
        ConfirmDialog(
            title = PrintingText.DEACTIVATE_PRINTER_TITLE,
            message = PrintingText.DEACTIVATE_PRINTER_WARNING,
            confirmLabel = PrintingText.DEACTIVATE,
            destructive = true,
            onConfirm = state::confirmDeactivate,
            onDismiss = state::cancel,
        )
    }
}

@Composable
private fun PrinterRowView(
    state: PrintersState,
    row: PrinterRow,
) {
    Row(
        Modifier.fillMaxWidth().testTag("$TAG-row-${row.id}"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.name, style = MaterialTheme.typography.titleSmall)
            Text("${row.kind} · ${row.address}")
            Text("${row.situation} · ${row.agentName}", modifier = Modifier.testTag("$TAG-situation-${row.id}"))
        }
        if (state.canManage && row.active) {
            OutlinedButton(
                onClick = { state.startEdit(row.id) },
                enabled = !state.busy,
                modifier = Modifier.testTag("$TAG-edit-${row.id}"),
            ) { Text(PrintingText.EDIT) }
            OutlinedButton(
                onClick = { state.requestDeactivate(row.id) },
                enabled = !state.busy,
                modifier = Modifier.testTag("$TAG-deactivate-${row.id}"),
            ) { Text(PrintingText.DEACTIVATE) }
        }
    }
    HorizontalDivider()
}

@Composable
private fun PrinterForm(state: PrintersState) {
    Text(
        if (state.editing == null) PrintingText.NEW_PRINTER else PrintingText.EDIT,
        style = MaterialTheme.typography.titleSmall,
    )
    Field(PrintingText.PRINTER_NAME, state.name, state.nameError, "name") { state.name = it }
    Field(PrintingText.PRINTER_ADDRESS, state.address, state.addressError, "address") { state.address = it }
    Text("${PrintingText.PRINTER_KIND}: ${state.kindLabel}", modifier = Modifier.testTag("$TAG-kind"))
    if (!state.kindReadOnly) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrinterKind.entries.forEach { kind ->
                FilterChip(
                    selected = state.kindLabel == PrintingText.kind(kind.name),
                    onClick = { state.chooseKind(kind) },
                    label = { Text(PrintingText.kind(kind.name)) },
                    modifier = Modifier.testTag("$TAG-kind-${kind.name}"),
                )
            }
        }
    }
    Text(PrintingText.PRINTER_AGENT)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        state.agentChoices.forEach { agent ->
            FilterChip(
                selected = state.agentId == agent.id,
                onClick = { state.agentId = agent.id },
                label = { Text(agent.name) },
                modifier = Modifier.testTag("$TAG-agent-${agent.id}"),
            )
        }
    }
    state.agentError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error-agent"))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = state::save, enabled = !state.busy, modifier = Modifier.testTag("$TAG-save")) {
            Text(PrintingText.SAVE)
        }
        OutlinedButton(onClick = state::cancelForm, modifier = Modifier.testTag("$TAG-cancel")) {
            Text(PrintingText.CANCEL)
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    error: String?,
    key: String,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { text -> { Text(text, modifier = Modifier.testTag("$TAG-error-$key")) } },
        modifier = Modifier.fillMaxWidth().testTag("$TAG-$key"),
    )
}
