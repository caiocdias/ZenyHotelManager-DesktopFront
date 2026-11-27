package com.zeny.desktop.app.housekeeping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.input.MoneyField

/** "Revisar": o valor final, o código de lançamento (só os que cobram), "Retirar o vínculo" e "Revisar". */
@Composable
internal fun ReviewPanel(state: DamageReportsState) {
    val form = state.review
    val enabled = !state.writing
    Text(DamageAction.REVIEW.label, style = MaterialTheme.typography.titleSmall)
    MoneyField(
        value = form.amount,
        onValueChange = { form.amount = it },
        label = OccurrenceText.FINAL_AMOUNT,
        modifier = Modifier.fillMaxWidth().testTag("dm-review-amount"),
        enabled = enabled,
    )
    if (form.loading) LoadingState()
    if (form.codes.isNotEmpty()) {
        Choices(OccurrenceText.TRANSACTION_CODE, "dm-review-code", form.codes, form.codeId, enabled, form::chooseCode)
    }
    form.codesError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (form.canUnlink) {
        Row(
            Modifier
                .toggleable(form.unlink, enabled = enabled, role = Role.Checkbox) { form.unlink = it }
                .testTag("dm-review-unlink"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = form.unlink, onCheckedChange = null, enabled = enabled)
            Text(OccurrenceText.UNLINK)
        }
    }
    form.fieldError?.let { FieldError(it) }
    PanelButtons(state, "dm-review-submit", DamageAction.REVIEW.label)
}

/**
 * "Cobrar": a conta entre as abertas da reserva e, com ela escolhida, a confirmação com o aviso; sem o código ou o
 * valor final conhecidos, "Atualize antes de cobrar." e "Confirmar" desligado.
 */
@Composable
internal fun ChargePanel(state: DamageReportsState) {
    val form = state.charge
    Text(DamageAction.CHARGE.label, style = MaterialTheme.typography.titleSmall)
    if (form.loading) LoadingState()
    if (form.folios.isNotEmpty()) {
        Choices(OccurrenceText.FOLIO, "dm-charge-folio", form.folios, form.folioId, !state.writing, form::chooseFolio)
    }
    form.error?.let { FieldError(it) }
    form.summary.forEach { Text(it) }
    form.hint?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("dm-charge-hint"))
    }
    PanelButtons(state, "dm-charge-confirm", OccurrenceText.CONFIRM)
}

/** "Dispensar": o motivo, os avisos do texto livre e "Dispensar". */
@Composable
internal fun WaivePanel(state: DamageReportsState) {
    val form = state.waive
    Text(DamageAction.WAIVE.label, style = MaterialTheme.typography.titleSmall)
    OutlinedTextField(
        value = form.reason,
        onValueChange = { form.reason = it },
        label = { Text(OccurrenceText.REASON) },
        enabled = !state.writing,
        modifier = Modifier.fillMaxWidth().testTag("dm-waive-reason"),
    )
    form.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    form.fieldError?.let { FieldError(it) }
    PanelButtons(state, "dm-waive-submit", DamageAction.WAIVE.label)
}

/** "Cancelar" e o envio do painel, desligado em voo (uma escrita por clique). */
@Composable
private fun PanelButtons(
    state: DamageReportsState,
    submitTag: String,
    submitLabel: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = state::cancelAction,
            enabled = !state.writing,
            modifier = Modifier.testTag("dm-action-cancel"),
        ) { Text(HousekeepingText.CANCEL) }
        Button(onClick = state::confirm, enabled = state.canConfirm, modifier = Modifier.testTag(submitTag)) {
            Text(submitLabel)
        }
    }
}

@Composable
private fun FieldError(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("dm-field-error"))
}
