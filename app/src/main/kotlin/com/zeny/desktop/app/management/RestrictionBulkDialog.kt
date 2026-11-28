package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.RestrictionField

private const val TAG = "restriction-bulk"
private val DIALOG_WIDTH = 640.dp
private val BOOLEAN_FIELDS =
    setOf(RestrictionField.CLOSED, RestrictionField.CLOSED_TO_ARRIVAL, RestrictionField.CLOSED_TO_DEPARTURE)

/**
 * O diálogo das restrições em massa: a seleção (tipos de UH ou "Geral do plano", período ou temporada, dias) e, por
 * campo, "Manter", "Definir" (com o valor) ou "Retirar". "Fechar" chama [onClose].
 */
@Composable
internal fun RestrictionBulkDialog(
    state: RestrictionBulkState,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.busy) onClose() },
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("$TAG-dialog"),
        title = { Text(RestrictionText.TITLE) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RateSelectionFields(state.selection, state.selectionErrors, !state.busy, TAG, generalOption = true)
                RestrictionField.entries.forEach { FieldRow(state, it) }
                state.message?.let { Text(it, modifier = Modifier.testTag("$TAG-message")) }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onClose, enabled = !state.busy, modifier = Modifier.testTag("$TAG-close")) {
                    Text(RestrictionText.CLOSE)
                }
                Button(onClick = state::submit, enabled = !state.busy, modifier = Modifier.testTag("$TAG-submit")) {
                    Text(RestrictionText.SAVE)
                }
            }
        },
    )
}

@Composable
private fun FieldRow(
    state: RestrictionBulkState,
    field: RestrictionField,
) {
    val enabled = !state.busy
    Text(RestrictionText.fieldLabel(field), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldMode.entries.forEach { mode ->
            FilterChip(
                selected = state.modeOf(field) == mode,
                onClick = { state.setMode(field, mode) },
                label = { Text(modeLabel(mode)) },
                enabled = enabled,
                modifier = Modifier.testTag("$TAG-mode-${field.name}-${mode.name}"),
            )
        }
    }
    if (state.modeOf(field) == FieldMode.SET) {
        if (field in BOOLEAN_FIELDS) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(true to RestrictionText.YES, false to RestrictionText.NO).forEach { (value, label) ->
                    FilterChip(
                        selected = state.flagOf(field) == value,
                        onClick = { state.setFlag(field, value) },
                        label = { Text(label) },
                        enabled = enabled,
                        modifier = Modifier.testTag("$TAG-flag-${field.name}-$value"),
                    )
                }
            }
        } else {
            RegistryField(
                TAG,
                field.name,
                RestrictionText.fieldLabel(field),
                state.textOf(field),
                state.fieldErrors[field.name],
                enabled,
            ) { state.setText(field, it) }
        }
    }
}

private fun modeLabel(mode: FieldMode): String =
    when (mode) {
        FieldMode.KEEP -> RestrictionText.KEEP
        FieldMode.SET -> RestrictionText.SET
        FieldMode.CLEAR -> RestrictionText.CLEAR
    }
