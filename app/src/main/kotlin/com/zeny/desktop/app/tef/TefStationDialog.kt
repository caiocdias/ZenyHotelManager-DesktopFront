package com.zeny.desktop.app.tef

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** "Terminal TEF desta estação": o identificador do terminal, com "Salvar" e "Remover". */
@Composable
fun TefStationDialog(
    state: TefStationState,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.testTag("tef-station-dialog"),
        title = { Text(TefStationState.TITLE) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.input,
                    onValueChange = { state.input = it },
                    label = { Text("Identificador do terminal") },
                    singleLine = true,
                    isError = state.error != null,
                    modifier = Modifier.fillMaxWidth().testTag("tef-station-input"),
                )
                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("tef-station-error"))
                }
                Text(
                    state.current?.let { "Terminal atual: $it" } ?: "Nenhum terminal configurado.",
                    modifier = Modifier.testTag("tef-station-current"),
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onClose, modifier = Modifier.testTag("tef-station-close")) { Text("Fechar") }
                OutlinedButton(onClick = state::remove, modifier = Modifier.testTag("tef-station-remove")) {
                    Text("Remover")
                }
                Button(
                    onClick = { state.save() },
                    modifier = Modifier.testTag("tef-station-save"),
                ) { Text("Salvar") }
            }
        },
    )
}
