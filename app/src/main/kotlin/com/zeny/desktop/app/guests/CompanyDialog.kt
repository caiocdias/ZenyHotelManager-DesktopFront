package com.zeny.desktop.app.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.ErrorState
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.form.FormErrorBanner
import com.zeny.desktop.design.form.FormTextField
import com.zeny.desktop.sdk.model.CompanyResponse

private val DIALOG_WIDTH = 560.dp

/**
 * O cadastro ([companyId] nulo) ou a edição da empresa [companyId] em diálogo. O estado nasce aqui, com a chave da
 * [source], do [companyId] e das [permissions], e fecha quando o diálogo sai. Fecha sozinho ao gravar ou quando a
 * empresa some ([onGone] recebe a mensagem); [onChanged] recebe a empresa depois de cada gravação.
 */
@Composable
@Suppress("LongParameterList") // a porta, a empresa, as permissões e os três retornos do diálogo
internal fun CompanyDialog(
    source: CompanySource,
    companyId: String?,
    permissions: Set<String>,
    onChanged: (CompanyResponse) -> Unit,
    onGone: (String) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state =
        remember(source, companyId, permissions) {
            CompanyFormState(source, companyId, permissions, scope, onChanged, onGone)
        }
    DisposableEffect(state) { onDispose { state.close() } }
    LaunchedEffect(state.finished) { if (state.finished) onClose() }
    CompanyDialogContent(state, isNew = companyId == null, onClose)
}

@Composable
private fun CompanyDialogContent(
    state: CompanyFormState,
    isNew: Boolean,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (state.canDismiss) onClose() },
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("company-dialog"),
        title = { Text(if (isNew) CompanyText.NEW else "Editar empresa") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Body(state)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.canDeactivate && !state.confirmingDeactivate) {
                    OutlinedButton(
                        onClick = state::askDeactivate,
                        modifier = Modifier.testTag("company-deactivate"),
                    ) { Text(CompanyText.DEACTIVATE) }
                }
                if (state.canReactivate) {
                    OutlinedButton(
                        onClick = state::reactivate,
                        modifier = Modifier.testTag("company-reactivate"),
                    ) { Text(CompanyText.REACTIVATE) }
                }
                OutlinedButton(
                    onClick = onClose,
                    enabled = state.canDismiss,
                    modifier = Modifier.testTag("company-close"),
                ) { Text("Cancelar") }
                Button(
                    onClick = state::save,
                    enabled = state.canSave,
                    modifier = Modifier.testTag("company-save"),
                ) { Text("Salvar") }
            }
        },
    )
}

@Composable
private fun Body(state: CompanyFormState) {
    val error = state.loadError
    when {
        state.loading -> {
            LoadingState()
        }

        error != null -> {
            ErrorState(error, state::reload)
        }

        else -> {
            state.form.fields.forEach { FormTextField(it, Modifier.fillMaxWidth()) }
            FormErrorBanner(state.form)
            state.message?.let { Text(it, modifier = Modifier.testTag("company-message")) }
            if (state.confirmingDeactivate) Confirmation(state)
        }
    }
}

@Composable
private fun Confirmation(state: CompanyFormState) {
    Text(
        CompanyText.DEACTIVATE_CONFIRM,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.testTag("company-deactivate-question"),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = state::confirmDeactivate,
            modifier = Modifier.testTag("company-deactivate-confirm"),
        ) { Text(CompanyText.DEACTIVATE) }
        OutlinedButton(
            onClick = state::cancelDeactivate,
            modifier = Modifier.testTag("company-deactivate-cancel"),
        ) { Text("Cancelar") }
    }
}
