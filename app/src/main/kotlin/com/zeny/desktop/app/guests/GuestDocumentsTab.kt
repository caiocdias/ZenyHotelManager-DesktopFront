package com.zeny.desktop.app.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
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
import com.zeny.desktop.app.reception.GUEST_DOCUMENT_TYPES
import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.design.feedback.ConfirmDialog
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestResponse

/**
 * A aba Documentos: os documentos com o número mascarado que o servidor manda e, com as permissões, "Revelar",
 * "Retirar" (com confirmação) e o acréscimo. O número revelado é um texto comum, sem seleção: não vai para a área
 * de transferência.
 */
@Composable
internal fun GuestDocumentsTab(
    guest: GuestResponse,
    documents: GuestDocumentsState,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("guest-documents")) {
        documents.auditNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (guest.documents.isEmpty()) Text("Nenhum documento.")
        guest.documents.forEach { DocumentRow(it, documents) }
        documents.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("guest-documents-error"))
        }
        documents.manageHint?.let { Text(it, modifier = Modifier.testTag("guest-documents-hint")) }
        if (documents.canManage) NewDocument(documents)
    }
    documents.pendingRemoval?.let { document ->
        ConfirmDialog(
            title = "Retirar documento",
            message =
                "${ReceptionText.document(document.type.value, document.maskedNumber)} será retirado do perfil " +
                    "deste hóspede.",
            confirmLabel = "Retirar",
            destructive = true,
            onConfirm = documents::confirmRemoval,
            onDismiss = documents::cancelRemoval,
        )
    }
}

@Composable
private fun DocumentRow(
    document: GuestDocumentResponse,
    documents: GuestDocumentsState,
) {
    val id = document.id.toString()
    val shown = documents.revealed?.takeIf { it.documentId == id }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(
                "${ReceptionText.document(document.type.value, document.maskedNumber)} · ${document.issuingCountry}",
                modifier = Modifier.testTag("guest-document-$id"),
            )
            shown?.let { Text("Número: ${it.number}", modifier = Modifier.testTag("guest-revealed-$id")) }
        }
        if (documents.canReveal) {
            if (shown == null) {
                OutlinedButton({ documents.reveal(id) }, Modifier.testTag("guest-reveal-$id")) { Text("Revelar") }
            } else {
                OutlinedButton(documents::hide, Modifier.testTag("guest-hide-$id")) { Text("Ocultar") }
            }
        }
        if (documents.canManage) {
            OutlinedButton(
                onClick = { documents.remove(id) },
                enabled = !documents.busy,
                modifier = Modifier.testTag("guest-remove-$id"),
            ) { Text("Retirar") }
        }
    }
}

@Composable
private fun NewDocument(documents: GuestDocumentsState) {
    Text("Acrescentar documento", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GUEST_DOCUMENT_TYPES.forEach { type ->
            FilterChip(
                selected = documents.draftType == type,
                onClick = { documents.draftType = type },
                label = { Text(GuestText.documentType(type)) },
                modifier = Modifier.testTag("guest-new-document-type-$type"),
            )
        }
    }
    DraftField("Número", documents.draftNumber, documents.numberError, "guest-new-document-number") {
        documents.draftNumber = it
    }
    if (documents.needsCountry) {
        DraftField("País emissor", documents.draftCountry, documents.countryError, "guest-new-document-country") {
            documents.draftCountry = it
        }
    }
    Button(
        onClick = documents::add,
        enabled = !documents.busy,
        modifier = Modifier.testTag("guest-document-add"),
    ) { Text("Acrescentar") }
}

@Composable
private fun DraftField(
    label: String,
    value: String,
    error: String?,
    tag: String,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}
