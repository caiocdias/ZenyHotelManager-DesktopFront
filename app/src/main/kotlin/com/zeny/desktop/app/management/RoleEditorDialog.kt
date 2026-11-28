package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState

private const val TAG = "role-editor"
private val DIALOG_WIDTH = 760.dp

/**
 * O editor de um perfil de acesso: nome, descrição e as concessões agrupadas por módulo, cada uma com a descrição do
 * catálogo, a marca "sensível", o escopo e os tetos por chave e unidade. A permissão que a sessão não tem aparece
 * desabilitada, com "Você não tem esta permissão". Sem o catálogo, só o aviso e a contagem. Com o `412`, só
 * "Recarregar". A aprovação de superior, se o servidor pedir, vem do `ApprovalCoordinator` por cima.
 */
@Composable
internal fun RoleEditorDialog(
    state: RoleEditorState,
    onClose: () -> Unit,
) {
    val version = state.version
    AlertDialog(
        onDismissRequest = { if (!state.saving) onClose() },
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("$TAG-dialog"),
        title = {
            Text(
                if (version ==
                    null
                ) {
                    RolesText.EDITOR_NEW
                } else {
                    "${RolesText.EDITOR_EDIT}: ${version.value.name}"
                },
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EditorBody(state)
                state.message?.let { Text(it, modifier = Modifier.testTag("$TAG-message")) }
            }
        },
        confirmButton = { EditorActions(state, onClose) },
    )
}

@Composable
private fun EditorBody(state: RoleEditorState) {
    val loadError = state.loadError
    when {
        state.loading -> {
            LoadingState()
        }

        loadError != null -> {
            Text(loadError, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-load-error"))
            Button(onClick = state::reload, modifier = Modifier.testTag("$TAG-retry")) { Text(RoomRegistryText.RETRY) }
        }

        else -> {
            state.catalogNotice?.let { Text(it, modifier = Modifier.testTag("$TAG-no-catalog")) }
            if (state.systemRole) Text(RolesText.SYSTEM_READ_ONLY, modifier = Modifier.testTag("$TAG-system"))
            val enabled = !state.readOnly && !state.saving && !state.staleOffered
            RegistryField(TAG, "name", RolesText.NAME, state.name, state.fieldErrors["name"], enabled) {
                state.name = it
            }
            RegistryField(
                TAG,
                "description",
                RolesText.DESCRIPTION,
                state.description,
                state.fieldErrors["description"],
                enabled,
            ) { state.description = it }
            Text(RolesText.GRANTS, style = MaterialTheme.typography.titleMedium)
            if (state.canReadCatalog) {
                state.groups.forEach { GroupView(state, it) }
            } else {
                Text(RolesText.grantCount(state.grantCount), modifier = Modifier.testTag("$TAG-grant-count"))
            }
        }
    }
}

@Composable
private fun GroupView(
    state: RoleEditorState,
    group: PermissionGroup,
) {
    HorizontalDivider()
    Text(
        group.label,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.testTag("$TAG-module-${group.module}"),
    )
    group.permissions.forEach { PermissionView(state, it) }
}

@Composable
private fun PermissionView(
    state: RoleEditorState,
    row: PermissionRow,
) {
    val code = row.code
    Column(Modifier.testTag("$TAG-permission-$code")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Checkbox(
                checked = row.granted,
                onCheckedChange = { state.toggle(code) },
                enabled = row.grantable && !state.saving,
                modifier = Modifier.testTag("$TAG-grant-$code"),
            )
            Text(row.label, Modifier.weight(1f, fill = false))
            if (row.sensitive) {
                Text(
                    RolesText.SENSITIVE,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.testTag("$TAG-sensitive-$code"),
                )
            }
        }
        row.disabledReason?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 48.dp).testTag("$TAG-not-own-$code"),
            )
        }
        if (row.granted) GrantDetails(state, row)
    }
}

@Composable
private fun GrantDetails(
    state: RoleEditorState,
    row: PermissionRow,
) {
    val code = row.code
    val enabled = row.editable && !state.saving
    Column(Modifier.padding(start = 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
            Text(RolesText.SCOPE, style = MaterialTheme.typography.labelLarge)
            row.scopeChoices.forEach { choice ->
                FilterChip(
                    selected = row.scope == choice.value,
                    onClick = { state.setScope(code, choice.value) },
                    label = { Text(choice.label) },
                    enabled = enabled,
                    modifier = Modifier.testTag("$TAG-scope-$code-${choice.value}"),
                )
            }
        }
        row.limits.forEach { LimitView(state, code, it, enabled) }
        row.notices.forEach {
            Text(it, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.testTag("$TAG-notice-$code"))
        }
    }
}

@Composable
private fun LimitView(
    state: RoleEditorState,
    code: String,
    limit: LimitRow,
    enabled: Boolean,
) {
    val tag = "$TAG-limit-$code-${limit.key}"
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = if (limit.unlimited) "" else limit.maxText,
            onValueChange = { state.setLimitMax(code, limit.key, it) },
            label = { Text("${RolesText.LIMIT_MAX} (${limit.unitLabel}) · ${limit.description}") },
            readOnly = !enabled || limit.unlimited,
            enabled = !limit.unlimited,
            isError = limit.error != null,
            supportingText =
                limit.error?.let { message ->
                    { Text(message, modifier = Modifier.testTag("$tag-error")) }
                },
            modifier = Modifier.weight(1f).testTag(tag),
        )
        Checkbox(
            checked = limit.unlimited,
            onCheckedChange = { state.setUnlimited(code, limit.key, it) },
            enabled = enabled,
            modifier = Modifier.testTag("$tag-unlimited"),
        )
        Text(RolesText.UNLIMITED)
    }
}

@Composable
private fun EditorActions(
    state: RoleEditorState,
    onClose: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onClose, enabled = !state.saving, modifier = Modifier.testTag("$TAG-close")) {
            Text(RolesText.CLOSE)
        }
        if (state.staleOffered) {
            Button(onClick = state::reload, enabled = !state.saving, modifier = Modifier.testTag("$TAG-reload")) {
                Text(RoomRegistryText.RELOAD)
            }
        } else if (!state.readOnly) {
            Button(onClick = state::save, enabled = state.canSave, modifier = Modifier.testTag("$TAG-save")) {
                Text(RoomRegistryText.SAVE)
            }
        }
    }
}
