package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.ConfirmDialog
import com.zeny.desktop.design.feedback.LoadingState

private const val FORM_TAG = "user-form"
private const val RESET_TAG = "user-reset"
private const val SESSIONS_TAG = "user-sessions"
private val DIALOG_WIDTH = 640.dp

/** O conteúdo de um campo mascarado: o rótulo, o valor digitado e a recusa (que nunca repete o valor). */
private class SecretInput(
    val label: String,
    val value: String,
    val error: String?,
) {
    override fun toString(): String = "SecretInput(label=$label, value=***)"
}

/** Um campo mascarado (senha e PIN): o texto nunca aparece e a recusa vem sem o valor. */
@Composable
private fun SecretField(
    tag: String,
    input: SecretInput,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = input.value,
        onValueChange = onValueChange,
        label = { Text(input.label) },
        readOnly = !enabled,
        singleLine = true,
        isError = input.error != null,
        visualTransformation = PasswordVisualTransformation(),
        supportingText = input.error?.let { message -> { Text(message, modifier = Modifier.testTag("$tag-error")) } },
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

/**
 * O formulário de um usuário: criar (login, nome, senha provisória e PIN mascarados com confirmação, perfis) ou editar
 * (nome e perfis, cada um com o seu "Salvar"). Os perfis sem permissão de ler a lista aparecem só leitura, com o aviso.
 * Com o `412`, só "Recarregar".
 */
@Composable
internal fun UserFormDialog(
    state: UserFormState,
    onClose: () -> Unit,
) {
    val version = state.version
    AlertDialog(
        onDismissRequest = { if (!state.saving) onClose() },
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("$FORM_TAG-dialog"),
        title = {
            Text(if (version == null) UsersText.EDITOR_NEW else "${UsersText.EDITOR_EDIT}: ${version.value.name}")
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormBody(state)
                state.message?.let { Text(it, modifier = Modifier.testTag("$FORM_TAG-message")) }
            }
        },
        confirmButton = { FormActions(state, onClose) },
    )
}

@Composable
private fun FormBody(state: UserFormState) {
    val loadError = state.loadError
    when {
        state.loading -> {
            LoadingState()
        }

        loadError != null -> {
            Text(
                loadError,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("$FORM_TAG-load-error"),
            )
            Button(onClick = state::reload, modifier = Modifier.testTag("$FORM_TAG-retry")) {
                Text(RoomRegistryText.RETRY)
            }
        }

        else -> {
            val enabled = state.canManage && !state.saving && !state.staleOffered
            val loginEnabled = enabled && state.creating
            RegistryField(FORM_TAG, "login", UsersText.LOGIN, state.login, state.fieldErrors["login"], loginEnabled) {
                state.login = it
            }
            RegistryField(FORM_TAG, "name", UsersText.NAME, state.name, state.fieldErrors["name"], enabled) {
                state.name = it
            }
            if (state.creating) SecretFields(state, enabled)
            RoleChoices(state)
        }
    }
}

@Composable
private fun SecretFields(
    state: UserFormState,
    enabled: Boolean,
) {
    val errors = state.fieldErrors
    SecretField("$FORM_TAG-password", SecretInput(UsersText.PASSWORD, state.password, errors["password"]), enabled) {
        state.password = it
    }
    SecretField(
        "$FORM_TAG-password-confirm",
        SecretInput(UsersText.PASSWORD_CONFIRM, state.passwordConfirm, null),
        enabled,
    ) { state.passwordConfirm = it }
    SecretField("$FORM_TAG-pin", SecretInput(UsersText.PIN, state.pin, errors["pin"]), enabled) { state.pin = it }
    SecretField("$FORM_TAG-pin-confirm", SecretInput(UsersText.PIN_CONFIRM, state.pinConfirm, null), enabled) {
        state.pinConfirm = it
    }
}

@Composable
private fun RoleChoices(state: UserFormState) {
    HorizontalDivider()
    Text(UsersText.ROLES, style = MaterialTheme.typography.titleMedium)
    if (!state.canReadRoles) Text(UsersText.ROLES_READ_ONLY, modifier = Modifier.testTag("$FORM_TAG-roles-read-only"))
    state.roleChoices.forEach { choice ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Checkbox(
                checked = choice.selected,
                onCheckedChange = { state.toggleRole(choice.id) },
                enabled = !state.rolesReadOnly && !state.saving && !state.staleOffered,
                modifier = Modifier.testTag("$FORM_TAG-role-${choice.id}"),
            )
            Text(choice.label)
        }
    }
}

