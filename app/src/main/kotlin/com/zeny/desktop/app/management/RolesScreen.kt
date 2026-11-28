package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.approval.LocalApprovalCoordinatorOrNull
import com.zeny.desktop.design.feedback.ConfirmDialog
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.sdk.model.RoleResponse

private const val TAG = "roles"
private val DUPLICATE_WIDTH = 520.dp

/**
 * A seção "Perfis de acesso" da "Gestão": o state nasce com a porta, a sessão e as permissões da casca, usa o
 * coordenador de aprovação da sessão e fecha ao sair da seção.
 */
@Composable
internal fun RolesSection(
    source: AccessSource,
    sessionId: String,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val approvals = LocalApprovalCoordinatorOrNull.current
    val state =
        remember(source, sessionId, permissions, approvals) {
            RolesState(source, scope, permissions, approve = approverOf(approvals))
        }
    DisposableEffect(state) { onDispose { state.close() } }
    RolesScreen(state)
}

/**
 * A lista dos perfis com o filtro "Mostrar inativos", o modelo de origem e a marca "do sistema"; "Editar" (ou "Ver",
 * sem a permissão ou no perfil do sistema), "Duplicar" e "Desativar"/"Reativar" com confirmação. O editor abre por
 * cima, no [RoleEditorDialog].
 */
@Composable
internal fun RolesScreen(state: RolesState) {
    val error = state.error
    when {
        state.loading -> {
            LoadingState()
        }

        error != null -> {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    error.userMessage,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("$TAG-error"),
                )
                Button(onClick = state::reload, modifier = Modifier.testTag("$TAG-retry")) {
                    Text(RoomRegistryText.RETRY)
                }
            }
        }

        else -> {
            Column(
                Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!state.canManage) Text(RolesText.READ_ONLY, modifier = Modifier.testTag("$TAG-read-only"))
                Toolbar(state)
                state.message?.let { Text(it, modifier = Modifier.testTag("$TAG-message")) }
                RoleList(state)
            }
        }
    }
    state.editor?.let { RoleEditorDialog(it, onClose = state::closeEditor) }
    state.pendingToggle?.let { ToggleConfirmation(state, it) }
    state.duplicating?.let { DuplicateDialog(state, it) }
}

@Composable
private fun Toolbar(state: RolesState) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.canManage) {
            Button(onClick = state::startCreate, enabled = !state.busy, modifier = Modifier.testTag("$TAG-create")) {
                Text(RolesText.NEW)
            }
        }
        Checkbox(
            checked = state.showInactive,
            onCheckedChange = { state.showInactive = it },
            modifier = Modifier.testTag("$TAG-show-inactive"),
        )
        Text(RoomRegistryText.SHOW_INACTIVE)
    }
}

@Composable
private fun RoleList(state: RolesState) {
    if (state.visible.isEmpty()) {
        EmptyState(RolesText.EMPTY)
        return
    }
    state.visible.forEach { role ->
        val id = role.id.toString()
        Row(
            Modifier.fillMaxWidth().testTag("$TAG-row-$id"),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(roleLabel(role.name, role.active), style = MaterialTheme.typography.titleMedium)
                state.templateOf(role)?.let {
                    Text("${RolesText.TEMPLATE}: $it", style = MaterialTheme.typography.bodySmall)
                }
                if (role.description.isNotBlank()) Text(role.description, style = MaterialTheme.typography.bodySmall)
            }
            if (role.systemRole) Text(RolesText.SYSTEM, modifier = Modifier.testTag("$TAG-system-$id"))
            RoleActions(state, role, id)
        }
        HorizontalDivider()
    }
}

@Composable
private fun RoleActions(
    state: RolesState,
    role: RoleResponse,
    id: String,
) {
    if (state.canEdit(role)) {
        OutlinedButton(
            onClick = { state.open(role) },
            enabled = !state.busy,
            modifier = Modifier.testTag("$TAG-edit-$id"),
        ) { Text(RoomRegistryText.EDIT) }
    } else {
        OutlinedButton(
            onClick = { state.open(role) },
            enabled = !state.busy,
            modifier = Modifier.testTag("$TAG-view-$id"),
        ) { Text(RolesText.VIEW) }
    }
    if (state.canDuplicate()) {
        OutlinedButton(
            onClick = { state.askDuplicate(role) },
            enabled = !state.busy,
            modifier = Modifier.testTag("$TAG-duplicate-$id"),
        ) { Text(RolesText.DUPLICATE) }
    }
    if (state.canToggle(role)) {
        OutlinedButton(
            onClick = { state.askToggle(role) },
            enabled = !state.busy,
            modifier = Modifier.testTag("$TAG-toggle-$id"),
        ) { Text(if (role.active) RoomRegistryText.DEACTIVATE else RoomRegistryText.REACTIVATE) }
    }
}

@Composable
private fun ToggleConfirmation(
    state: RolesState,
    role: RoleResponse,
) {
    val deactivate = role.active
    ConfirmDialog(
        title = if (deactivate) RoomRegistryText.DEACTIVATE else RoomRegistryText.REACTIVATE,
        message = if (deactivate) RolesText.deactivateQuestion(role.name) else RolesText.reactivateQuestion(role.name),
        confirmLabel = if (deactivate) RoomRegistryText.DEACTIVATE else RoomRegistryText.REACTIVATE,
        destructive = deactivate,
        onConfirm = state::confirmToggle,
        onDismiss = state::cancelToggle,
    )
}

@Composable
private fun DuplicateDialog(
    state: RolesState,
    role: RoleResponse,
) {
    val tag = "$TAG-duplicate"
    AlertDialog(
        onDismissRequest = state::cancelDuplicate,
        modifier = Modifier.widthIn(max = DUPLICATE_WIDTH).testTag("$tag-dialog"),
        title = { Text("${RolesText.DUPLICATE_TITLE}: ${role.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RegistryField(tag, "name", RolesText.NAME, state.duplicateName, state.duplicateErrors["name"], true) {
                    state.duplicateName = it
                }
                RegistryField(
                    tag,
                    "description",
                    RolesText.DUPLICATE_DESCRIPTION_HINT,
                    state.duplicateDescription,
                    state.duplicateErrors["description"],
                    true,
                ) { state.duplicateDescription = it }
                state.message?.takeIf { state.busy.not() }?.let {
                    Text(
                        it,
                        modifier = Modifier.testTag("$tag-message"),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = state::confirmDuplicate,
                enabled = !state.busy,
                modifier = Modifier.testTag("$tag-confirm"),
            ) {
                Text(RolesText.DUPLICATE)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = state::cancelDuplicate,
                enabled = !state.busy,
                modifier = Modifier.testTag("$tag-cancel"),
            ) {
                Text(RoomRegistryText.CANCEL)
            }
        },
    )
}
