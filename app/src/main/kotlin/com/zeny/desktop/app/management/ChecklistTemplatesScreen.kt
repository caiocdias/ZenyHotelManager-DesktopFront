package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

private val TEMPLATE_TEXTS =
    RegistryListTexts("checklist-templates", ChecklistConfigText.TEMPLATE_NEW, ChecklistConfigText.TEMPLATE_READ_ONLY)

/** A aba "Modelos": a lista com o contexto, a versão publicada e o aviso de alterações, e o editor do rascunho. */
@Composable
fun ChecklistTemplatesScreen(state: ChecklistTemplatesState) {
    RegistryListScreen(
        state = state,
        texts = TEMPLATE_TEXTS,
        rowText = { it.name },
        rowDetail = state::detailOf,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = TEMPLATE_TEXTS.tag
            val enabled = !state.opening && !state.saving && !state.formReadOnly
            if (state.readTemplate?.active == false) {
                Text(ChecklistConfigText.TEMPLATE_INACTIVE_READ_ONLY, modifier = Modifier.testTag("$tag-inactive-note"))
            } else if (!state.canManage) {
                Text(ChecklistConfigText.TEMPLATE_READ_ONLY, modifier = Modifier.testTag("$tag-form-read-only"))
            }
            ChecklistDraftEditor(state, tag, enabled)
            state.fieldErrors["draft"]?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error-draft"))
            }
            RegistryFormActions(state, tag, saveEnabled = state.canSave && !state.formReadOnly)
            PublishActions(state, tag)
        }
    }
}

/** "Publicar" e "Versões" do modelo aberto (só na edição); "Versões" abre o diálogo só para leitura. */
@Composable
private fun PublishActions(
    state: ChecklistTemplatesState,
    tag: String,
) {
    if (state.readTemplate == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = state::publish,
            enabled = state.canPublish,
            modifier = Modifier.testTag("$tag-publish"),
        ) { Text(ChecklistConfigText.PUBLISH) }
        OutlinedButton(onClick = state::openVersions, modifier = Modifier.testTag("$tag-versions")) {
            Text(ChecklistConfigText.VERSIONS)
        }
    }
    state.versions?.let { ChecklistVersionsDialog(it, onClose = state::closeVersions) }
}
