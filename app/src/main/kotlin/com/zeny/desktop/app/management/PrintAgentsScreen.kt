package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.zeny.desktop.design.feedback.ConfirmDialog
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.LoadingState
import kotlinx.coroutines.launch
import java.awt.datatransfer.StringSelection

private const val TAG = "print-agents"

/** A aba "Agentes": a lista, cadastrar, trocar o token e desativar; o token só no diálogo, uma vez. */
@Composable
internal fun PrintAgentsScreen(state: PrintAgentsState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error"))
        }
        state.message?.let { Text(it, modifier = Modifier.testTag("$TAG-message")) }
        if (state.loading) LoadingState()
        if (!state.loading && state.error == null && state.rows.isEmpty()) EmptyState(PrintingText.EMPTY_AGENTS)
        state.rows.forEach { AgentRow(state, it) }
        if (state.canManage) CreateForm(state)
    }
    Confirmations(state)
    state.token?.let { TokenDialog(state, it) }
}

@Composable
private fun AgentRow(
    state: PrintAgentsState,
    row: PrintAgentRow,
) {
    Row(
        Modifier.fillMaxWidth().testTag("$TAG-row-${row.id}"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.name, style = MaterialTheme.typography.titleSmall)
            val situation = if (row.active) PrintingText.ACTIVE else PrintingText.INACTIVE
            Text("$situation · ${row.lastSeen}")
        }
        if (state.canManage && row.active) {
            OutlinedButton(
                onClick = { state.requestRotate(row.id) },
                enabled = !state.busy,
                modifier = Modifier.testTag("$TAG-rotate-${row.id}"),
            ) { Text(PrintingText.ROTATE_TOKEN) }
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
private fun CreateForm(state: PrintAgentsState) {
    Text(PrintingText.CREATE_AGENT, style = MaterialTheme.typography.titleSmall)
    OutlinedTextField(
        value = state.name,
        onValueChange = { state.name = it },
        label = { Text(PrintingText.AGENT_NAME) },
        singleLine = true,
        isError = state.nameError != null,
        supportingText =
            state.nameError?.let { text ->
                { Text(text, modifier = Modifier.testTag("$TAG-error-name")) }
            },
        modifier = Modifier.fillMaxWidth().testTag("$TAG-name"),
    )
    Button(onClick = state::create, enabled = !state.busy, modifier = Modifier.testTag("$TAG-create")) {
        Text(PrintingText.CREATE_AGENT)
    }
}

@Composable
private fun Confirmations(state: PrintAgentsState) {
    state.pendingRotate?.let {
        ConfirmDialog(
            title = PrintingText.ROTATE_TITLE,
            message = PrintingText.ROTATE_WARNING,
            confirmLabel = PrintingText.ROTATE_TOKEN,
            destructive = true,
            onConfirm = state::confirmRotate,
            onDismiss = state::cancel,
        )
    }
    state.pendingDeactivate?.let {
        ConfirmDialog(
            title = PrintingText.DEACTIVATE_TITLE,
            message = PrintingText.DEACTIVATE_WARNING,
            confirmLabel = PrintingText.DEACTIVATE,
            destructive = true,
            onConfirm = state::confirmDeactivate,
            onDismiss = state::cancel,
        )
    }
}

/** O token, uma vez: o aviso, o texto para anotar e "Copiar" (só no clique). Fechar apaga o token do estado. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TokenDialog(
    state: PrintAgentsState,
    shown: ShownToken,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        modifier = Modifier.testTag("$TAG-token-dialog"),
        title = { Text(PrintingText.tokenFor(shown.agentName)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    PrintingText.TOKEN_WARNING,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("$TAG-token-warning"),
                )
                Text(shown.value, modifier = Modifier.testTag("$TAG-token-value"))
                Text(PrintingText.COPY_WARNING, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    state.copyToken { text ->
                        scope.launch { clipboard.setClipEntry(ClipEntry(StringSelection(text))) }
                    }
                },
                modifier = Modifier.testTag("$TAG-token-copy"),
            ) { Text(PrintingText.COPY) }
        },
        dismissButton = {
            TextButton(onClick = state::closeToken, modifier = Modifier.testTag("$TAG-token-close")) {
                Text(PrintingText.CLOSE)
            }
        },
    )
}
