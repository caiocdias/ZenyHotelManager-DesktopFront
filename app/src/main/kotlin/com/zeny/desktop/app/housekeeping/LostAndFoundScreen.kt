package com.zeny.desktop.app.housekeeping

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState

private val DIALOG_WIDTH = 560.dp
private val DIALOG_MAX_BODY = 480.dp
private const val SEPARATOR = " · "

/**
 * A aba "Achados": "Atualizar", "Registrar achado" (com o registro), o filtro ("Todos", "Vencidos", "No prazo"), o
 * aviso da última escrita (sem o detalhe aberto), a falha com "Tentar de novo", os itens na ordem do servidor (cada
 * um abre o detalhe), o vazio e "Carregar mais"; ao lado, o item aberto, com a descrição e os textos livres (que só
 * aparecem aqui), a falha da leitura com "Tentar de novo", a recusa da última escrita e as ações de quem gere, cada
 * uma com o campo, os avisos e "Confirmar".
 */
@Composable
fun LostAndFoundScreen(state: LostAndFoundState) {
    Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(OccurrenceText.TAB_LOST_FOUND, style = MaterialTheme.typography.titleLarge)
                OutlinedButton(
                    onClick = state::refresh,
                    enabled = !state.loading,
                    modifier = Modifier.testTag("lf-refresh"),
                ) { Text(HousekeepingText.REFRESH) }
                state.register?.let { form ->
                    Button(onClick = form::open, modifier = Modifier.testTag("lf-register")) {
                        Text(OccurrenceText.REGISTER_ITEM)
                    }
                }
            }
            FilterRow(state)
            // Sem o detalhe aberto, o aviso (o do registro com resultado desconhecido) fica no topo da lista.
            if (state.openId == null) state.notice?.let { Notice(it) }
            state.error?.let { error ->
                Text(
                    error.userMessage,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("lf-list-error"),
                )
                Button(onClick = state::retry, modifier = Modifier.testTag("lf-retry")) {
                    Text(HousekeepingText.RETRY)
                }
            }
            ItemList(state)
        }
        if (state.openId != null) {
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { DetailPane(state) }
        }
    }
    state.register?.let { RegisterDialog(it) }
}

@Composable
private fun FilterRow(state: LostAndFoundState) {
    FlowRow(Modifier.testTag("lf-filter"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LostAndFoundFilter.entries.forEachIndexed { index, filter ->
            FilterChip(
                selected = state.filter == filter,
                onClick = { state.chooseFilter(filter) },
                label = { Text(filter.label) },
                modifier = Modifier.testTag("lf-filter-$index"),
            )
        }
    }
}

@Composable
private fun ItemList(state: LostAndFoundState) {
    val items = state.items
    when {
        items == null -> {
            if (state.error == null) LoadingState()
        }

        state.empty -> {
            Text(OccurrenceText.EMPTY_ITEMS, Modifier.testTag("lf-empty"))
        }

        else -> {
            items.forEachIndexed { index, line ->
                Text(
                    textOf(line),
                    Modifier
                        .fillMaxWidth()
                        .testTag("lf-item-$index")
                        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
                        .clickable(role = Role.Button) { state.open(line.id) }
                        .padding(8.dp),
                )
            }
        }
    }
    if (state.hasMore) {
        OutlinedButton(
            onClick = state::loadMore,
            enabled = !state.loading,
            modifier = Modifier.testTag("lf-more"),
        ) { Text(HousekeepingText.LOAD_MORE) }
    }
}

@Composable
private fun DetailPane(state: LostAndFoundState) {
    OutlinedButton(
        onClick = state::closeDetail,
        enabled = !state.writing,
        modifier = Modifier.testTag("lf-detail-close"),
    ) { Text(HousekeepingText.CLOSE) }
    state.detail?.let { detail ->
        Column(
            Modifier.semantics(mergeDescendants = true) {}.testTag("lf-detail"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(detail.title, style = MaterialTheme.typography.titleMedium)
            detail.lines.forEach { Text(it) }
            Text("${OccurrenceText.DESCRIPTION}: ${detail.description}")
        }
    }
    state.detailError?.let { error ->
        Text(error.userMessage, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("lf-detail-error"))
        OutlinedButton(onClick = state::retryDetail, modifier = Modifier.testTag("lf-detail-retry")) {
            Text(HousekeepingText.RETRY)
        }
    }
    state.notice?.let { Notice(it) }
    if (state.actions.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.actions.forEach { action ->
                OutlinedButton(onClick = { state.startAction(action) }, modifier = Modifier.testTag(uiOf(action).tag)) {
                    Text(action.label)
                }
            }
        }
    }
    state.action?.let { ActionPanel(state, it) }
}

/** A recusa ou o aviso da última escrita. */
@Composable
private fun Notice(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("lf-error"))
}

