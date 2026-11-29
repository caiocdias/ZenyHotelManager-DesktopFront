package com.zeny.desktop.app.maintenance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.guests.GuestAttachmentViewerDialog
import com.zeny.desktop.app.housekeeping.Choices
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.WorkOrderCategory
import com.zeny.desktop.core.facade.WorkOrderPriority
import com.zeny.desktop.design.input.MoneyField

/** O formulário de edição da ordem, no painel do detalhe: os campos com o lido, "Salvar" e "Cancelar". */
@Composable
internal fun EditForm(
    state: WorkOrderDetailState,
    form: WorkOrderEditFormState,
) {
    val enabled = !state.writing
    Column(Modifier.testTag("mt-edit"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(MaintenanceText.EDIT_TITLE, style = MaterialTheme.typography.titleSmall)
        EditChoices(state, form, enabled)
        GuardedField(
            form.description,
            { form.description = it },
            MaintenanceText.DESCRIPTION,
            "mt-edit-description",
            form.fieldErrors[DESCRIPTION_FIELD],
            enabled,
        )
        GuardedField(
            form.thirdPartyName,
            { form.thirdPartyName = it },
            MaintenanceText.THIRD_PARTY,
            "mt-edit-third-party",
            form.fieldErrors[THIRD_PARTY_FIELD],
            enabled,
        )
        EditDue(form, enabled)
        EditCosts(form, enabled)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = form::cancel, enabled = enabled, modifier = Modifier.testTag("mt-edit-cancel")) {
                Text(MaintenanceText.CANCEL)
            }
            Button(onClick = form::submit, enabled = form.canSubmit, modifier = Modifier.testTag("mt-edit-save")) {
                Text(MaintenanceText.SAVE)
            }
        }
    }
}

@Composable
private fun EditChoices(
    state: WorkOrderDetailState,
    form: WorkOrderEditFormState,
    enabled: Boolean,
) {
    EditLocation(state, form, enabled)
    ChipRow(
        MaintenanceText.CATEGORY,
        "mt-edit-category",
        WorkOrderCategory.entries,
        form.category,
        { MaintenanceText.category(it.name) },
        { if (it != null) form.category = it },
        allLabel = null,
    )
    ChipRow(
        MaintenanceText.PRIORITY,
        "mt-edit-priority",
        WorkOrderPriority.entries,
        form.priority,
        { MaintenanceText.priority(it.name) },
        { if (it != null) form.priority = it },
        allLabel = null,
    )
    val employees = state.labels.employeeOptions
    if (employees.isNotEmpty()) {
        ChipRow(
            MaintenanceText.ASSIGNEE,
            "mt-edit-assignee",
            employees.map { it.id },
            form.assigneeId,
            { id -> employees.first { it.id == id }.label },
            form::chooseAssignee,
            allLabel = MaintenanceText.NO_ASSIGNEE,
        )
    }
}

@Composable
private fun EditLocation(
    state: WorkOrderDetailState,
    form: WorkOrderEditFormState,
    enabled: Boolean,
) {
    run {
        if (state.labels.roomOptions.isNotEmpty()) {
            Choices(
                MaintenanceText.ROOM,
                "mt-edit-room",
                state.labels.roomOptions,
                form.roomId,
                enabled,
                form::chooseRoom,
            )
        }
        if (state.labels.areaOptions.isNotEmpty()) {
            Choices(
                MaintenanceText.AREA,
                "mt-edit-area",
                state.labels.areaOptions,
                form.areaId,
                enabled,
                form::chooseArea,
            )
        }
    }
}

@Composable
private fun EditDue(
    form: WorkOrderEditFormState,
    enabled: Boolean,
) {
    val suffix = if (form.dueEditable) "" else " ${MaintenanceText.UTC}"
    if (!form.dueEditable) Text(MaintenanceText.NO_ZONE_FIELD, Modifier.testTag("mt-edit-due-no-zone"))
    OutlinedTextField(
        value = form.dueDate,
        onValueChange = { form.dueDate = it },
        label = { Text(MaintenanceText.DUE_DATE + suffix) },
        enabled = enabled && form.dueEditable,
        modifier = Modifier.fillMaxWidth().testTag("mt-edit-due-date"),
    )
    OutlinedTextField(
        value = form.dueTime,
        onValueChange = { form.dueTime = it },
        label = { Text(MaintenanceText.DUE_TIME + suffix) },
        isError = form.fieldErrors[DUE_FIELD] != null,
        supportingText = { form.fieldErrors[DUE_FIELD]?.let { Text(it, Modifier.testTag("mt-edit-due-error")) } },
        enabled = enabled && form.dueEditable,
        modifier = Modifier.fillMaxWidth().testTag("mt-edit-due-time"),
    )
}

