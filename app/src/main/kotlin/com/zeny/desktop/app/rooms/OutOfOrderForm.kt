package com.zeny.desktop.app.rooms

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
import com.zeny.desktop.core.facade.ReturnHousekeeping
import com.zeny.desktop.design.input.DateField

private val DIALOG_WIDTH = 560.dp
private val DIALOG_MAX_BODY = 480.dp

/**
 * O formulário do bloqueio ("Novo bloqueio" ou "Editar bloqueio"), aberto enquanto o [state] está visível: a UH pelo
 * número, "Tipo", "Início", "Fim", "Motivo", "Responsável" e "Situação na liberação", com a recusa de cada campo
 * embaixo dele e o resultado da última escrita. "Cancelar" e "Salvar" ficam desabilitados com a escrita em voo.
 */
@Composable
fun OutOfOrderForm(state: OutOfOrderFormState) {
    if (!state.visible) return
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("block-form"),
        title = { Text(state.title) },
        text = {
            Column(
                Modifier.heightIn(max = DIALOG_MAX_BODY).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { FormBody(state) }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = state::cancel,
                    enabled = !state.writing,
                    modifier = Modifier.testTag("block-cancel"),
                ) { Text("Cancelar") }
                Button(
                    onClick = state::save,
                    enabled = state.canSave,
                    modifier = Modifier.testTag("block-save"),
                ) { Text("Salvar") }
            }
        },
    )
}

/** O resultado com que o formulário fechou (o período liberado ou que sumiu), fora do formulário. */
@Composable
internal fun OutOfOrderFormNotice(state: OutOfOrderFormState) {
    if (state.visible) return
    state.message?.let { FormMessage(it) }
}

@Composable
private fun FormBody(state: OutOfOrderFormState) {
    Text(state.room, style = MaterialTheme.typography.titleSmall)
    Label("Tipo")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.kinds.forEach { kind ->
            FilterChip(
                selected = state.kind == kind,
                onClick = { state.kind = kind },
                label = { Text(outOfOrderKindLabel(kind)) },
                enabled = !state.editing && !state.writing,
                modifier = Modifier.testTag("block-kind-${kind.name}"),
            )
        }
    }
    DateField(
        value = state.startsOn,
        onValueChange = { state.startsOn = it },
        label = "Início",
        modifier = Modifier.fillMaxWidth().testTag("block-starts-on"),
        enabled = !state.writing,
    )
    FieldError(state, START_FIELD)
    DateField(
        value = state.endsOn,
        onValueChange = { state.endsOn = it },
        label = "Fim",
        modifier = Modifier.fillMaxWidth().testTag("block-ends-on"),
        enabled = !state.writing,
    )
    FieldError(state, END_FIELD)
    TextInput(state.reason, { state.reason = it }, "Motivo", "block-reason", !state.writing)
    FieldError(state, REASON_FIELD)
    TextInput(state.responsible, { state.responsible = it }, "Responsável", "block-responsible", !state.writing)
    FieldError(state, RESPONSIBLE_FIELD)
    Label("Situação na liberação")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ReturnHousekeeping.entries.forEach { status ->
            FilterChip(
                selected = state.returnStatus == status,
                onClick = { state.returnStatus = status },
                label = { Text(returnHousekeepingLabel(status)) },
                enabled = !state.writing,
                modifier = Modifier.testTag("block-return-${status.name}"),
            )
        }
    }
    state.message?.let { FormMessage(it) }
    if (state.retryOffered) {
        OutlinedButton(onClick = state::retry, modifier = Modifier.testTag("block-form-retry")) {
            Text("Tentar de novo")
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun TextInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    tag: String,
    enabled: Boolean,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

@Composable
private fun FieldError(
    state: OutOfOrderFormState,
    field: String,
) {
    state.fieldErrors[field]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error-$field"))
    }
}

@Composable
private fun FormMessage(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("block-form-message"))
}

private fun returnHousekeepingLabel(status: ReturnHousekeeping): String =
    when (status) {
        ReturnHousekeeping.DIRTY -> RoomDisplayStatus.DIRTY.label
        ReturnHousekeeping.CLEAN -> RoomDisplayStatus.CLEAN.label
        ReturnHousekeeping.INSPECTED -> RoomDisplayStatus.INSPECTED.label
    }
