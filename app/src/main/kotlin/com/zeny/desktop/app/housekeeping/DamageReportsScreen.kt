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
import com.zeny.desktop.design.input.MoneyField

private val DIALOG_WIDTH = 560.dp
private val DIALOG_MAX_BODY = 480.dp
private const val SEPARATOR = " · "

/**
 * A aba "Danos": "Atualizar", "Registrar dano" (com o registro), o aviso da última escrita, a falha com "Tentar de
 * novo", os danos na ordem do servidor (cada um abre o detalhe), o vazio e "Carregar mais"; ao lado, o dano aberto,
 * com a descrição e os textos livres (que só aparecem aqui), a falha da leitura com "Tentar de novo" e as ações de
 * quem gere, cada uma com o painel dela (revisão, cobrança com a confirmação, dispensa).
 */
@Composable
fun DamageReportsScreen(state: DamageReportsState) {
    Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Header(state)
            state.notice?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("dm-error"))
            }
            state.error?.let { error ->
                Text(
                    error.userMessage,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("dm-list-error"),
                )
                Button(onClick = state::retry, modifier = Modifier.testTag("dm-retry")) {
                    Text(HousekeepingText.RETRY)
                }
            }
            DamageList(state)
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
private fun Header(state: DamageReportsState) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(OccurrenceText.TAB_DAMAGES, style = MaterialTheme.typography.titleLarge)
        OutlinedButton(
            onClick = state::refresh,
            enabled = !state.loading,
            modifier = Modifier.testTag("dm-refresh"),
        ) { Text(HousekeepingText.REFRESH) }
        state.register?.let { form ->
            Button(onClick = form::open, modifier = Modifier.testTag("dm-register")) {
                Text(OccurrenceText.REGISTER_DAMAGE)
            }
        }
    }
}

@Composable
private fun DamageList(state: DamageReportsState) {
    val items = state.items
    when {
        items == null -> {
            if (state.error == null) LoadingState()
        }

        state.empty -> {
            Text(OccurrenceText.EMPTY_DAMAGES, Modifier.testTag("dm-empty"))
        }

        else -> {
            items.forEachIndexed { index, line ->
                Text(
                    listOf(line.location, line.status, line.occurredAt, line.source).joinToString(SEPARATOR),
                    Modifier
                        .fillMaxWidth()
                        .testTag("dm-item-$index")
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
            modifier = Modifier.testTag("dm-more"),
        ) { Text(HousekeepingText.LOAD_MORE) }
    }
}

@Composable
private fun DetailPane(state: DamageReportsState) {
    OutlinedButton(
        onClick = state::closeDetail,
        enabled = !state.writing,
        modifier = Modifier.testTag("dm-detail-close"),
    ) { Text(HousekeepingText.CLOSE) }
    state.detail?.let { detail ->
        Column(
            Modifier.semantics(mergeDescendants = true) {}.testTag("dm-detail"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(detail.title, style = MaterialTheme.typography.titleMedium)
            detail.lines.forEach { Text(it) }
            Text("${OccurrenceText.DESCRIPTION}: ${detail.description}")
        }
    }
    state.detailError?.let { error ->
        Text(error.userMessage, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("dm-detail-error"))
        OutlinedButton(onClick = state::retryDetail, modifier = Modifier.testTag("dm-detail-retry")) {
            Text(HousekeepingText.RETRY)
        }
    }
    if (state.actions.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.actions.forEach { action ->
                OutlinedButton(onClick = { state.startAction(action) }, modifier = Modifier.testTag(tagOf(action))) {
                    Text(action.label)
                }
            }
        }
    }
    when (state.action) {
        DamageAction.REVIEW -> ReviewPanel(state)
        DamageAction.CHARGE -> ChargePanel(state)
        DamageAction.WAIVE -> WaivePanel(state)
        null -> Unit
    }
}

/** "Registrar dano": a UH ou a área (só as listas que o perfil lê), a descrição, o custo estimado e a recusa. */
@Composable
private fun RegisterDialog(form: DamageRegisterForm) {
    if (!form.visible) return
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("dm-register-dialog"),
        title = { Text(OccurrenceText.REGISTER_DAMAGE) },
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
                    modifier = Modifier.testTag("dm-register-cancel"),
                ) { Text(HousekeepingText.CANCEL) }
                Button(
                    onClick = form::submit,
                    enabled = form.canSubmit,
                    modifier = Modifier.testTag("dm-register-submit"),
                ) { Text(OccurrenceText.SUBMIT) }
            }
        },
    )
}

@Composable
private fun RegisterBody(form: DamageRegisterForm) {
    if (form.loading) LoadingState()
    val enabled = !form.sending
    if (form.rooms.isNotEmpty()) {
        Choices(HousekeepingText.ROOM, "dm-register-room", form.rooms, form.roomId, enabled, form::chooseRoom)
    }
    if (form.areas.isNotEmpty()) {
        Choices(HousekeepingText.AREA, "dm-register-area", form.areas, form.areaId, enabled, form::chooseArea)
    }
    OutlinedTextField(
        value = form.description,
        onValueChange = { form.description = it },
        label = { Text(OccurrenceText.DESCRIPTION) },
        supportingText = { Text(form.warnings.joinToString(" ")) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag("dm-register-description"),
    )
    MoneyField(
        value = form.cost,
        onValueChange = { form.cost = it },
        label = OccurrenceText.ESTIMATED_COST,
        modifier = Modifier.fillMaxWidth().testTag("dm-register-cost"),
        enabled = enabled,
    )
    form.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("dm-register-error"))
    }
}

private fun tagOf(action: DamageAction): String =
    when (action) {
        DamageAction.REVIEW -> "dm-review"
        DamageAction.CHARGE -> "dm-charge"
        DamageAction.WAIVE -> "dm-waive"
    }
