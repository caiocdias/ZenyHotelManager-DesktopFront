package com.zeny.desktop.app.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.sdk.model.GuestAttachmentResponse

/**
 * A aba Anexos: cada anexo com a finalidade, o tamanho e quando foi vinculado, e "Abrir" (o visualizador em memória);
 * com as permissões, "Retirar" (com confirmação) e "Enviar arquivo" (a finalidade e o arquivo do disco), e "Tentar de
 * novo" depois de um envio que falhou.
 */
@Composable
internal fun GuestAttachmentsTab(attachments: GuestAttachmentsState) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("guest-attachments")) {
        when {
            attachments.loading && attachments.items.isEmpty() -> LoadingState()
            attachments.loadError != null -> ErrorText(attachments.loadError.orEmpty(), "guest-attachments-load-error")
            attachments.items.isEmpty() -> Text(GuestText.NO_ATTACHMENTS)
        }
        attachments.items.forEach { AttachmentRow(it, attachments) }
        attachments.notice?.let { Text(it, modifier = Modifier.testTag("guest-attachments-notice")) }
        attachments.error?.let { ErrorText(it, "guest-attachments-error") }
        attachments.manageHint?.let { Text(it, modifier = Modifier.testTag("guest-attachments-hint")) }
        if (attachments.canUpload || attachments.uploading) NewAttachment(attachments)
    }
    attachments.pendingRemoval?.let { RemoveDialog(attachments) }
    attachments.viewer?.let { GuestAttachmentViewerDialog(it, attachments::closeViewer) }
}

@Composable
private fun AttachmentRow(
    item: GuestAttachmentResponse,
    attachments: GuestAttachmentsState,
) {
    val id = item.fileId.toString()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(attachments.line(item), modifier = Modifier.weight(1f).testTag("guest-attachment-$id"))
        if (attachments.canOpen || attachments.opening == id) {
            OutlinedButton(
                onClick = { attachments.openAttachment(id) },
                enabled = attachments.canOpen,
                modifier = Modifier.testTag("guest-attachment-open-$id"),
            ) { Text(if (attachments.opening == id) "Abrindo…" else "Abrir") }
        }
        if (attachments.canRemove) {
            OutlinedButton(
                onClick = { attachments.remove(id) },
                modifier = Modifier.testTag("guest-attachment-remove-$id"),
            ) { Text("Retirar") }
        }
    }
}

@Composable
private fun NewAttachment(attachments: GuestAttachmentsState) {
    Text("Enviar arquivo", style = MaterialTheme.typography.titleSmall)
    Text("Finalidade", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GuestText.ATTACHMENT_PURPOSES.forEach { purpose ->
            FilterChip(
                selected = attachments.uploadPurpose == purpose,
                onClick = { attachments.uploadPurpose = purpose },
                enabled = !attachments.busy,
                label = { Text(GuestText.attachmentPurpose(purpose)) },
                modifier = Modifier.testTag("guest-attachment-purpose-$purpose"),
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = attachments::upload,
            enabled = attachments.canUpload,
            modifier = Modifier.testTag("guest-attachment-upload"),
        ) { Text(if (attachments.uploading) "Enviando…" else "Enviar arquivo") }
        if (attachments.canRetry) {
            OutlinedButton(
                onClick = attachments::retry,
                modifier = Modifier.testTag("guest-attachment-retry"),
            ) { Text("Tentar de novo") }
        }
    }
}

@Composable
private fun RemoveDialog(attachments: GuestAttachmentsState) {
    AlertDialog(
        onDismissRequest = attachments::cancelRemoval,
        title = { Text("Retirar") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(GuestText.ATTACHMENT_REMOVE_CONFIRM)
                attachments.manageHint?.let {
                    Text(it, modifier = Modifier.testTag("guest-attachment-remove-hint"))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = attachments::confirmRemoval,
                enabled = attachments.canRemove,
                modifier = Modifier.testTag("guest-attachment-remove-confirm"),
            ) { Text("Retirar") }
        },
        dismissButton = {
            TextButton(
                onClick = attachments::cancelRemoval,
                modifier = Modifier.testTag("guest-attachment-remove-cancel"),
            ) { Text("Cancelar") }
        },
    )
}

@Composable
private fun ErrorText(
    text: String,
    tag: String,
) {
    Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(tag))
}
