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
import com.zeny.desktop.design.feedback.ConfirmDialog

private const val TAG = "derivation"
private val DIALOG_WIDTH = 560.dp

/**
 * O diálogo da derivação do plano em edição: tipo, plano base, valor e, no valor fixo, por pessoa ou por UH; "Retirar"
 * pede confirmação. A aprovação de superior, se o servidor pedir, vem do `ApprovalCoordinator` por cima. Com o `412`,
 * só "Recarregar". "Fechar" chama [onClose].
 */
@Composable
internal fun RatePlanDerivationDialog(
    state: RatePlanDerivationState,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.busy) onClose() },
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("$TAG-dialog"),
        title = { Text("${RateRegistryText.DERIVATION}: ${state.version.value.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DerivationForm(state)
                state.message?.let { Text(it, modifier = Modifier.testTag("$TAG-message")) }
            }
        },
        confirmButton = { DerivationActions(state, onClose) },
    )
    if (state.removeAsked) {
        ConfirmDialog(
            title = RateRegistryText.DERIVATION_REMOVE,
            message = RateRegistryText.DERIVATION_REMOVE_QUESTION,
            confirmLabel = RateRegistryText.DERIVATION_REMOVE_CONFIRM,
            onConfirm = state::confirmRemove,
            onDismiss = state::cancelRemove,
        )
    }
}

@Composable
private fun DerivationForm(state: RatePlanDerivationState) {
    val enabled = state.canManage && !state.busy && !state.staleOffered
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DerivationType.entries.forEach { type ->
            FilterChip(
                selected = state.type == type,
                onClick = { state.type = type },
                label = {
                    Text(
                        if (type == DerivationType.PERCENT) {
                            RateRegistryText.DERIVATION_TYPE_PERCENT
                        } else {
                            RateRegistryText.DERIVATION_TYPE_AMOUNT
                        },
                    )
                },
                enabled = enabled,
                modifier = Modifier.testTag("$TAG-type-${type.name}"),
            )
        }
    }
    DerivationBase(state, enabled)
    RegistryField(
        TAG,
        "value",
        if (state.type == DerivationType.PERCENT) {
            RateRegistryText.DERIVATION_PERCENT
        } else {
            RateRegistryText.DERIVATION_AMOUNT
        },
        state.valueText,
        state.fieldErrors["value"],
        enabled,
    ) { state.valueText = it }
    if (state.type == DerivationType.AMOUNT) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(true to RateRegistryText.DERIVATION_PER_PERSON, false to RateRegistryText.DERIVATION_PER_ROOM)
                .forEach { (perPerson, label) ->
                    FilterChip(
                        selected = state.perPerson == perPerson,
                        onClick = { state.perPerson = perPerson },
                        label = { Text(label) },
                        enabled = enabled,
                        modifier = Modifier.testTag("$TAG-per-$perPerson"),
                    )
                }
        }
    }
}

@Composable
private fun DerivationBase(
    state: RatePlanDerivationState,
    enabled: Boolean,
) {
    Text(RateRegistryText.DERIVATION_BASE, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.baseChoices.forEach { plan ->
            FilterChip(
                selected = state.baseId == plan.id.toString(),
                onClick = { state.baseId = plan.id.toString() },
                label = { Text("${plan.code} · ${plan.name}") },
                enabled = enabled,
                modifier = Modifier.testTag("$TAG-base-${plan.id}"),
            )
        }
    }
    state.fieldErrors["basePlanId"]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error-basePlanId"))
    }
}

@Composable
private fun DerivationActions(
    state: RatePlanDerivationState,
    onClose: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = onClose,
            enabled = !state.busy,
            modifier = Modifier.testTag("$TAG-close"),
        ) { Text(RateRegistryText.DERIVATION_CLOSE) }
        if (state.staleOffered) {
            Button(onClick = state::reload, enabled = !state.busy, modifier = Modifier.testTag("$TAG-reload")) {
                Text(RateRegistryText.DERIVATION_RELOAD)
            }
        } else if (state.canManage) {
            if (state.hasDerivation) {
                OutlinedButton(
                    onClick = state::askRemove,
                    enabled = !state.busy,
                    modifier = Modifier.testTag("$TAG-remove"),
                ) { Text(RateRegistryText.DERIVATION_REMOVE) }
            }
            Button(onClick = state::submit, enabled = !state.busy, modifier = Modifier.testTag("$TAG-submit")) {
                Text(RateRegistryText.DERIVATION_SAVE)
            }
        }
    }
}
