package com.zeny.desktop.app.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
        if (rights.showAnonymize) {
            OutlinedButton(
                onClick = rights::requestAnonymize,
                enabled = rights.anonymizeEnabled,
                modifier = Modifier.testTag("guest-anonymize"),
            ) { Text(if (rights.anonymizing) "Anonimizando…" else "Anonimizar o perfil") }
        }
        rights.notice?.let { Text(it, modifier = Modifier.testTag("guest-rights-notice")) }
        rights.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("guest-rights-error"))
        }
    }
    if (rights.warningOpen) ExportWarning(rights)
    when (rights.anonymizeStep) {
        AnonymizeStep.FIRST -> AnonymizeFirstStep(rights)
        AnonymizeStep.SECOND -> AnonymizeSecondStep(rights)
        AnonymizeStep.NONE -> Unit
    }
}

@Composable
private fun AnonymizeFirstStep(rights: GuestRightsState) {
    AlertDialog(
        onDismissRequest = rights::cancelAnonymize,
        modifier = Modifier.testTag("guest-anonymize-step1"),
        text = { Text(rights.anonymizeWarning) },
        confirmButton = {
            Button(onClick = rights::continueAnonymize, modifier = Modifier.testTag("guest-anonymize-continue")) {
                Text("Continuar")
            }
        },
        dismissButton = {
            TextButton(onClick = rights::cancelAnonymize, modifier = Modifier.testTag("guest-anonymize-cancel")) {
                Text("Cancelar")
            }
        },
    )
}

@Composable
private fun AnonymizeSecondStep(rights: GuestRightsState) {
    AlertDialog(
        onDismissRequest = rights::cancelAnonymize,
        modifier = Modifier.testTag("guest-anonymize-step2"),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Para anonimizar, digite ${GuestText.ANONYMIZE_WORD}.")
                OutlinedTextField(
                    value = rights.confirmationWord,
                    onValueChange = { rights.confirmationWord = it },
                    singleLine = true,
                    modifier = Modifier.testTag("guest-anonymize-word"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = rights::confirmAnonymize,
                enabled = rights.canConfirmAnonymize,
                modifier = Modifier.testTag("guest-anonymize-confirm"),
            ) { Text("Anonimizar definitivamente") }
        },
        dismissButton = {
            TextButton(onClick = rights::cancelAnonymize, modifier = Modifier.testTag("guest-anonymize-cancel")) {
                Text("Cancelar")
            }
        },
    )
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
