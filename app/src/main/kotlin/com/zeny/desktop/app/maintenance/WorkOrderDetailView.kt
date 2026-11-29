package com.zeny.desktop.app.maintenance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.input.MoneyField

/**
 * A ordem aberta: os dados, os textos livres, a recusa da última escrita, as ações da situação (só para quem gere), o
 * painel da ação escolhida e as observações com o campo de nova observação (só para quem pode).
 */
@Composable
fun WorkOrderDetailPane(
    state: WorkOrderDetailState,
    onClose: () -> Unit,
) {
    OutlinedButton(onClick = onClose, enabled = !state.writing, modifier = Modifier.testTag("mt-detail-close")) {
        Text(MaintenanceText.CLOSE)
    }
    val view = state.view
    when {
        view != null -> {
            Column(
                Modifier.semantics(mergeDescendants = true) {}.testTag("mt-detail"),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(view.number, style = MaterialTheme.typography.titleMedium)
                view.lines.forEach { Text(it) }
                Text("${MaintenanceText.DESCRIPTION}: ${view.description}")
                view.freeTexts.forEach { Text(it) }
            }
        }

        state.error == null -> {
            LoadingState()
        }
    }
    state.error?.let { error ->
        Text(error.userMessage, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("mt-detail-error"))
        OutlinedButton(onClick = state::reload, modifier = Modifier.testTag("mt-detail-retry")) {
            Text(MaintenanceText.RETRY)
        }
    }
    state.notice?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("mt-notice"))
    }
    if (state.actions.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.actions.forEach { action ->
                OutlinedButton(
                    onClick = { state.perform(action) },
                    modifier = Modifier.testTag("mt-action-${action.name}"),
                ) { Text(action.label) }
            }
        }
    }
    ActionPanel(state)
    ManagementSection(state)
    AttachmentsSection(state.attachments)
    NotesSection(state, view)
}

@Composable
private fun ActionPanel(state: WorkOrderDetailState) {
    val action = state.panel ?: return
    val enabled = !state.writing
    Column(Modifier.testTag("mt-panel"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (action) {
            WorkOrderAction.HOLD -> {
                GuardedField(
                    state.holdReason,
                    { state.holdReason = it },
                    MaintenanceText.HOLD_REASON,
                    "mt-hold-reason",
                    state.reasonError,
                    enabled,
                )
            }

            WorkOrderAction.CANCEL -> {
                GuardedField(
                    state.cancelReason,
                    { state.cancelReason = it },
                    MaintenanceText.CANCEL_REASON,
                    "mt-cancel-reason",
                    state.reasonError,
                    enabled,
                )
            }

            WorkOrderAction.COMPLETE -> {
                CompletionFields(state, enabled)
            }

            else -> {
                Unit
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = state::dismissPanel,
                enabled = enabled,
                modifier = Modifier.testTag("mt-panel-cancel"),
            ) { Text(MaintenanceText.CANCEL) }
            Button(onClick = state::confirm, enabled = enabled, modifier = Modifier.testTag("mt-confirm")) {
                Text(MaintenanceText.CONFIRM)
            }
        }
    }
}

@Composable
private fun CompletionFields(
    state: WorkOrderDetailState,
    enabled: Boolean,
) {
    GuardedField(
        state.completionNotes,
        { state.completionNotes = it },
        MaintenanceText.COMPLETION_NOTES,
        "mt-complete-notes",
        state.notesError,
        enabled,
    )
    MoneyField(
        state.laborCost,
        { state.laborCost = it },
        MaintenanceText.LABOR_COST,
        state.costError(CostField.LABOR),
        Modifier.fillMaxWidth().testTag("mt-cost-labor"),
        enabled,
    )
    MoneyField(
        state.partsCost,
        { state.partsCost = it },
        MaintenanceText.PARTS_COST,
        state.costError(CostField.PARTS),
        Modifier.fillMaxWidth().testTag("mt-cost-parts"),
        enabled,
    )
    MoneyField(
        state.thirdPartyCost,
        { state.thirdPartyCost = it },
        MaintenanceText.THIRD_PARTY_COST,
        state.costError(CostField.THIRD_PARTY),
        Modifier.fillMaxWidth().testTag("mt-cost-third"),
        enabled,
    )
}

@Composable
private fun NotesSection(
    state: WorkOrderDetailState,
    view: WorkOrderDetailView?,
) {
    Text(MaintenanceText.NOTES, style = MaterialTheme.typography.titleSmall)
    view?.notes?.forEachIndexed { index, note ->
        Column(Modifier.semantics(mergeDescendants = true) {}.testTag("mt-note-$index")) {
            Text("${note.author} · ${note.at}", style = MaterialTheme.typography.labelSmall)
            Text(note.text)
        }
    }
    if (state.canNote) {
        GuardedField(
            state.noteText,
            { state.noteText = it },
            MaintenanceText.NOTE,
            "mt-note-text",
            state.noteError,
            !state.writing,
        )
        Button(onClick = state::addNote, modifier = Modifier.testTag("mt-note-add")) {
            Text(MaintenanceText.ADD_NOTE)
        }
    }
}

/** "Editar" e "Bloquear UH" (só para quem gere, quando a ordem aceita) e o formulário aberto de cada um. */
@Composable
private fun ManagementSection(state: WorkOrderDetailState) {
    val edit = state.edit
    val block = state.block
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (edit != null && edit.offered && !edit.visible) {
            OutlinedButton(onClick = edit::open, modifier = Modifier.testTag("mt-edit-open")) {
                Text(MaintenanceText.EDIT)
            }
        }
        if (block != null && block.offered && !block.visible) {
            OutlinedButton(onClick = block::open, modifier = Modifier.testTag("mt-block-open")) {
                Text(MaintenanceText.BLOCK_ROOM)
            }
        }
    }
    if (edit != null && edit.visible) EditForm(state, edit)
    if (block != null && block.visible) BlockForm(state, block)
}
