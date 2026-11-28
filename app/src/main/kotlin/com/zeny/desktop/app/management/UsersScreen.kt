package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.zeny.desktop.sdk.model.UserResponse

private const val TAG = "users"

/**
 * A seção "Usuários" da "Gestão": o state nasce com a porta, a sessão e as permissões da casca, usa o coordenador de
 * aprovação da sessão e fecha (esvaziando senha e PIN dos diálogos) ao sair da seção ou ao trocar a sessão.
 */
@Composable
internal fun UsersSection(
    source: AccessSource,
    sessionId: String,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val approvals = LocalApprovalCoordinatorOrNull.current
    val state =
        remember(source, sessionId, permissions, approvals) {
            UsersState(
                source,
                scope,
                permissions,
                approve = approverOf(approvals),
                approveReset = approverOf(approvals),
            )
        }
    DisposableEffect(state) { onDispose { state.close() } }
    UsersScreen(state)
}

/**
 * A lista dos usuários com o filtro "Mostrar inativos", as marcas de cada um e as ações: "Editar" (ou "Ver"),
 * "Redefinir senha", "Redefinir PIN", "Sessões" (com `iam.sessions.manage`) e "Desativar"/"Reativar" com confirmação.
 * O formulário, a redefinição e as sessões abrem por cima.
 */
@Composable
internal fun UsersScreen(state: UsersState) {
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
                if (!state.canManage) Text(UsersText.READ_ONLY, modifier = Modifier.testTag("$TAG-read-only"))
                Toolbar(state)
                state.message?.let { Text(it, modifier = Modifier.testTag("$TAG-message")) }
                UserList(state)
            }
        }
    }
    state.form?.let { UserFormDialog(it, onClose = state::closeForm) }
    state.reset?.let { SecretResetDialog(it, onClose = state::closeReset) }
    state.sessions?.let { UserSessionsDialog(it, onClose = state::closeSessions) }
    state.pendingToggle?.let { ToggleConfirmation(state, it) }
}

@Composable
private fun Toolbar(state: UsersState) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.canManage) {
            Button(onClick = state::startCreate, enabled = !state.busy, modifier = Modifier.testTag("$TAG-create")) {
                Text(UsersText.NEW)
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
private fun UserList(state: UsersState) {
    if (state.visible.isEmpty()) {
        EmptyState(UsersText.EMPTY)
        return
    }
    state.visible.forEach { user ->
        val id = user.id.toString()
        Column(Modifier.fillMaxWidth().testTag("$TAG-row-$id"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val title = if (user.active) user.name else "${user.name} ${UsersText.INACTIVE_MARK}"
            Text("$title · ${user.login}", style = MaterialTheme.typography.titleMedium)
            Text(state.rolesOf(user), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                state.badgesOf(user).forEach { Text(it, style = MaterialTheme.typography.labelMedium) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { UserActions(state, user, id) }
        }
        HorizontalDivider()
    }
}

@Composable
private fun UserActions(
    state: UsersState,
    user: UserResponse,
    id: String,
) {
    val label = if (state.canManage) RoomRegistryText.EDIT else UsersText.VIEW
    val tag = if (state.canManage) "edit" else "view"
    OutlinedButton(
        onClick = { state.open(user) },
        enabled = !state.busy,
        modifier = Modifier.testTag("$TAG-$tag-$id"),
    ) { Text(label) }
    if (state.canManage) {
        OutlinedButton(
            onClick = { state.askReset(user, SecretKind.PASSWORD) },
            enabled = !state.busy,
            modifier = Modifier.testTag("$TAG-reset-password-$id"),
        ) { Text(UsersText.RESET_PASSWORD) }
        OutlinedButton(
            onClick = { state.askReset(user, SecretKind.PIN) },
            enabled = !state.busy,
            modifier = Modifier.testTag("$TAG-reset-pin-$id"),
        ) { Text(UsersText.RESET_PIN) }
        OutlinedButton(
            onClick = { state.askToggle(user) },
            enabled = !state.busy,
            modifier = Modifier.testTag("$TAG-toggle-$id"),
        ) { Text(if (user.active) RoomRegistryText.DEACTIVATE else RoomRegistryText.REACTIVATE) }
    }
    if (state.canSeeSessions) {
        OutlinedButton(
            onClick = { state.openSessions(user) },
            modifier = Modifier.testTag("$TAG-sessions-$id"),
        ) { Text(UsersText.SESSIONS) }
    }
}

@Composable
private fun ToggleConfirmation(
    state: UsersState,
    user: UserResponse,
) {
    val deactivate = user.active
    ConfirmDialog(
        title = if (deactivate) RoomRegistryText.DEACTIVATE else RoomRegistryText.REACTIVATE,
        message = if (deactivate) UsersText.deactivateQuestion(user.name) else UsersText.reactivateQuestion(user.name),
        confirmLabel = if (deactivate) RoomRegistryText.DEACTIVATE else RoomRegistryText.REACTIVATE,
        destructive = deactivate,
        onConfirm = state::confirmToggle,
        onDismiss = state::cancelToggle,
    )
}