@Composable
private fun EditCosts(
    form: WorkOrderEditFormState,
    enabled: Boolean,
) {
    MoneyField(
        form.laborCost,
        { form.laborCost = it },
        MaintenanceText.LABOR_COST,
        form.costError(CostField.LABOR),
        Modifier.fillMaxWidth().testTag("mt-edit-cost-labor"),
        enabled,
    )
    MoneyField(
        form.partsCost,
        { form.partsCost = it },
        MaintenanceText.PARTS_COST,
        form.costError(CostField.PARTS),
        Modifier.fillMaxWidth().testTag("mt-edit-cost-parts"),
        enabled,
    )
    MoneyField(
        form.thirdPartyCost,
        { form.thirdPartyCost = it },
        MaintenanceText.THIRD_PARTY_COST,
        form.costError(CostField.THIRD_PARTY),
        Modifier.fillMaxWidth().testTag("mt-edit-cost-third"),
        enabled,
    )
}

/** "Bloquear UH": o tipo, o período e a confirmação com a UH e o período; a aprovação abre o diálogo da casca. */
@Composable
internal fun BlockForm(
    state: WorkOrderDetailState,
    block: WorkOrderBlockState,
) {
    val enabled = !state.writing
    Column(Modifier.testTag("mt-block"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(MaintenanceText.BLOCK_ROOM, style = MaterialTheme.typography.titleSmall)
        ChipRow(
            MaintenanceText.BLOCK_KIND,
            "mt-block-kind",
            BlockKind.entries,
            block.kind,
            { MaintenanceText.blockKind(it.name) },
            { if (it != null) block.kind = it },
            allLabel = null,
        )
        OutlinedTextField(
            value = block.startsOn,
            onValueChange = { block.startsOn = it },
            label = { Text(MaintenanceText.BLOCK_STARTS) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().testTag("mt-block-starts"),
        )
        OutlinedTextField(
            value = block.endsOn,
            onValueChange = { block.endsOn = it },
            label = { Text(MaintenanceText.BLOCK_ENDS) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().testTag("mt-block-ends"),
        )
        block.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("mt-block-error"))
        }
        Text(block.summary, Modifier.testTag("mt-block-summary"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = block::cancel, enabled = enabled, modifier = Modifier.testTag("mt-block-cancel")) {
                Text(MaintenanceText.CANCEL)
            }
            Button(onClick = block::confirm, enabled = enabled, modifier = Modifier.testTag("mt-block-confirm")) {
                Text(MaintenanceText.CONFIRM)
            }
        }
    }
}

/** Os anexos da ordem: cada um com "Abrir" e (quem gere) "Retirar", "Anexar arquivo" e "Tentar de novo". */
@Composable
internal fun AttachmentsSection(attachments: WorkOrderAttachmentsState) {
    Text(MaintenanceText.ATTACHMENTS, style = MaterialTheme.typography.titleSmall)
    Column(Modifier.testTag("mt-attachments"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (attachments.items.isEmpty()) Text(MaintenanceText.NO_ATTACHMENTS)
        attachments.items.forEach { AttachmentRow(it, attachments) }
        attachments.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("mt-attachments-error"))
        }
        if (attachments.canAttach || attachments.choosing) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = attachments::upload,
                    enabled = attachments.canAttach,
                    modifier = Modifier.testTag("mt-attach"),
                ) { Text(if (attachments.choosing) MaintenanceText.ATTACHING else MaintenanceText.ATTACH) }
                if (attachments.canRetry) {
                    OutlinedButton(onClick = attachments::retry, modifier = Modifier.testTag("mt-attach-retry")) {
                        Text(MaintenanceText.RETRY)
                    }
                }
            }
        }
    }
    if (attachments.pendingRemoval != null) RemoveDialog(attachments)
    attachments.viewer?.let { GuestAttachmentViewerDialog(it, attachments::closeViewer) }
}

@Composable
private fun AttachmentRow(
    item: AttachmentLine,
    attachments: WorkOrderAttachmentsState,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(item.label, Modifier.weight(1f).testTag("mt-attachment-${item.id}"))
        if (attachments.canOpen || attachments.opening == item.id) {
            val label = if (attachments.opening == item.id) MaintenanceText.OPENING else MaintenanceText.OPEN_ATTACHMENT
            OutlinedButton(
                onClick = { attachments.openAttachment(item.id) },
                enabled = attachments.canOpen,
                modifier = Modifier.testTag("mt-attachment-open-${item.id}"),
            ) { Text(label) }
        }
        if (attachments.canRemove) {
            OutlinedButton(
                onClick = { attachments.remove(item.id) },
                modifier = Modifier.testTag("mt-attachment-remove-${item.id}"),
            ) { Text(MaintenanceText.REMOVE) }
        }
    }
}

@Composable
private fun RemoveDialog(attachments: WorkOrderAttachmentsState) {
    AlertDialog(
        onDismissRequest = attachments::cancelRemoval,
        title = { Text(MaintenanceText.REMOVE) },
        text = { Text(MaintenanceText.REMOVE_CONFIRM) },
        confirmButton = {
            Button(onClick = attachments::confirmRemoval, modifier = Modifier.testTag("mt-attachment-remove-confirm")) {
                Text(MaintenanceText.REMOVE)
            }
        },
        dismissButton = {
            TextButton(
                onClick = attachments::cancelRemoval,
                modifier = Modifier.testTag("mt-attachment-remove-cancel"),
            ) {
                Text(MaintenanceText.CANCEL)
            }
        },
    )
}