/** O campo da ação escolhida, com os avisos do texto livre, a recusa do campo, "Cancelar" e "Confirmar". */
@Composable
private fun ActionPanel(
    state: LostAndFoundState,
    action: LostAndFoundAction,
) {
    val ui = uiOf(action)
    Text(action.label, style = MaterialTheme.typography.titleSmall)
    OutlinedTextField(
        value = state.actionText,
        onValueChange = { state.actionText = it },
        label = { Text(ui.fieldLabel) },
        enabled = !state.writing,
        modifier = Modifier.fillMaxWidth().testTag(ui.fieldTag),
    )
    state.actionWarnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    state.fieldError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("lf-field-error"))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = state::cancelAction,
            enabled = !state.writing,
            modifier = Modifier.testTag("lf-action-cancel"),
        ) { Text(HousekeepingText.CANCEL) }
        Button(onClick = state::confirm, enabled = state.canConfirm, modifier = Modifier.testTag("lf-confirm")) {
            Text(OccurrenceText.CONFIRM)
        }
    }
}

/** "Registrar achado": a UH ou a área (só as listas que o perfil lê), a descrição, a guarda e a recusa. */
@Composable
private fun RegisterDialog(form: LostAndFoundRegisterForm) {
    if (!form.visible) return
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("lf-register-dialog"),
        title = { Text(OccurrenceText.REGISTER_ITEM) },
        text = {
            Column(
                Modifier.heightIn(max = DIALOG_MAX_BODY).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { RegisterBody(form) }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = form::cancel,
                    enabled = !form.sending,
                    modifier = Modifier.testTag("lf-register-cancel"),
                ) { Text(HousekeepingText.CANCEL) }
                Button(
                    onClick = form::submit,
                    enabled = form.canSubmit,
                    modifier = Modifier.testTag("lf-register-submit"),
                ) { Text(OccurrenceText.SUBMIT) }
            }
        },
    )
}

@Composable
private fun RegisterBody(form: LostAndFoundRegisterForm) {
    if (form.loading) LoadingState()
    val enabled = !form.sending
    if (form.rooms.isNotEmpty()) {
        Locations(HousekeepingText.ROOM, "lf-register-room", form.rooms, form.roomId, enabled, form::chooseRoom)
    }
    if (form.areas.isNotEmpty()) {
        Locations(HousekeepingText.AREA, "lf-register-area", form.areas, form.areaId, enabled, form::chooseArea)
    }
    OutlinedTextField(
        value = form.description,
        onValueChange = { form.description = it },
        label = { Text(OccurrenceText.DESCRIPTION) },
        supportingText = { Text(OccurrenceText.GUEST_DATA_WARNING) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag("lf-register-description"),
    )
    OutlinedTextField(
        value = form.storagePlace,
        onValueChange = { form.storagePlace = it },
        label = { Text(OccurrenceText.STORAGE_PLACE) },
        supportingText = { Text(OccurrenceText.GUEST_DATA_WARNING) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag("lf-register-storage"),
    )
    form.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("lf-register-error"))
    }
}

@Suppress("LongParameterList") // o rótulo, a marca, as opções, a escolhida, se vale e a ação de cada grupo
@Composable
private fun Locations(
    label: String,
    tag: String,
    options: List<RequestOption>,
    selected: String?,
    enabled: Boolean,
    choose: (String) -> Unit,
) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    FlowRow(Modifier.testTag(tag), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { index, option ->
            FilterChip(
                selected = selected == option.id,
                onClick = { choose(option.id) },
                label = { Text(option.label) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-$index"),
            )
        }
    }
}

/** A marca do botão de uma ação, a do campo dela e o rótulo do campo. */
private class ActionUi(
    val tag: String,
    val fieldTag: String,
    val fieldLabel: String,
)

private fun uiOf(action: LostAndFoundAction): ActionUi =
    when (action) {
        LostAndFoundAction.STORAGE -> ActionUi("lf-storage", "lf-storage-place", OccurrenceText.STORAGE_PLACE)
        LostAndFoundAction.RETURN -> ActionUi("lf-return", "lf-return-to", OccurrenceText.RETURN_TO)
        LostAndFoundAction.DISCARD -> ActionUi("lf-discard", "lf-reason", OccurrenceText.REASON)
        LostAndFoundAction.DONATE -> ActionUi("lf-donate", "lf-reason", OccurrenceText.REASON)
    }

/** "<local> · <situação>[ · Prazo de guarda vencido] · Achado em <quando> · <origem>". */
private fun textOf(line: LostFoundLine): String =
    listOfNotNull(line.location, line.status, line.expired, line.foundAt, line.source).joinToString(SEPARATOR)
