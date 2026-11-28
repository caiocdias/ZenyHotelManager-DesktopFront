package com.zeny.desktop.app.housekeeping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.input.DateInput

private val DIALOG_WIDTH = 560.dp
private val DIALOG_MAX_BODY = 480.dp

/**
 * O formulário "Nova tarefa avulsa", aberto enquanto o [state] está visível: a data da aba, o tipo de limpeza, a UH ou
 * a área (só as listas que o perfil lê), as observações com o aviso do contrato e a recusa do último pedido.
 * "Cancelar" e "Pedir" ficam desabilitados com o pedido em voo.
 */
@Composable
fun HousekeepingRequestDialog(state: HousekeepingRequestFormState) {
    if (!state.visible) return
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("hk-request-dialog"),
        title = { Text(HousekeepingText.NEW_REQUEST) },
        text = {
            Column(
                Modifier.heightIn(max = DIALOG_MAX_BODY).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { RequestBody(state) }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = state::cancel,
                    enabled = !state.sending,
                    modifier = Modifier.testTag("hk-request-cancel"),
                ) { Text(HousekeepingText.CANCEL) }
                Button(
                    onClick = state::submit,
                    enabled = state.canSubmit,
                    modifier = Modifier.testTag("hk-request-submit"),
                ) { Text(HousekeepingText.SUBMIT) }
            }
        },
    )
}

@Composable
private fun RequestBody(state: HousekeepingRequestFormState) {
    state.date?.let { Text("${HousekeepingText.DATE}: ${DateInput.format(it)}") }
    if (state.loading) LoadingState()
    val enabled = !state.sending
    Choices(HousekeepingText.CLEANING_TYPE, "hk-request-type", state.types, state.typeId, enabled, state::chooseType)
    if (state.rooms.isNotEmpty()) {
        Choices(HousekeepingText.ROOM, "hk-request-room", state.rooms, state.roomId, enabled, state::chooseRoom)
    }
    if (state.areas.isNotEmpty()) {
        Choices(HousekeepingText.AREA, "hk-request-area", state.areas, state.areaId, enabled, state::chooseArea)
    }
    OutlinedTextField(
        value = state.notes,
        onValueChange = { state.notes = it },
        label = { Text(HousekeepingText.NOTES) },
        supportingText = { Text(HousekeepingText.NOTES_WARNING) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag("hk-request-notes"),
    )
    state.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("hk-request-error"))
    }
}

/** Um grupo de escolha única: o rótulo e as opções, cada uma com a marca `<tag>-<índice>` (também nos danos). */
@Suppress("LongParameterList") // o rótulo, a marca, as opções, a escolhida, se vale e a ação de cada grupo
@Composable
internal fun Choices(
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
