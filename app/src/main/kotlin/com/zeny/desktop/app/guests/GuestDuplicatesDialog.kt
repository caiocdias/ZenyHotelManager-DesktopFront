package com.zeny.desktop.app.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState

private val DUPLICATES_WIDTH = 880.dp

/**
 * O diálogo "Duplicados" da área Hóspedes: a lista de pares, a comparação lado a lado com o sobrevivente marcado, as
 * caixas do `takeFromMerged` e "Mesclar" com confirmação. O estado nasce aqui e fecha quando o diálogo sai. Ao
 * fechar, [onClose] recebe se a busca da área ficou velha (uma mesclagem concluída ou de resultado desconhecido).
 */
@Composable
fun GuestDuplicatesDialog(
    source: GuestSource,
    permissions: Set<String>,
    onClose: (searchIsStale: Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state = remember(source, permissions) { GuestDuplicatesState(source, permissions, scope) }
    DisposableEffect(state) { onDispose { state.close() } }
    GuestDuplicatesContent(state) { onClose(state.searchIsStale) }
}

@Composable
internal fun GuestDuplicatesContent(
    state: GuestDuplicatesState,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (state.canDismiss) onClose() },
        modifier = Modifier.widthIn(max = DUPLICATES_WIDTH).testTag("guest-duplicates"),
        title = { Text(GuestText.DUPLICATES) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.notice?.let { Text(it, modifier = Modifier.testTag("duplicates-notice")) }
                state.message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("duplicates-message"))
                }
                val comparison = state.comparison
                when {
                    comparison != null -> Comparison(state, comparison)
                    state.comparing -> LoadingState()
                    else -> Pairs(state)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.comparison != null) {
                    OutlinedButton(
                        onClick = state::closeComparison,
                        enabled = !state.merging,
                        modifier = Modifier.testTag("duplicate-back"),
                    ) { Text("Voltar à lista") }
                    if (state.mergeOffered) {
                        Button(
                            onClick = state::requestMerge,
                            enabled = state.canMerge,
                            modifier = Modifier.testTag("duplicate-merge"),
                        ) { Text("Mesclar") }
                    }
                }
                OutlinedButton(
                    onClick = onClose,
                    enabled = state.canDismiss,
                    modifier = Modifier.testTag("guest-duplicates-close"),
                ) { Text("Fechar") }
            }
        },
    )
    state.confirmation?.let { Confirmation(state, it) }
}

@Composable
private fun Pairs(state: GuestDuplicatesState) {
    if (state.loading && state.pairs.isEmpty()) LoadingState()
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (state.canRetryList) {
        OutlinedButton(
            onClick = state::reload,
            modifier = Modifier.testTag("guest-duplicates-retry"),
        ) { Text("Tentar de novo") }
    }
    if (state.noPairs) Text(GuestText.NO_DUPLICATES)
    state.pairs.forEach { pair ->
        PairRow(pair) { state.compare(pair) }
        HorizontalDivider()
    }
    if (state.hasMore) {
        OutlinedButton(
            onClick = state::loadMore,
            enabled = !state.loading,
            modifier = Modifier.testTag("duplicates-more"),
        ) { Text("Carregar mais") }
    }
}

@Composable
private fun PairRow(
    pair: DuplicatePair,
    onCompare: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("duplicate-pair-${pair.key}"),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(2f)) {
            Text(pair.firstName)
            Text(pair.firstDocuments, style = MaterialTheme.typography.bodySmall)
        }
        Column(Modifier.weight(2f)) {
            Text(pair.secondName)
            Text(pair.secondDocuments, style = MaterialTheme.typography.bodySmall)
        }
        Text(pair.reasons, Modifier.weight(1f))
        OutlinedButton(onClick = onCompare, modifier = Modifier.testTag("duplicate-compare-${pair.key}")) {
            Text("Comparar")
        }
    }
}

@Composable
private fun Comparison(
    state: GuestDuplicatesState,
    comparison: GuestComparison,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("", Modifier.weight(1f))
        Role(comparison.survivorIsFirst, "duplicate-survivor-first", Modifier.weight(2f))
        Role(!comparison.survivorIsFirst, "duplicate-survivor-second", Modifier.weight(2f))
    }
    comparison.rows.forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(row.label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text(row.first, Modifier.weight(2f))
            Text(row.second, Modifier.weight(2f))
        }
    }
    comparison.restrictionNote?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("duplicate-restriction-note"))
    }
    OutlinedButton(
        onClick = state::swapSurvivor,
        enabled = !state.merging,
        modifier = Modifier.testTag("duplicate-swap"),
    ) { Text("Trocar o perfil que fica") }
    if (state.mergeOffered) {
        Text("Trazer do perfil absorvido", style = MaterialTheme.typography.titleSmall)
        GuestText.TAKE_FROM_MERGED.forEach { (field, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = field in state.takeFromMerged,
                    onCheckedChange = { state.toggleTake(field) },
                    enabled = !state.merging,
                    modifier = Modifier.testTag("duplicate-take-$field"),
                )
                Text(label)
            }
        }
        Text(
            GuestText.MERGE_FILLS_EMPTY_FIELDS,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("duplicate-empty-fields-note"),
        )
        if (state.merging) Text("Mesclando…")
    }
}

/** O cabeçalho da coluna: "Fica" no sobrevivente, "Será absorvido" no outro. */
@Composable
private fun Role(
    survivor: Boolean,
    survivorTag: String,
    modifier: Modifier,
) {
    if (survivor) {
        Text(
            "Fica",
            modifier.testTag(survivorTag),
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
        )
    } else {
        Text("Será absorvido", modifier, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun Confirmation(
    state: GuestDuplicatesState,
    text: String,
) {
    AlertDialog(
        onDismissRequest = state::cancelMerge,
        modifier = Modifier.testTag("duplicate-merge-confirmation"),
        title = { Text("Mesclar os perfis?") },
        text = { Text(text) },
        confirmButton = {
            Button(onClick = state::confirmMerge, modifier = Modifier.testTag("duplicate-merge-confirm")) {
                Text("Mesclar")
            }
        },
        dismissButton = {
            TextButton(onClick = state::cancelMerge, modifier = Modifier.testTag("duplicate-merge-cancel")) {
                Text("Cancelar")
            }
        },
    )
}
