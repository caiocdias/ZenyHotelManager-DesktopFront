package com.zeny.desktop.app.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * A aba "Direitos do titular": a exportação dos dados (o aviso de dado pessoal antes do destino), o resultado e o
 * erro. Num perfil unificado só o texto que manda fazer o pedido no perfil atual.
 */
@Composable
internal fun GuestRightsTab(rights: GuestRightsState) {
    Column(Modifier.fillMaxWidth().testTag("guest-rights"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rights.mergedHint?.let { Text(it, modifier = Modifier.testTag("guest-rights-merged")) }
        if (rights.showExport) {
            OutlinedButton(
                onClick = rights::requestExport,
                enabled = rights.exportEnabled,
                modifier = Modifier.testTag("guest-export"),
            ) { Text(if (rights.busy) "Exportando…" else "Exportar os dados") }
        }
        rights.notice?.let { Text(it, modifier = Modifier.testTag("guest-rights-notice")) }
        rights.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("guest-rights-error"))
        }
    }
    if (rights.warningOpen) ExportWarning(rights)
}

@Composable
private fun ExportWarning(rights: GuestRightsState) {
    AlertDialog(
        onDismissRequest = rights::cancelWarning,
        modifier = Modifier.testTag("guest-export-warning"),
        text = { Text(rights.warning) },
        confirmButton = {
            Button(onClick = rights::confirmWarning, modifier = Modifier.testTag("guest-export-continue")) {
                Text("Continuar")
            }
        },
        dismissButton = {
            TextButton(onClick = rights::cancelWarning, modifier = Modifier.testTag("guest-export-cancel")) {
                Text("Cancelar")
            }
        },
    )
}
