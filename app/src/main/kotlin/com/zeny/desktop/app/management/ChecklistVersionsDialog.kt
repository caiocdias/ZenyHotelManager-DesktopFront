package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

private const val TAG = "checklist-versions"
private val BODY_MAX = 480.dp

/** O diálogo das versões publicadas do modelo: a lista (da mais nova) e, ao abrir uma, o conteúdo só para leitura. */
@Composable
fun ChecklistVersionsDialog(
    state: ChecklistVersionsState,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(ChecklistConfigText.VERSIONS_TITLE) },
        text = {
            Column(
                Modifier.heightIn(max = BODY_MAX).verticalScroll(rememberScrollState()).testTag("$TAG-body"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val content = state.content
                when {
                    content != null -> Content(state, content)
                    else -> VersionList(state)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose, modifier = Modifier.testTag("$TAG-close")) {
                Text(ChecklistConfigText.VERSIONS_CLOSE)
            }
        },
    )
}

@Composable
private fun VersionList(state: ChecklistVersionsState) {
    when {
        state.loading -> {
            Text(ChecklistConfigText.VERSION_LOADING)
        }

        state.error != null -> {
            Text(
                checkNotNull(state.error),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("$TAG-error"),
            )
            OutlinedButton(onClick = state::reload, modifier = Modifier.testTag("$TAG-retry")) {
                Text(ChecklistConfigText.VERSIONS_RETRY)
            }
        }

        state.none -> {
            Text(ChecklistConfigText.VERSIONS_NONE, modifier = Modifier.testTag("$TAG-none"))
        }

        else -> {
            state.rows.forEach { row ->
                OutlinedButton(
                    onClick = { state.open(row.number) },
                    enabled = !state.opening,
                    modifier = Modifier.testTag("$TAG-row-${row.number}"),
                ) { Text(row.text) }
            }
        }
    }
    state.openError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-open-error"))
    }
}

@Composable
private fun Content(
    state: ChecklistVersionsState,
    content: ChecklistVersionContent,
) {
    Text(content.row.text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag("$TAG-title"))
    Text(ChecklistConfigText.VERSION_FROZEN)
    if (content.sections.isEmpty()) Text(ChecklistConfigText.VERSION_NO_SECTIONS)
    content.sections.forEachIndexed { s, section ->
        Text(section.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag("$TAG-section-$s"))
        section.items.forEachIndexed { i, item ->
            Text(item.text, modifier = Modifier.padding(start = 8.dp).testTag("$TAG-item-$s-$i"))
        }
    }
    OutlinedButton(onClick = state::closeContent, modifier = Modifier.testTag("$TAG-back")) {
        Text(ChecklistConfigText.VERSIONS)
    }
}
