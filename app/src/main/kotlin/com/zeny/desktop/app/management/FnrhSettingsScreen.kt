package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.FnrhEnvironment
import com.zeny.desktop.design.feedback.ConfirmDialog
import com.zeny.desktop.design.feedback.LoadingState

private const val TAG = "fnrh-settings"

/** A aba "Configuração": ambiente, usuário, senha, CPF padrão, liga e desliga e "Limpar credencial". */
@Composable
internal fun FnrhSettingsScreen(state: FnrhSettingsState) {
    val error = state.error
    when {
        state.loading && state.error == null -> {
            LoadingState()
        }

        error != null -> {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error"))
                Button(onClick = { state.reload() }, modifier = Modifier.testTag("$TAG-retry")) {
                    Text(FnrhText.REFRESH)
                }
            }
        }

        else -> {
            SettingsForm(state)
        }
    }
    state.confirmation?.let { Confirmation(it, state) }
}

@Composable
private fun Confirmation(
    asked: FnrhConfirmation,
    state: FnrhSettingsState,
) {
    val enable = asked == FnrhConfirmation.ENABLE
    ConfirmDialog(
        title = if (enable) FnrhText.TAB_SETTINGS else FnrhText.CLEAR,
        message = if (enable) FnrhText.ENABLE_WARNING else FnrhText.CLEAR_WARNING,
        confirmLabel = if (enable) FnrhText.CONFIRM else FnrhText.CLEAR,
        destructive = !enable,
        onConfirm = state::confirm,
        onDismiss = state::cancel,
    )
}

@Composable
private fun SettingsForm(state: FnrhSettingsState) {
    val editable = state.canManage && !state.saving
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.status?.let {
            Text(
                it.integration,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("$TAG-state"),
            )
        }
        EnvironmentChoice(state, editable)
        state.unknownEnvironment?.let { Text(it, modifier = Modifier.testTag("$TAG-environment-current")) }
        state.fieldErrors["environment"]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Field("username", FnrhText.USERNAME, state.username, state.fieldErrors["username"], editable, null) {
            state.username = it
        }
        Field(
            "password",
            FnrhText.PASSWORD,
            state.password,
            state.fieldErrors[PASSWORD],
            editable,
            state.passwordSummary,
        ) {
            state.password = it
        }
        Field(
            "cpf",
            FnrhText.DEFAULT_CPF,
            state.defaultCpf,
            state.fieldErrors[DEFAULT_REQUESTER_CPF],
            editable && !state.removeDefaultCpf,
            state.cpfSummary,
        ) { state.defaultCpf = it }
        if (state.cpfSummary != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = state.removeDefaultCpf,
                    onCheckedChange = { if (editable) state.removeDefaultCpf = it },
                    modifier = Modifier.testTag("$TAG-remove-cpf"),
                )
                Text(FnrhText.REMOVE_DEFAULT_CPF)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = state.enabled,
                onCheckedChange = { if (editable) state.enabled = it },
                modifier = Modifier.testTag("$TAG-enabled"),
            )
            Text(FnrhText.ENABLED)
        }
        FormActions(state)
    }
}

@Composable
private fun EnvironmentChoice(
    state: FnrhSettingsState,
    editable: Boolean,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FnrhEnvironment.entries.forEach { choice ->
            FilterChip(
                selected = state.environment == choice,
                onClick = { if (editable) state.environment = choice },
                label = { Text(FnrhText.environment(choice.name)) },
                modifier = Modifier.testTag("$TAG-environment-${choice.name}"),
            )
        }
    }
}

@Composable
private fun FormActions(state: FnrhSettingsState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.message?.let { Text(it, modifier = Modifier.testTag("$TAG-message")) }
        if (state.canManage) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = state::save, enabled = state.canSave, modifier = Modifier.testTag("$TAG-save")) {
                    Text(FnrhText.SAVE)
                }
                OutlinedButton(
                    onClick = state::requestClear,
                    enabled = state.canSave,
                    modifier = Modifier.testTag("$TAG-clear"),
                ) { Text(FnrhText.CLEAR) }
            }
        }
    }
}

@Suppress("LongParameterList") // o campo, o rótulo, o valor, a recusa, a dica e o que a tela entrega
@Composable
private fun Field(
    name: String,
    label: String,
    value: String,
    error: String?,
    enabled: Boolean,
    hint: String?,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        readOnly = !enabled,
        singleLine = true,
        isError = error != null,
        visualTransformation = if (name == "password") PasswordVisualTransformation() else VisualTransformation.None,
        supportingText =
            (error ?: hint)?.let { text ->
                { Text(text, modifier = Modifier.testTag("$TAG-${if (error != null) "error" else "hint"}-$name")) }
            },
        modifier = Modifier.fillMaxWidth().testTag("$TAG-$name"),
    )
}
