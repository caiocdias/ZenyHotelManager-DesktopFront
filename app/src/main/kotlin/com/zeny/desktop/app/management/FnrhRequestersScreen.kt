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
import com.zeny.desktop.design.feedback.ConfirmDialog
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.LoadingState

private const val TAG = "fnrh-requesters"

/** A aba "Solicitantes": a lista (nome e CPF mascarado), definir ou trocar o CPF e desativar. */
@Composable
internal fun FnrhRequestersScreen(state: FnrhRequestersState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("$TAG-error"),
            )
        }
        state.message?.let { Text(it, modifier = Modifier.testTag("$TAG-message")) }
        if (state.loading) LoadingState()
        if (!state.loading && state.error == null && state.rows.isEmpty()) EmptyState(FnrhText.NO_REQUESTERS)
        state.rows.forEach { row ->
            Row(
                Modifier.fillMaxWidth().testTag("$TAG-row-${row.userId}"),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${row.name} · ${row.cpf}", Modifier.weight(1f))
                if (state.canManage) {
                    OutlinedButton(
                        onClick = { state.requestDeactivate(row.userId) },
                        modifier = Modifier.testTag("$TAG-deactivate-${row.userId}"),
                    ) { Text(FnrhText.DEACTIVATE) }
                }
            }
            HorizontalDivider()
        }
        if (state.canManage) DefineForm(state)
    }
    state.pendingDeactivation?.let {
        ConfirmDialog(
            title = FnrhText.DEACTIVATE,
            message = FnrhText.DEACTIVATE_WARNING,
            confirmLabel = FnrhText.DEACTIVATE,
            destructive = true,
            onConfirm = state::confirmDeactivation,
            onDismiss = state::cancelDeactivation,
        )
    }
}

@Composable
private fun DefineForm(state: FnrhRequestersState) {
    Text(FnrhText.DEFINE_REQUESTER, style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        state.users.forEach { user ->
            FilterChip(
                selected = state.selectedUser == user.id,
                onClick = { state.selectedUser = user.id },
                label = { Text(user.name) },
                modifier = Modifier.testTag("$TAG-user-${user.id}"),
            )
        }
    }
    state.fieldErrors["userId"]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    OutlinedTextField(
        value = state.cpf,
        onValueChange = { state.cpf = it },
        label = { Text(FnrhText.CPF) },
        singleLine = true,
        isError = state.fieldErrors["cpf"] != null,
        supportingText =
            state.fieldErrors["cpf"]?.let { text ->
                { Text(text, modifier = Modifier.testTag("$TAG-error-cpf")) }
            },
        modifier = Modifier.fillMaxWidth().testTag("$TAG-cpf"),
    )
    Button(onClick = state::set, enabled = !state.busy, modifier = Modifier.testTag("$TAG-save")) {
        Text(FnrhText.SAVE)
    }
}
