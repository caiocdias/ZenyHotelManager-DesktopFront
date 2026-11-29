package com.zeny.desktop.app.maintenance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.housekeeping.Choices
import com.zeny.desktop.core.facade.WorkOrderCategory
import com.zeny.desktop.core.facade.WorkOrderPriority

private val DIALOG_WIDTH = 560.dp
private val DIALOG_MAX_BODY = 480.dp

/**
 * "Nova OS": o local (UH ou área, só as listas que o perfil lê), a categoria, a prioridade, a origem, a descrição e o
 * prazo.
 */
@Composable
fun WorkOrderOpenDialog(form: WorkOrderOpenFormState) {
    if (!form.visible) return
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("mt-new-dialog"),
        title = { Text(MaintenanceText.NEW_ORDER) },
        text = {
            Column(
                Modifier.heightIn(max = DIALOG_MAX_BODY).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { Body(form) }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = form::cancel,
                    enabled = !form.sending,
                    modifier = Modifier.testTag("mt-new-cancel"),
                ) { Text(MaintenanceText.CANCEL) }
                Button(
                    onClick = form::submit,
                    enabled = form.canSubmit,
                    modifier = Modifier.testTag("mt-new-submit"),
                ) { Text(MaintenanceText.SUBMIT) }
            }
        },
    )
}

@Composable
private fun Body(form: WorkOrderOpenFormState) {
    val enabled = !form.sending
    if (form.roomOptions.isEmpty() && form.areaOptions.isEmpty()) {
        Text(MaintenanceText.NO_LOCATION_OPTIONS, Modifier.testTag("mt-new-no-location"))
    }
    if (form.roomOptions.isNotEmpty()) {
        Choices(MaintenanceText.ROOM, "mt-new-room", form.roomOptions, form.roomId, enabled, form::chooseRoom)
    }
    if (form.areaOptions.isNotEmpty()) {
        Choices(MaintenanceText.AREA, "mt-new-area", form.areaOptions, form.areaId, enabled, form::chooseArea)
    }
    KindChips(form)
    GuardedField(
        value = form.description,
        onValueChange = { form.description = it },
        label = MaintenanceText.DESCRIPTION,
        tag = "mt-new-description",
        error = form.fieldErrors[DESCRIPTION_FIELD],
        enabled = enabled,
    )
    DueFields(form, enabled)
    form.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("mt-new-error"))
    }
}

@Composable
private fun KindChips(form: WorkOrderOpenFormState) {
    ChipRow(
        MaintenanceText.CATEGORY,
        "mt-new-category",
        WorkOrderCategory.entries,
        form.category,
        { MaintenanceText.category(it.name) },
        { form.category = it },
        allLabel = null,
    )
    ChipRow(
        MaintenanceText.PRIORITY,
        "mt-new-priority",
        WorkOrderPriority.entries,
        form.priority,
        { MaintenanceText.priority(it.name) },
        { if (it != null) form.priority = it },
        allLabel = null,
    )
    ChipRow(
        MaintenanceText.ORIGIN,
        "mt-new-origin",
        form.origins,
        form.origin,
        { MaintenanceText.origin(it.name) },
        { if (it != null) form.origin = it },
        allLabel = null,
    )
}

@Composable
private fun DueFields(
    form: WorkOrderOpenFormState,
    enabled: Boolean,
) {
    OutlinedTextField(
        value = form.dueDate,
        onValueChange = { form.dueDate = it },
        label = { Text(MaintenanceText.DUE_DATE) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag("mt-new-due-date"),
    )
    OutlinedTextField(
        value = form.dueTime,
        onValueChange = { form.dueTime = it },
        label = { Text(MaintenanceText.DUE_TIME) },
        isError = form.fieldErrors[DUE_FIELD] != null,
        supportingText = { form.fieldErrors[DUE_FIELD]?.let { Text(it, Modifier.testTag("mt-new-due-error")) } },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag("mt-new-due-time"),
    )
}

/** Um campo de texto livre: sempre mostra o aviso de dado de hóspede (marca `<tag>-warning`) e a recusa, se houver. */
@Suppress("LongParameterList") // o valor, a ação, o rótulo, a marca, a recusa e se vale de cada campo
@Composable
internal fun GuardedField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    tag: String,
    error: String? = null,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = {
            Column {
                error?.let { Text(it, Modifier.testTag("$tag-error")) }
                Text(MaintenanceText.NO_GUEST_DATA, Modifier.testTag("$tag-warning"))
            }
        },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}
