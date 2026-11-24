package com.zeny.desktop.app.guests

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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * A seção "Lista de restrição" do perfil, acima das abas: o aviso com o motivo e desde quando, e, com a permissão, as
 * ações "Incluir na lista de restrição", "Trocar o motivo" e "Retirar da lista" (esta com confirmação). Sem aviso e sem
 * ação, a seção não aparece.
 */
@Composable
internal fun GuestRestrictionSection(restriction: GuestRestrictionState) {
    val notice = restriction.notice
    val actions = restriction.showRestrict || restriction.showChange || restriction.showLift
    if (notice == null && !actions && restriction.error == null) return
    Column(
        modifier = Modifier.fillMaxWidth().testTag("guest-restriction"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(GuestText.RESTRICTION_TITLE, style = MaterialTheme.typography.titleSmall)
        notice?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("guest-restriction-notice"))
        }
        restriction.since?.let { Text(it, modifier = Modifier.testTag("guest-restriction-since")) }
        if (restriction.formOpen) ReasonForm(restriction)
        restriction.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("guest-restriction-error"))
        }
        if (restriction.busy) Text("Gravando…")
        if (!restriction.formOpen) Actions(restriction)
    }
    restriction.liftQuestion?.let { LiftDialog(it, restriction) }
}

@Composable
private fun Actions(restriction: GuestRestrictionState) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (restriction.showRestrict || restriction.showChange) {
            val label = if (restriction.showChange) "Trocar o motivo" else "Incluir na lista de restrição"
            OutlinedButton(
                onClick = restriction::openRestrict,
                enabled = restriction.actionsEnabled,
                modifier = Modifier.testTag("guest-restrict"),
            ) { Text(label) }
        }
        if (restriction.showLift) {
            OutlinedButton(
                onClick = restriction::requestLift,
                enabled = restriction.actionsEnabled,
                modifier = Modifier.testTag("guest-restriction-lift"),
            ) { Text("Retirar da lista") }
        }
    }
}

@Composable
private fun ReasonForm(restriction: GuestRestrictionState) {
    OutlinedTextField(
        value = restriction.reason,
        onValueChange = { restriction.reason = it },
        label = { Text("Motivo") },
        enabled = !restriction.busy,
        modifier = Modifier.fillMaxWidth().testTag("guest-restriction-reason"),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = restriction::confirmRestrict,
            enabled = !restriction.busy && restriction.actionsEnabled,
            modifier = Modifier.testTag("guest-restriction-confirm"),
        ) { Text("Confirmar") }
        OutlinedButton(
            onClick = restriction::cancelRestrict,
            enabled = !restriction.busy,
            modifier = Modifier.testTag("guest-restriction-cancel"),
        ) { Text("Cancelar") }
    }
}

@Composable
private fun LiftDialog(
    question: String,
    restriction: GuestRestrictionState,
) {
    AlertDialog(
        onDismissRequest = restriction::cancelLift,
        text = { Text(question) },
        confirmButton = {
            Button(
                onClick = restriction::confirmLift,
                enabled = restriction.actionsEnabled,
                modifier = Modifier.testTag("guest-restriction-lift-confirm"),
            ) { Text("Retirar") }
        },
        dismissButton = { TextButton(onClick = restriction::cancelLift) { Text("Cancelar") } },
    )
}
