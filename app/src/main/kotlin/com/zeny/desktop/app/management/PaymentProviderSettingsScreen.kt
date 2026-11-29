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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.zeny.desktop.core.facade.PaymentEnvironment
import com.zeny.desktop.design.feedback.ConfirmDialog
import com.zeny.desktop.design.feedback.LoadingState
import kotlinx.coroutines.launch
import java.awt.datatransfer.StringSelection

private const val TAG = "payment-settings"

/** A aba "Configuração": o provedor, o ambiente, "Ligado", o identificador e o segredo do cliente, e a limpeza. */
@Composable
internal fun PaymentProviderSettingsScreen(state: PaymentProviderSettingsState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ProviderChoice(state)
        val error = state.error
        val notFound = state.notFound
        when {
            state.loading && error == null -> {
                LoadingState()
            }

            error != null -> {
                Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error"))
                Button(onClick = { state.reload() }, modifier = Modifier.testTag("$TAG-retry")) {
                    Text(PaymentProvidersText.REFRESH)
                }
            }

            notFound != null -> {
                Text(PaymentProvidersText.NOT_FOUND_TITLE, modifier = Modifier.testTag("$TAG-not-found"))
                Text(notFound, modifier = Modifier.testTag("$TAG-not-found-detail"))
            }

            state.hasForm -> {
                SettingsForm(state)
            }
        }
    }
    if (state.confirmingClear) {
        ConfirmDialog(
            title = PaymentProvidersText.CLEAR,
            message = PaymentProvidersText.CLEAR_WARNING,
            confirmLabel = PaymentProvidersText.CLEAR,
            destructive = true,
            onConfirm = state::confirm,
            onDismiss = state::cancel,
        )
    }
    if (state.confirmingWebhook) {
        ConfirmDialog(
            title = PaymentProvidersText.WEBHOOK_GENERATE,
            message = PaymentProvidersText.WEBHOOK_REPLACE_WARNING,
            confirmLabel = PaymentProvidersText.WEBHOOK_GENERATE,
            destructive = true,
            onConfirm = state::confirmWebhook,
            onDismiss = state::cancel,
        )
    }
    state.webhookSecret?.let { WebhookSecretDialog(state, it) }
}

/** O segredo do webhook, uma vez: o aviso, o texto para anotar e "Copiar" (só no clique). Fechar o apaga do estado. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun WebhookSecretDialog(
    state: PaymentProviderSettingsState,
    shown: ShownWebhookSecret,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        modifier = Modifier.testTag("$TAG-webhook-dialog"),
        title = { Text(PaymentProvidersText.WEBHOOK_SECRET_TITLE) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    PaymentProvidersText.WEBHOOK_SECRET_WARNING,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("$TAG-webhook-warning"),
                )
                Text(shown.value, modifier = Modifier.testTag("$TAG-webhook-value"))
                Text(PaymentProvidersText.COPY_WARNING, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    state.copyWebhookSecret { text ->
                        scope.launch { clipboard.setClipEntry(ClipEntry(StringSelection(text))) }
                    }
                },
                modifier = Modifier.testTag("$TAG-webhook-copy"),
            ) { Text(PaymentProvidersText.COPY) }
        },
        dismissButton = {
            TextButton(onClick = state::closeWebhookSecret, modifier = Modifier.testTag("$TAG-webhook-close")) {
                Text(PaymentProvidersText.CLOSE)
            }
        },
    )
}

@Composable
private fun ProviderChoice(state: PaymentProviderSettingsState) {
    Text(PaymentProvidersText.PROVIDER, style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        KNOWN_PAYMENT_PROVIDER_CODES.forEach { known ->
            FilterChip(
                selected = state.code == known,
                onClick = { state.select(known) },
                label = { Text(known) },
                modifier = Modifier.testTag("$TAG-provider-$known"),
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        OutlinedTextField(
            value = state.otherCode,
            onValueChange = { state.otherCode = it },
            label = { Text(PaymentProvidersText.OTHER_CODE) },
            singleLine = true,
            isError = state.fieldErrors["code"] != null,
            supportingText =
                state.fieldErrors["code"]?.let { text ->
                    { Text(text, modifier = Modifier.testTag("$TAG-error-code")) }
                },
            modifier = Modifier.testTag("$TAG-other-code"),
        )
        OutlinedButton(onClick = state::openOther, modifier = Modifier.testTag("$TAG-open-other")) {
            Text(PaymentProvidersText.OPEN_OTHER)
        }
    }
}

@Composable
private fun SettingsForm(state: PaymentProviderSettingsState) {
    val editable = state.canManage && !state.saving
    state.status?.let {
        Column(Modifier.testTag("$TAG-status")) {
            Text(
                it.integration,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("$TAG-state"),
            )
            Text(it.lastSuccess)
            Text(it.lastFailure)
        }
    }
    Text(PaymentProvidersText.ENVIRONMENT, style = MaterialTheme.typography.titleSmall)
    EnvironmentChoice(state, editable)
    state.unknownEnvironment?.let { Text(it, modifier = Modifier.testTag("$TAG-environment-current")) }
    state.fieldErrors["environment"]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error-environment"))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = state.enabled,
            onCheckedChange = { if (editable) state.enabled = it },
            modifier = Modifier.testTag("$TAG-enabled"),
        )
        Text(PaymentProvidersText.ENABLED)
    }
    state.fieldErrors["enabled"]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error-enabled"))
    }
    Field("clientId", PaymentProvidersText.CLIENT_ID, state.clientId, state.fieldErrors["clientId"], editable, null) {
        state.clientId = it
    }
    Field(
        "clientSecret",
        PaymentProvidersText.CLIENT_SECRET,
        state.clientSecret,
        state.fieldErrors[CLIENT_SECRET],
        editable,
        state.secretSummary,
    ) { state.clientSecret = it }
    state.message?.let { Text(it, modifier = Modifier.testTag("$TAG-message")) }
    if (state.canManage) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = state::save, enabled = state.canSave, modifier = Modifier.testTag("$TAG-save")) {
                Text(PaymentProvidersText.SAVE)
            }
            OutlinedButton(
                onClick = state::requestClear,
                enabled = state.canSave,
                modifier = Modifier.testTag("$TAG-clear"),
            ) { Text(PaymentProvidersText.CLEAR) }
            OutlinedButton(
                onClick = state::requestWebhookSecret,
                enabled = state.canSave,
                modifier = Modifier.testTag("$TAG-webhook"),
            ) { Text(PaymentProvidersText.WEBHOOK_GENERATE) }
        }
    }
}

@Composable
private fun EnvironmentChoice(
    state: PaymentProviderSettingsState,
    editable: Boolean,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PaymentEnvironment.entries.forEach { choice ->
            FilterChip(
                selected = state.environment == choice,
                onClick = { if (editable) state.environment = choice },
                label = { Text(PaymentProvidersText.environment(choice.name)) },
                modifier = Modifier.testTag("$TAG-environment-${choice.name}"),
            )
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
        visualTransformation =
            if (name == "clientSecret") PasswordVisualTransformation() else VisualTransformation.None,
        supportingText =
            (error ?: hint)?.let { text ->
                { Text(text, modifier = Modifier.testTag("$TAG-${if (error != null) "error" else "hint"}-$name")) }
            },
        modifier = Modifier.fillMaxWidth().testTag("$TAG-$name"),
    )
}
