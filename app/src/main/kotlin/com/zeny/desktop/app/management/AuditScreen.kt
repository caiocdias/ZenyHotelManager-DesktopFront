package com.zeny.desktop.app.management

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.input.DateField

private const val TAG = "audit"

/** A seção "Auditoria" da "Gestão": o state nasce com a porta e a sessão da casca e fecha ao sair da seção. */
@Composable
internal fun AuditSection(
    source: AuditSource,
    sessionId: String,
) {
    val scope = rememberCoroutineScope()
    val state = remember(source, sessionId) { AuditState(source, scope) }
    DisposableEffect(state) { onDispose { state.close() } }
    AuditScreen(state)
}

/** Os filtros (período, quem agiu, recurso), a lista das entradas com "Carregar mais" e o detalhe por cima. */
@Composable
internal fun AuditScreen(state: AuditState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Filters(state)
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error"))
        }
        state.rows.forEach { Entry(state, it) }
        if (state.loading) LoadingState()
        if (!state.loading && state.error == null && state.rows.isEmpty()) {
            EmptyState(if (state.hasMore) AuditText.EMPTY_PAGE else AuditText.EMPTY)
        }
        if (state.hasMore && !state.loading) {
            OutlinedButton(onClick = state::loadMore, modifier = Modifier.testTag("$TAG-more")) {
                Text(AuditText.LOAD_MORE)
            }
        }
    }
    state.detail?.let { DetailDialog(it, onClose = state::closeDetail) }
}

@Composable
private fun Filters(state: AuditState) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.Top,
    ) {
        DateField(
            value = state.fromText,
            onValueChange = state::onFromText,
            label = AuditText.FROM,
            error = state.fromError,
            modifier = Modifier.testTag("$TAG-from"),
        )
        DateField(
            value = state.toText,
            onValueChange = state::onToText,
            label = AuditText.TO,
            error = state.toError,
            modifier = Modifier.testTag("$TAG-to"),
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val choices = listOf(AuditActor.Everyone, AuditActor.System) + state.actors
        Picker(
            "${AuditText.ACTOR}: ${state.actor.label}",
            "$TAG-actor",
            choices.map { it.label to { state.chooseActor(it) } },
        )
        val types = listOf<String?>(null) + AuditText.entityTypes
        Picker(
            "${AuditText.RESOURCE}: ${state.entityType?.let(AuditText::entityType) ?: AuditText.ALL_RESOURCES}",
            "$TAG-type",
            types.map { (it?.let(AuditText::entityType) ?: AuditText.ALL_RESOURCES) to { state.chooseEntityType(it) } },
        )
        OutlinedTextField(
            value = state.entityId,
            onValueChange = state::onEntityId,
            label = { Text(AuditText.RESOURCE_ID) },
            isError = state.entityIdError != null,
            supportingText = state.entityIdError?.let { { Text(it) } },
            singleLine = true,
            modifier = Modifier.testTag("$TAG-id"),
        )
        Button(onClick = state::search, enabled = !state.loading, modifier = Modifier.testTag("$TAG-search")) {
            Text(AuditText.SEARCH)
        }
    }
}

@Composable
private fun Picker(
    title: String,
    tag: String,
    options: List<Pair<String, () -> Unit>>,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag(tag)) { Text(title) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { index, (label, choose) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        open = false
                        choose()
                    },
                    modifier = Modifier.testTag("$tag-$index"),
                )
            }
        }
    }
}

@Composable
private fun Entry(
    state: AuditState,
    row: AuditRow,
) {
    Column(
        Modifier.fillMaxWidth().clickable { state.select(row) }.testTag("$TAG-row-${row.id}"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(row.action, style = MaterialTheme.typography.titleMedium)
        Text("${row.whenText} · ${row.actor}", style = MaterialTheme.typography.bodySmall)
        Text("${row.resource} · ${row.result}", style = MaterialTheme.typography.bodySmall)
    }
    HorizontalDivider()
}

@Composable
private fun DetailDialog(
    detail: AuditDetail,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(detail.row.action) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).testTag("$TAG-detail"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("${detail.row.whenText} · ${detail.row.actor}")
                Text("${detail.row.resource} · ${detail.row.result}")
                Values(AuditText.BEFORE, detail.before, "$TAG-before")
                Values(AuditText.AFTER, detail.after, "$TAG-after")
            }
        },
        confirmButton = {
            TextButton(onClick = onClose, modifier = Modifier.testTag("$TAG-detail-close")) { Text(AuditText.CLOSE) }
        },
    )
}

@Composable
private fun Values(
    title: String,
    lines: List<AuditValueLine>,
    tag: String,
) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    if (lines.isEmpty()) Text(AuditText.NO_VALUES, modifier = Modifier.testTag("$tag-empty"))
    lines.forEachIndexed { index, line ->
        Text(line.display, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("$tag-$index"))
    }
}
