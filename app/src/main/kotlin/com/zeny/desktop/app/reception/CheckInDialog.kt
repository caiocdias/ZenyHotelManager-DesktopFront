package com.zeny.desktop.app.reception

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.StatusChip

private val DIALOG_WIDTH = 560.dp
private val DIALOG_MAX_BODY = 480.dp

/**
 * Diálogo do check-in: UH (com sugestões, se a permissão deixa), early check-in, hóspede principal e a confirmação.
 * Fica aberto até "Fechar", mesmo que o detalhe da reserva mude de situação por baixo. Nenhum id nem código cru.
 */
@Composable
fun CheckInDialog(
    state: CheckInState,
    profileOpener: GuestProfileOpener? = null,
    onClose: () -> Unit,
    onOpenCard: (() -> Unit)? = null,
) {
    LaunchedEffect(state) { state.start() }
    val done = state.done
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("check-in-dialog"),
        title = { Text("Check-in") },
        text = {
            Column(
                Modifier.heightIn(max = DIALOG_MAX_BODY).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (done != null) Done(state, done, onOpenCard) else Form(state, profileOpener)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onClose,
                    enabled = !state.busy && !state.allocation.busy && !state.picker.creating,
                    modifier = Modifier.testTag("check-in-close"),
                ) { Text("Fechar") }
                if (done == null) {
                    Button(
                        onClick = state::confirm,
                        enabled = state.canConfirm,
                        modifier = Modifier.testTag("check-in-confirm"),
                    ) { Text("Fazer check-in") }
                }
            }
        },
    )
    GuestProfileLayer(state.picker, profileOpener)
}

@Composable
private fun Done(
    state: CheckInState,
    done: CheckInDone,
    onOpenCard: (() -> Unit)?,
) {
    Text("Check-in feito na UH ${done.roomNumber}.", modifier = Modifier.testTag("check-in-done"))
    done.alerts.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
    state.depositNote?.let { Text(it, modifier = Modifier.testTag("check-in-deposit-note")) }
    state.followUp?.let { StayDepositFollowUp(it) }
    if (onOpenCard != null) {
        Button(onClick = onOpenCard, modifier = Modifier.testTag("check-in-open-card")) {
            Text("Abrir ficha de registro")
        }
    }
}

@Composable
private fun Form(
    state: CheckInState,
    profileOpener: GuestProfileOpener?,
) {
    RoomSection(state.allocation, state.busy)
    EarlySection(state)
    GuestSection(state, profileOpener)
    state.deposit?.let { StayDepositSection(it, state.busy) }
    state.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("check-in-error"))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun RoomSection(
    allocation: RoomAllocationState,
    checkInBusy: Boolean,
) {
    val locked = allocation.busy || checkInBusy
    SectionTitle("UH")
    Text(allocation.currentRoomNumber?.let { "UH atual: $it" } ?: "Sem UH")
    if (!allocation.canManage) return
    allocation.options.forEachIndexed { index, option ->
        Row(
            Modifier.fillMaxWidth().testTag("room-option-$index"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(option.number)
                option.floor?.let { Text("Andar $it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                StatusChip(option.readiness)
                if (option.outOfService) Text("Fora de serviço", color = MaterialTheme.colorScheme.error)
                if (option.matchesFloorPreference) Text("Andar preferido")
            }
            OutlinedButton(
                onClick = { allocation.assign(option.roomId) },
                enabled = !locked && !option.current,
                modifier = Modifier.testTag("assign-$index"),
            ) { Text("Alocar") }
        }
    }
    allocation.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("allocation-error"))
    }
    val hasRoom = allocation.currentRoomId != null
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = allocation::unassign,
            enabled = hasRoom && !locked,
            modifier = Modifier.testTag("unassign"),
        ) { Text("Soltar UH") }
        LabeledCheckbox("Não mover", allocation.doNotMove, hasRoom && !locked, "do-not-move") {
            allocation.toggleDoNotMove()
        }
    }
}

@Composable
private fun EarlySection(state: CheckInState) {
    SectionTitle("Early check-in")
    val text = state.earlyText
    if (text == null) {
        Text("Sem early check-in agora.")
    } else {
        Text(text)
        LabeledCheckbox("Cobrar early check-in", state.chargeEarly, !state.busy, "charge-early") {
            state.chargeEarly = it
        }
    }
}

@Composable
private fun GuestSection(
    state: CheckInState,
    profileOpener: GuestProfileOpener?,
) {
    SectionTitle("Hóspede principal")
    var picking by remember { mutableStateOf(false) }
    val primary = state.primary
    // Só a escolha do recepcionista fecha o painel; o titular que chega depois não o fecha.
    LaunchedEffect(state.pickCount) { if (state.pickCount > 0) picking = false }
    if (primary == null) {
        Text("Escolha o hóspede")
    } else {
        Text(primary.summary.name)
        primary.summary.document?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        RestrictionNotice(primary.restriction, "guest-picked-restricted")
    }
    OutlinedButton(
        onClick = { picking = !picking },
        enabled = !state.busy,
        modifier = Modifier.testTag("swap-guest"),
    ) { Text("Trocar hóspede") }
    if (picking && !state.busy) GuestPickerPanel(state.picker, profileOpener)
}

@Composable
private fun LabeledCheckbox(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange, enabled = enabled, modifier = Modifier.testTag(tag))
        Text(label)
    }
}