@Composable
private fun FormActions(
    state: UserFormState,
    onClose: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.staleOffered) {
            Button(onClick = state::reload, modifier = Modifier.testTag("$FORM_TAG-reload")) {
                Text(RoomRegistryText.RETRY)
            }
        }
        if (state.creating && state.canManage) {
            Button(
                onClick = state::create,
                enabled = state.canSave,
                modifier = Modifier.testTag("$FORM_TAG-create"),
            ) { Text(UsersText.CREATE) }
        } else if (state.canManage) {
            Button(
                onClick = state::saveName,
                enabled = state.canSave,
                modifier = Modifier.testTag("$FORM_TAG-save-name"),
            ) { Text(UsersText.SAVE_NAME) }
            if (state.canReadRoles) {
                Button(
                    onClick = state::saveRoles,
                    enabled = state.canSave,
                    modifier = Modifier.testTag("$FORM_TAG-save-roles"),
                ) { Text(UsersText.SAVE_ROLES) }
            }
        }
        OutlinedButton(
            onClick = onClose,
            enabled = !state.saving,
            modifier = Modifier.testTag("$FORM_TAG-close"),
        ) { Text(UsersText.CLOSE) }
    }
}

/** A redefinição de senha ou de PIN: o valor novo e a confirmação, mascarados; a aprovação, se pedida, vem por cima. */
@Composable
internal fun SecretResetDialog(
    state: SecretResetState,
    onClose: () -> Unit,
) {
    val isPassword = state.kind == SecretKind.PASSWORD
    AlertDialog(
        onDismissRequest = { if (!state.saving) onClose() },
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("$RESET_TAG-dialog"),
        title = { Text(UsersText.resetTitle(state.kind, state.userName)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val secretLabel = if (isPassword) UsersText.NEW_PASSWORD else UsersText.NEW_PIN
                val confirmLabel = if (isPassword) UsersText.PASSWORD_CONFIRM else UsersText.PIN_CONFIRM
                SecretField("$RESET_TAG-secret", SecretInput(secretLabel, state.secret, state.error), !state.saving) {
                    state.secret = it
                }
                SecretField(
                    "$RESET_TAG-confirmation",
                    SecretInput(confirmLabel, state.confirmation, null),
                    !state.saving,
                ) { state.confirmation = it }
                state.message?.let { Text(it, modifier = Modifier.testTag("$RESET_TAG-message")) }
            }
        },
        confirmButton = {
            Button(
                onClick = state::submit,
                enabled = !state.saving,
                modifier = Modifier.testTag("$RESET_TAG-confirm"),
            ) { Text(UsersText.CONFIRM) }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onClose,
                enabled = !state.saving,
                modifier = Modifier.testTag("$RESET_TAG-cancel"),
            ) { Text(RoomRegistryText.CANCEL) }
        },
    )
}

/** As sessões do usuário: dispositivo e datas, "Esta sessão" na corrente e "Revogar" com confirmação nas outras. */
@Composable
internal fun UserSessionsDialog(
    state: UserSessionsState,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.busy) onClose() },
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("$SESSIONS_TAG-dialog"),
        title = { Text(UsersText.sessionsTitle(state.userName)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SessionsBody(state)
                state.message?.let { Text(it, modifier = Modifier.testTag("$SESSIONS_TAG-message")) }
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = onClose,
                enabled = !state.busy,
                modifier = Modifier.testTag("$SESSIONS_TAG-close"),
            ) { Text(UsersText.CLOSE) }
        },
    )
    state.pendingRevoke?.let {
        ConfirmDialog(
            title = UsersText.REVOKE,
            message = UsersText.revokeQuestion(state.deviceOf(it)),
            confirmLabel = UsersText.REVOKE,
            destructive = true,
            onConfirm = state::confirmRevoke,
            onDismiss = state::cancelRevoke,
        )
    }
}

@Composable
private fun SessionsBody(state: UserSessionsState) {
    val error = state.error
    when {
        state.loading -> {
            LoadingState()
        }

        error != null -> {
            Text(
                error.userMessage,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("$SESSIONS_TAG-error"),
            )
            Button(onClick = state::reload, modifier = Modifier.testTag("$SESSIONS_TAG-retry")) {
                Text(RoomRegistryText.RETRY)
            }
        }

        state.items.isEmpty() -> {
            Text(UsersText.SESSIONS_EMPTY)
        }

        else -> {
            state.items.forEach { session ->
                val id = session.id.toString()
                Row(
                    Modifier.fillMaxWidth().testTag("$SESSIONS_TAG-row-$id"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(state.deviceOf(session), style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Criada em ${state.createdOf(session)} · último uso ${state.lastSeenOf(session)} · " +
                                "vale até ${state.expiresOf(session)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (session.current) {
                        Text(UsersText.THIS_SESSION, modifier = Modifier.testTag("$SESSIONS_TAG-current-$id"))
                    }
                    if (state.canRevoke(session)) {
                        OutlinedButton(
                            onClick = { state.askRevoke(session) },
                            enabled = !state.busy,
                            modifier = Modifier.testTag("$SESSIONS_TAG-revoke-$id"),
                        ) { Text(UsersText.REVOKE) }
                    }
                }
            }
        }
    }
}
