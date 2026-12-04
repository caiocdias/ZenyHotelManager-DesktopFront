package com.zeny.desktop.app.housekeeping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.checklists.ChecklistAnswersForm
import com.zeny.desktop.core.facade.FoundOccupancy
import com.zeny.desktop.core.facade.RefusalReason

private val GUESTS_WIDTH = 160.dp

/**
 * As ações do detalhe da tarefa: os botões do status (desligados com a escrita em voo), a escolha do motivo da recusa,
 * o formulário da conclusão (checklist e ocupação encontrada) e a inspeção aberta nesta sessão (checklist, "Aprovar",
 * "Reprovar" com os itens) ou o aviso da inspeção aberta em outra sessão.
 */
@Composable
fun HousekeepingExecutionPanel(state: HousekeepingExecutionState) {
    Column(Modifier.testTag("hk-task-actions"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("hk-task-action-error"))
        }
        state.notice?.let { Text(it, modifier = Modifier.testTag("hk-task-action-notice")) }
        state.permissionNotice?.let { Text(it, modifier = Modifier.testTag("hk-task-permission-notice")) }
        if (state.completion == null && state.inspection == null && !state.refusing) ActionButtons(state)
        if (state.refusing) RefuseChoice(state)
        state.completion?.let { CompletionPanel(state, it) }
        if (state.inspectionElsewhere) {
            Text(HousekeepingText.INSPECTION_ELSEWHERE, modifier = Modifier.testTag("hk-inspection-elsewhere"))
        }
        state.inspection?.let { InspectionPanel(state, it) }
    }
}

@Composable
private fun ActionButtons(state: HousekeepingExecutionState) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (action in state.actions) {
            val (label, tag, onClick) = buttonOf(state, action)
            Button(onClick = onClick, enabled = !state.busy, modifier = Modifier.testTag(tag)) { Text(label) }
        }
    }
}

private fun buttonOf(
    state: HousekeepingExecutionState,
    action: ExecutionAction,
): Triple<String, String, () -> Unit> =
    when (action) {
        ExecutionAction.START -> {
            Triple(HousekeepingText.START, "hk-task-start", state::start)
        }

        ExecutionAction.PAUSE -> {
            Triple(HousekeepingText.PAUSE, "hk-task-pause", state::pause)
        }

        ExecutionAction.RESUME -> {
            Triple(HousekeepingText.RESUME, "hk-task-resume", state::resume)
        }

        ExecutionAction.REFUSE -> {
            Triple(HousekeepingText.REFUSE, "hk-task-refuse", state::openRefuse)
        }

        ExecutionAction.RETRY -> {
            Triple(HousekeepingText.RETRY_TASK, "hk-task-retry", state::retry)
        }

        ExecutionAction.COMPLETE -> {
            Triple(HousekeepingText.COMPLETE, "hk-task-complete", state::beginComplete)
        }

        ExecutionAction.START_INSPECTION -> {
            Triple(HousekeepingText.START_INSPECTION, "hk-inspection-start", state::startInspection)
        }
    }

@Composable
private fun RefuseChoice(state: HousekeepingExecutionState) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { state.refuse(RefusalReason.DO_NOT_DISTURB) },
            enabled = !state.busy,
            modifier = Modifier.testTag("hk-task-refuse-dnd"),
        ) { Text(HousekeepingText.refusal(RefusalReason.DO_NOT_DISTURB.name)) }
        Button(
            onClick = { state.refuse(RefusalReason.GUEST_REFUSED) },
            enabled = !state.busy,
            modifier = Modifier.testTag("hk-task-refuse-guest"),
        ) { Text(HousekeepingText.refusal(RefusalReason.GUEST_REFUSED.name)) }
        OutlinedButton(onClick = state::cancelRefuse, modifier = Modifier.testTag("hk-task-refuse-cancel")) {
            Text(HousekeepingText.CANCEL)
        }
    }
}

@Composable
private fun CompletionPanel(
    state: HousekeepingExecutionState,
    form: CompletionForm,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        form.checklist?.let {
            Column(Modifier.testTag("hk-task-checklist")) { ChecklistAnswersForm(it, readOnly = state.busy) }
        }
        if (form.roomTask) OccupancyFields(state, form)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = state::submitComplete,
                enabled = !state.busy,
                modifier = Modifier.testTag("hk-task-complete-submit"),
            ) { Text(HousekeepingText.COMPLETE) }
            OutlinedButton(
                onClick = state::cancelComplete,
                enabled = !state.busy,
                modifier = Modifier.testTag("hk-task-complete-cancel"),
            ) { Text(HousekeepingText.CANCEL) }
        }
    }
}

@Composable
private fun OccupancyFields(
    state: HousekeepingExecutionState,
    form: CompletionForm,
) {
    Text(HousekeepingText.OCCUPANCY)
    Row(
        Modifier.testTag("hk-task-occupancy"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val options =
            listOf(
                null to HousekeepingText.NOT_INFORMED,
                FoundOccupancy.VACANT to HousekeepingText.VACANT,
                FoundOccupancy.OCCUPIED to HousekeepingText.OCCUPIED,
            )
        for ((value, label) in options) {
            FilterChip(
                selected = form.occupancy == value,
                onClick = { state.setOccupancy(value) },
                label = { Text(label) },
                modifier = Modifier.testTag("hk-task-occupancy-${value?.name?.lowercase() ?: "none"}"),
            )
        }
        if (form.occupancy == FoundOccupancy.OCCUPIED) {
            OutlinedTextField(
                value = form.guestCount,
                onValueChange = state::setGuestCount,
                label = { Text(HousekeepingText.GUESTS_FOUND) },
                singleLine = true,
                modifier = Modifier.width(GUESTS_WIDTH).testTag("hk-task-guest-count"),
            )
        }
    }
    form.occupancyError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("hk-task-occupancy-error"))
    }
}

@Composable
private fun InspectionPanel(
    state: HousekeepingExecutionState,
    form: InspectionForm,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(HousekeepingText.INSPECTION, style = MaterialTheme.typography.titleSmall)
        form.checklist?.let {
            Column(Modifier.testTag("hk-inspection-checklist")) {
                ChecklistAnswersForm(it, readOnly = state.busy || form.rejecting)
            }
        }
        if (form.rejecting) {
            Text(HousekeepingText.REJECTED_ITEMS)
            for ((key, label) in form.items) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = key in form.rejected,
                        onCheckedChange = { state.toggleRejected(key) },
                        modifier = Modifier.testTag("hk-inspection-reject-item-$key"),
                    )
                    Text(label)
                }
            }
            form.rejectError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("hk-inspection-error"))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = state::confirmReject,
                    enabled = !state.busy,
                    modifier = Modifier.testTag("hk-inspection-reject-confirm"),
                ) { Text(HousekeepingText.CONFIRM_REJECT) }
                OutlinedButton(onClick = state::cancelReject, enabled = !state.busy) { Text(HousekeepingText.CANCEL) }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = state::approve,
                    enabled = !state.busy,
                    modifier = Modifier.testTag("hk-inspection-approve"),
                ) { Text(HousekeepingText.APPROVE) }
                Button(
                    onClick = state::beginReject,
                    enabled = !state.busy,
                    modifier = Modifier.testTag("hk-inspection-reject"),
                ) { Text(HousekeepingText.REJECT) }
            }
        }
    }
}
