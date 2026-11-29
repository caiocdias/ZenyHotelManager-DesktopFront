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

/**
 * A lista de um cadastro com o filtro "Mostrar inativos", o [beforeList] (um filtro, por exemplo), as linhas
 * ([rowText] e [rowDetail]) com "Editar" e
 * "Desativar"/"Reativar" (só com `rooms.registry.manage`), o formulário ([form]) e a confirmação. Com a leitura falha,
 * "Tentar de novo"; com o `412`, "Recarregar" no lugar do salvar.
 */
@Suppress("LongParameterList") // a lista, os textos e as três partes que mudam de um cadastro para outro
@Composable
internal fun <R : Any, I : Any> RegistryListScreen(
    state: RegistryListState<R, I>,
    texts: RegistryListTexts,
    rowText: (R) -> String,
    rowDetail: (R) -> String,
    beforeList: @Composable () -> Unit = {},
    form: @Composable () -> Unit,
) {
    val tag = texts.tag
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
                    modifier = Modifier.testTag("$tag-error"),
                )
                Button(onClick = state::reload, modifier = Modifier.testTag("$tag-retry")) {
                    Text(RoomRegistryText.RETRY)
                }
            }
        }

        else -> {
            Column(
                Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!state.canManage) Text(texts.readOnly, modifier = Modifier.testTag("$tag-read-only"))
                Toolbar(state, texts)
                state.message?.let { Text(it, modifier = Modifier.testTag("$tag-message")) }
                beforeList()
                if (state.formOpen) form()
                List(state, texts, rowText, rowDetail)
            }
        }
    }
    state.pendingToggle?.let { item ->
        val deactivate = state.isActive(item)
        val name = state.nameOf(item)
        ConfirmDialog(
            title = if (deactivate) RoomRegistryText.DEACTIVATE else RoomRegistryText.REACTIVATE,
            message =
                if (deactivate) {
                    RoomRegistryText.deactivateQuestion(
                        name,
                    )
                } else {
                    RoomRegistryText.reactivateQuestion(name)
                },
            confirmLabel = if (deactivate) RoomRegistryText.DEACTIVATE else RoomRegistryText.REACTIVATE,
            destructive = deactivate,
            onConfirm = state::confirmToggle,
            onDismiss = state::cancelToggle,
        )
    }
}

@Composable
private fun <R : Any, I : Any> Toolbar(
    state: RegistryListState<R, I>,
    texts: RegistryListTexts,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.canManage) {
            Button(
                onClick = state::startCreate,
                enabled = !state.saving,
                modifier = Modifier.testTag("${texts.tag}-create"),
            ) { Text(texts.newLabel) }
        }
        if (state.supportsDeactivation) {
            Checkbox(
                checked = state.showInactive,
                onCheckedChange = { state.showInactive = it },
                modifier = Modifier.testTag("${texts.tag}-show-inactive"),
            )
            Text(RoomRegistryText.SHOW_INACTIVE)
        }
    }
}

@Composable
private fun <R : Any, I : Any> List(
    state: RegistryListState<R, I>,
    texts: RegistryListTexts,
    rowText: (R) -> String,
    rowDetail: (R) -> String,
) {
    if (state.visible.isEmpty()) {
        EmptyState(RoomRegistryText.EMPTY)
        return
    }
    state.visible.forEach { item ->
        val id = state.idOf(item)
        Row(
            Modifier.fillMaxWidth().testTag("${texts.tag}-row-$id"),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(rowText(item), style = MaterialTheme.typography.titleMedium)
                val detail = rowDetail(item)
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall)
            }
            if (!state.isActive(item)) {
                Text(RoomRegistryText.INACTIVE, modifier = Modifier.testTag("${texts.tag}-inactive-$id"))
            }
            if (state.canOpen) {
                OutlinedButton(
                    onClick = { state.edit(item) },
                    enabled = !state.saving,
                    modifier = Modifier.testTag("${texts.tag}-edit-$id"),
                ) { Text(RoomRegistryText.EDIT) }
            }
            if (state.canManage && state.supportsDeactivation) {
                OutlinedButton(
                    onClick = { state.askToggle(item) },
                    enabled = !state.saving,
                    modifier = Modifier.testTag("${texts.tag}-toggle-$id"),
                ) { Text(if (state.isActive(item)) RoomRegistryText.DEACTIVATE else RoomRegistryText.REACTIVATE) }
            }
        }
        HorizontalDivider()
    }
}

/** As ações do formulário: "Salvar" e "Cancelar", ou "Recarregar" com o `412`. */
@Composable
internal fun <R : Any, I : Any> RegistryFormActions(
    state: RegistryListState<R, I>,
    tag: String,
    saveEnabled: Boolean = state.canSave,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.staleOffered) {
            Button(onClick = state::reload, modifier = Modifier.testTag("$tag-reload")) {
                Text(RoomRegistryText.RELOAD)
            }
        } else {
            Button(onClick = state::save, enabled = saveEnabled, modifier = Modifier.testTag("$tag-save")) {
                Text(RoomRegistryText.SAVE)
            }
        }
        OutlinedButton(
            onClick = state::cancelForm,
            enabled = !state.saving,
            modifier = Modifier.testTag("$tag-cancel"),
        ) { Text(RoomRegistryText.CANCEL) }
    }
}

/** Um campo de texto do formulário, com a recusa embaixo; [name] é o nome do campo no contrato. */
@Suppress("LongParameterList") // o campo, o rótulo, o valor, a recusa e o que a tela entrega
@Composable
internal fun RegistryField(
    tag: String,
    name: String,
    label: String,
    value: String,
    error: String?,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        readOnly = !enabled,
        isError = error != null,
        supportingText = error?.let { message -> { Text(message, modifier = Modifier.testTag("$tag-error-$name")) } },
        modifier = Modifier.fillMaxWidth().testTag("$tag-$name"),
    )
}
