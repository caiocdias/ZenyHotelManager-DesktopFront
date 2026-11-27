package com.zeny.desktop.app.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

private val DIALOG_WIDTH = 560.dp
private val DIALOG_MAX_BODY = 520.dp
private val CHANNEL_WIDTH = 88.dp

/**
 * O diálogo "Preferências de notificação", aberto pelo painel: uma linha por tipo, com a `description` do servidor,
 * "No painel" (desabilitado e ligado nos obrigatórios, marcados com "Obrigatório") e "Push" (só com o painel ligado).
 * "Salvar" e "Cancelar" (e as caixas) ficam desabilitados enquanto grava. Aparece só com o [state] visível.
 */
@Composable
fun NotificationPreferencesDialog(state: NotificationPreferencesState) {
    if (!state.visible) return
    AlertDialog(
        onDismissRequest = state::cancel,
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("notification-preferences-dialog"),
        title = { Text("Preferências de notificação") },
        text = {
            Column(
                Modifier.heightIn(max = DIALOG_MAX_BODY).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { DialogBody(state) }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = state::cancel,
                    enabled = !state.saving,
                    modifier = Modifier.testTag("preferences-cancel"),
                ) { Text("Cancelar") }
                Button(
                    onClick = state::save,
                    enabled = state.canSave,
                    modifier = Modifier.testTag("preferences-save"),
                ) { Text("Salvar") }
            }
        },
    )
}

@Composable
private fun DialogBody(state: NotificationPreferencesState) {
    state.message?.let {
        Text(it, Modifier.testTag("preferences-message"), color = MaterialTheme.colorScheme.error)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Tipo", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Text("No painel", Modifier.width(CHANNEL_WIDTH), style = MaterialTheme.typography.labelLarge)
        Text("Push", Modifier.width(CHANNEL_WIDTH), style = MaterialTheme.typography.labelLarge)
    }
    if (state.loading) CircularProgressIndicator()
    state.rows.forEachIndexed { index, row -> PreferenceLine(state, row, index) }
}

@Composable
private fun PreferenceLine(
    state: NotificationPreferencesState,
    row: PreferenceRow,
    index: Int,
) {
    Row(
        Modifier.fillMaxWidth().testTag("preference-row-$index"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.description, style = MaterialTheme.typography.bodyMedium)
            if (row.mandatory) {
                Text(
                    NotificationText.MANDATORY,
                    Modifier.testTag("preference-mandatory-$index"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Box(Modifier.width(CHANNEL_WIDTH)) {
            Checkbox(
                checked = row.inApp,
                onCheckedChange = { state.setInApp(index, it) },
                enabled = row.inAppEditable && !state.saving,
                modifier = Modifier.testTag("preference-in-app-$index"),
            )
        }
        Box(Modifier.width(CHANNEL_WIDTH)) {
            Checkbox(
                checked = row.push,
                onCheckedChange = { state.setPush(index, it) },
                enabled = row.pushEditable && !state.saving,
                modifier = Modifier.testTag("preference-push-$index"),
            )
        }
    }
}
