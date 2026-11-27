package com.zeny.desktop.app.rooms

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.ErrorState
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.input.DateField
import com.zeny.desktop.design.theme.ZenyColors

private const val NO_BLOCKS = "Nenhum bloqueio no período."
private val DATE_WIDTH = 160.dp
private val COLUMNS = listOf("UH", "Tipo", "Período", "Motivo", "Responsável", "Situação")

/**
 * A aba "Bloqueios": os filtros "De", "Até" e "Tipo", "Atualizar", a lista com "Editar" e "Liberar" nas linhas que
 * os oferecem, "Carregar mais" e a confirmação da liberação. Vazia, o aviso; na falha, a mensagem com "Tentar de
 * novo". "Editar" abre o formulário da área; o resultado com que ele fechou (o período liberado ou que sumiu) aparece
 * aqui, com o [form] fechado.
 */
@Composable
fun OutOfOrderScreen(
    state: OutOfOrderListState,
    form: OutOfOrderFormState? = null,
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Bloqueios", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(
                onClick = state::refresh,
                enabled = !state.loading,
                modifier = Modifier.testTag("blocks-refresh"),
            ) { Text("Atualizar") }
        }
        BlockFilters(state)
        form?.let { OutOfOrderFormNotice(it) }
        state.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("blocks-message"))
        }
        val error = state.error
        when {
            error != null -> ErrorState(error, onRetry = state::refresh)
            state.empty -> EmptyState(NO_BLOCKS, Modifier.testTag("blocks-empty"))
            state.lines.isEmpty() -> LoadingState()
            else -> BlockRows(state)
        }
    }
    state.confirmation?.let { ReleaseConfirmation(it, state) }
}

@Composable
private fun BlockFilters(state: OutOfOrderListState) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        DateField(
            value = state.from,
            onValueChange = { state.from = it },
            label = "De",
            modifier = Modifier.width(DATE_WIDTH).testTag("block-filter-from"),
        )
        DateField(
            value = state.to,
            onValueChange = { state.to = it },
            label = "Até",
            modifier = Modifier.width(DATE_WIDTH).testTag("block-filter-to"),
        )
        Text("Tipo")
        KindChip(state, null, "Todos", "ALL")
        BlockKind.entries.forEach { KindChip(state, it, outOfOrderKindLabel(it), it.name) }
    }
    state.fromError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error-from"))
    }
    state.toError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error-to"))
    }
}

@Composable
private fun KindChip(
    state: OutOfOrderListState,
    kind: BlockKind?,
    label: String,
    tag: String,
) {
    FilterChip(
        selected = state.kind == kind,
        onClick = { state.selectKind(kind) },
        label = { Text(label) },
        modifier = Modifier.testTag("block-filter-kind-$tag"),
    )
}

@Composable
private fun BlockRows(state: OutOfOrderListState) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp)) {
            COLUMNS.forEach { Cell(it, MaterialTheme.typography.labelLarge) }
            Text("", Modifier.weight(1f))
        }
        state.lines.forEachIndexed { index, line -> BlockRow(state, line, index) }
        if (state.hasMore) {
            OutlinedButton(
                onClick = state::loadMore,
                enabled = !state.loading,
                modifier = Modifier.testTag("blocks-more"),
            ) { Text("Carregar mais") }
        }
    }
}

@Composable
private fun BlockRow(
    state: OutOfOrderListState,
    line: BlockLine,
    index: Int,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("block-row-$index")
            .semantics(mergeDescendants = true) {}
            .border(1.dp, ZenyColors.Outline, MaterialTheme.shapes.small)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cell(line.room, MaterialTheme.typography.titleSmall)
        Cell(line.kind)
        Cell(line.dates)
        Cell(line.reason)
        Cell(line.responsible)
        Column(Modifier.weight(1f)) {
            Text(line.situation)
            Text("Aberto por ${line.author}", style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (line.canEdit) {
                TextButton(
                    onClick = { state.edit(line.period) },
                    enabled = !state.writing,
                    modifier = Modifier.testTag("block-edit-$index"),
                ) { Text("Editar") }
            }
            if (line.canRelease) {
                TextButton(
                    onClick = { state.release(line.period) },
                    enabled = !state.writing,
                    modifier = Modifier.testTag("block-release-$index"),
                ) { Text("Liberar") }
            }
        }
    }
}

@Composable
private fun RowScope.Cell(
    text: String,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    Text(text, Modifier.weight(1f), style = style)
}

@Composable
private fun ReleaseConfirmation(
    text: String,
    state: OutOfOrderListState,
) {
    AlertDialog(
        onDismissRequest = state::cancelRelease,
        title = { Text("Liberar bloqueio") },
        text = { Text(text) },
        confirmButton = {
            Button(onClick = state::confirmRelease, modifier = Modifier.testTag("block-release-confirm")) {
                Text("Liberar")
            }
        },
        dismissButton = { TextButton(onClick = state::cancelRelease) { Text("Cancelar") } },
    )
}
