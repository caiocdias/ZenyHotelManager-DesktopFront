package com.zeny.desktop.app.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.ConfirmDialog
import com.zeny.desktop.design.feedback.LoadingState

/**
 * A aba Dados FNRH: se há dados sensíveis gravados, nunca quais; com as permissões, a raça/cor e a deficiência por
 * escolha (ou o código da deficiência em texto, sem a lista da FNRH), o aviso de que gravar substitui os dois valores e
 * a confirmação antes de apagar.
 */
@Composable
internal fun GuestSensitiveTab(sensitive: GuestSensitiveState) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("guest-sensitive")) {
        sensitive.recordedStatus?.let { Text(it, modifier = Modifier.testTag("guest-sensitive-status")) }
        sensitive.notice?.let { Text(it, modifier = Modifier.testTag("guest-sensitive-notice")) }
        if (sensitive.canRecord) SensitiveForm(sensitive)
    }
    if (sensitive.confirmingErase) {
        ConfirmDialog(
            title = GuestText.SENSITIVE_ERASE,
            message = "A raça/cor e a deficiência gravadas serão apagadas do perfil deste hóspede.",
            confirmLabel = "Apagar",
            destructive = true,
            onConfirm = sensitive::confirmErase,
            onDismiss = sensitive::cancelErase,
        )
    }
}

@Composable
private fun SensitiveForm(sensitive: GuestSensitiveState) {
    Text("Raça/cor", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GuestText.RACE_COLORS.forEach { value ->
            FilterChip(
                selected = sensitive.raceColor == value,
                onClick = { sensitive.chooseRaceColor(value) },
                label = { Text(GuestText.raceColor(value)) },
                modifier = Modifier.testTag("guest-race-${value.ifEmpty { "none" }}"),
            )
        }
    }
    Text("Deficiência", style = MaterialTheme.typography.labelLarge)
    when {
        sensitive.choicesLoading -> {
            LoadingState()
        }

        sensitive.disabilityAsText -> {
            OutlinedTextField(
                value = sensitive.disability,
                onValueChange = sensitive::typeDisability,
                label = { Text("Código da deficiência (FNRH)") },
                singleLine = true,
                isError = sensitive.disabilityError != null,
                supportingText = sensitive.disabilityError?.let { { Text(it) } },
                modifier = Modifier.fillMaxWidth().testTag("guest-disability-code"),
            )
        }

        else -> {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sensitive.disabilityOptions.forEach { choice ->
                    FilterChip(
                        selected = sensitive.disability == choice.code,
                        onClick = { sensitive.chooseDisability(choice.code) },
                        label = { Text(choice.label) },
                        modifier = Modifier.testTag("guest-disability-${choice.code.ifEmpty { "none" }}"),
                    )
                }
            }
            sensitive.disabilityError?.let { ErrorText(it, "guest-disability-error") }
        }
    }
    Text(GuestText.SENSITIVE_OVERWRITE, modifier = Modifier.testTag("guest-sensitive-warning"))
    sensitive.hint?.let { Text(it, modifier = Modifier.testTag("guest-sensitive-hint")) }
    sensitive.error?.let { ErrorText(it, "guest-sensitive-error") }
    if (sensitive.busy) Text("Gravando…")
    Button(
        onClick = sensitive::save,
        enabled = sensitive.canSave,
        modifier = Modifier.testTag("guest-sensitive-save"),
    ) { Text("Gravar") }
}

@Composable
private fun ErrorText(
    text: String,
    tag: String,
) {
    Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(tag))
}
