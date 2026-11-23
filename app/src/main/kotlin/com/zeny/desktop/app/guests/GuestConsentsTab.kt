package com.zeny.desktop.app.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.sdk.model.ConsentResponse

/**
 * A aba Consentimentos: cada consentimento com a situação e quando e por qual origem foi concedido, revogado ou
 * substituído; com as permissões, "Revogar" (origem e confirmação) e "Conceder" (finalidade e origem).
 */
@Composable
internal fun GuestConsentsTab(consents: GuestConsentsState) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("guest-consents")) {
        when {
            consents.loading && consents.items.isEmpty() -> LoadingState()
            consents.loadError != null -> ErrorText(consents.loadError.orEmpty(), "guest-consents-load-error")
            consents.items.isEmpty() -> Text(GuestText.NO_CONSENTS)
        }
        consents.items.forEach { ConsentRow(it, consents) }
        consents.error?.let { ErrorText(it, "guest-consents-error") }
        consents.manageHint?.let { Text(it, modifier = Modifier.testTag("guest-consents-hint")) }
        if (consents.busy) Text("Gravando…")
        if (consents.canGrant) NewConsent(consents)
    }
    consents.pendingRevoke?.let { RevokeDialog(it, consents) }
}

@Composable
private fun ConsentRow(
    consent: ConsentResponse,
    consents: GuestConsentsState,
) {
    val id = consent.id.toString()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(consents.line(consent), modifier = Modifier.weight(1f).testTag("guest-consent-$id"))
        if (consents.canRevoke && consent.active) {
            OutlinedButton(
                onClick = { consents.revoke(id) },
                modifier = Modifier.testTag("guest-consent-revoke-$id"),
            ) { Text("Revogar") }
        }
    }
}

@Composable
private fun NewConsent(consents: GuestConsentsState) {
    Text("Conceder consentimento", style = MaterialTheme.typography.titleSmall)
    Text("Finalidade", style = MaterialTheme.typography.labelLarge)
    Choices(GuestText.PURPOSES, consents.grantPurpose, GuestText::purpose, "guest-consent-purpose") {
        consents.grantPurpose = it
    }
    Text("Origem", style = MaterialTheme.typography.labelLarge)
    Choices(GuestText.SOURCES, consents.grantSource, GuestText::source, "guest-consent-source") {
        consents.grantSource = it
    }
    Button(
        onClick = consents::grant,
        enabled = !consents.busy,
        modifier = Modifier.testTag("guest-consent-grant"),
    ) { Text("Conceder") }
}

@Composable
private fun RevokeDialog(
    consent: ConsentResponse,
    consents: GuestConsentsState,
) {
    AlertDialog(
        onDismissRequest = consents::cancelRevoke,
        title = { Text("Revogar ${GuestText.purpose(consent.purpose.value)}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                consents.revokeWarning?.let { ErrorText(it, "guest-consent-revoke-warning") }
                Text("Origem da revogação", style = MaterialTheme.typography.labelLarge)
                Choices(GuestText.SOURCES, consents.revokeSource, GuestText::source, "guest-consent-revoke-source") {
                    consents.chooseRevokeSource(it)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = consents::confirmRevoke,
                enabled = consents.revokeSource != null,
                modifier = Modifier.testTag("guest-consent-revoke-confirm"),
            ) { Text("Revogar") }
        },
        dismissButton = { TextButton(onClick = consents::cancelRevoke) { Text("Cancelar") } },
    )
}

@Composable
private fun Choices(
    values: List<String>,
    selected: String?,
    label: (String) -> String,
    tag: String,
    onChoose: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { value ->
            FilterChip(
                selected = selected == value,
                onClick = { onChoose(value) },
                label = { Text(label(value)) },
                modifier = Modifier.testTag("$tag-$value"),
            )
        }
    }
}

@Composable
private fun ErrorText(
    text: String,
    tag: String,
) {
    Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(tag))
}
