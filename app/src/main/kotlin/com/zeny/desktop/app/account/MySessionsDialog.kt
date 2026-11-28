package com.zeny.desktop.app.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.ConfirmDialog

private val DIALOG_WIDTH = 640.dp
private val DIALOG_MAX_BODY = 480.dp

/**
 * O diálogo "Minhas sessões", aberto da casca ao lado de "Sair": uma linha por sessão, com dispositivo, criação,
 * último uso e validade; a corrente diz "Esta sessão" e não tem "Revogar"; revogar pede confirmação. Aparece só com o
 * [state] visível.
 */
@Composable
fun MySessionsDialog(state: MySessionsState) {
    if (!state.visible) return
    AlertDialog(
        onDismissRequest = state::cancel,
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("my-sessions-dialog"),
        title = { Text("Minhas sessões") },
        text = {
            Column(
                Modifier.heightIn(max = DIALOG_MAX_BODY).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { Body(state) }
        },
        confirmButton = {
            OutlinedButton(
                onClick = state::cancel,
                enabled = !state.revoking,
                modifier = Modifier.testTag("my-sessions-close"),
            ) { Text("Fechar") }
        },
    )
    state.pendingRevoke?.let { row ->
        ConfirmDialog(
            title = "Revogar sessão",
            message = "Revogar a sessão de ${row.device}? Esse dispositivo precisará entrar de novo.",
            confirmLabel = "Revogar",
            destructive = true,
            onConfirm = state::confirmRevoke,
            onDismiss = state::cancelRevoke,
        )
    }
}

@Composable
private fun Body(state: MySessionsState) {
    state.message?.let { Text(it, Modifier.testTag("my-sessions-message"), color = MaterialTheme.colorScheme.error) }
    if (state.loading) CircularProgressIndicator()
    state.rows.forEachIndexed { index, row -> SessionLine(state, row, index) }
}

@Composable
private fun SessionLine(
    state: MySessionsState,
    row: SessionRow,
    index: Int,
) {
    Row(
        Modifier.fillMaxWidth().testTag("my-session-$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.device, style = MaterialTheme.typography.bodyLarge)
            row.badge?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(
                "Criada em ${row.created} · Último uso ${row.lastSeen} · Válida até ${row.expires}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (row.revocable) {
            OutlinedButton(
                onClick = { state.requestRevoke(row) },
                enabled = !state.revoking,
                modifier = Modifier.testTag("my-session-revoke-$index"),
            ) { Text("Revogar") }
        }
    }
}
