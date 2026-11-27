package com.zeny.desktop.app.rooms

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.ErrorState
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.theme.ZenyColors

private const val NO_DISCREPANCIES = "Nenhuma divergência entre a governança e a recepção."

private enum class HousekeepingTab(
    val label: String,
    val tag: String,
) {
    MAP("Mapa", "housekeeping-tab-map"),
    DISCREPANCIES("Divergências", "housekeeping-tab-discrepancies"),
    BLOCKS("Bloqueios", "housekeeping-tab-blocks"),
}

/**
 * As abas da Governança: "Mapa", com o [map] (que vive acima das abas e não se perde ao trocar), "Divergências",
 * cujo estado nasce ao abrir a aba (e por isso lê a cada abertura) e fecha ao sair dela, e "Bloqueios", com os
 * [blocks] da área (que vivem acima das abas, com os filtros) quando eles são oferecidos: a lista lê a cada abertura
 * da aba. Clicar numa divergência abre a UH no painel do mapa. O [form] da área ("Bloquear UH" no painel e
 * "Editar" na lista) aparece sobre a aba em que foi aberto.
 */
@Composable
@Suppress("LongParameterList") // o que a área entrega; os parâmetros novos ficam no fim, com padrão (C-M6)
fun HousekeepingTabs(
    map: RoomMapState,
    source: RoomsSource,
    sessionId: String?,
    permissions: Set<String>,
    authors: AuthorNames,
    blocks: OutOfOrderListState? = null,
    form: OutOfOrderFormState? = null,
) {
    var tab by remember(map) { mutableStateOf(HousekeepingTab.MAP) }
    val tabs = HousekeepingTab.entries.filter { it != HousekeepingTab.BLOCKS || blocks?.offered == true }
    val current = tab.takeIf { it in tabs } ?: HousekeepingTab.MAP
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(current)) {
            tabs.forEach {
                Tab(
                    selected = current == it,
                    onClick = { tab = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag(it.tag),
                )
            }
        }
        Box(Modifier.weight(1f)) {
            when (current) {
                HousekeepingTab.MAP -> {
                    RoomMapScreen(map, source, sessionId, permissions, authors, form)
                }

                HousekeepingTab.DISCREPANCIES -> {
                    val scope = rememberCoroutineScope()
                    val state = remember(source, sessionId, authors) { RoomDiscrepanciesState(source, scope, authors) }
                    DisposableEffect(state) { onDispose { state.close() } }
                    RoomDiscrepanciesScreen(state) { roomId ->
                        map.select(roomId)
                        tab = HousekeepingTab.MAP
                    }
                }

                HousekeepingTab.BLOCKS -> {
                    if (blocks != null) {
                        LaunchedEffect(blocks) { blocks.open() }
                        OutOfOrderScreen(blocks, form)
                    }
                }
            }
        }
    }
    form?.let { OutOfOrderForm(it) }
}

/** A lista das UHs em divergência, com "Atualizar"; vazia, o aviso; na falha, a mensagem com "Tentar de novo". */
@Composable
fun RoomDiscrepanciesScreen(
    state: RoomDiscrepanciesState,
    onOpen: (roomId: String) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Divergências", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(
                onClick = state::refresh,
                enabled = !state.loading,
                modifier = Modifier.testTag("discrepancies-refresh"),
            ) { Text("Atualizar") }
        }
        val error = state.error
        when {
            error != null -> ErrorState(error, onRetry = state::refresh)
            state.empty -> EmptyState(NO_DISCREPANCIES, Modifier.testTag("discrepancies-empty"))
            state.lines.isEmpty() -> LoadingState()
            else -> DiscrepancyRows(state.lines, onOpen)
        }
    }
}

@Composable
private fun DiscrepancyRows(
    lines: List<DiscrepancyLine>,
    onOpen: (roomId: String) -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        lines.forEachIndexed { index, line ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .testTag("discrepancy-row-$index")
                    .border(1.dp, ZenyColors.Outline, MaterialTheme.shapes.small)
                    .clickable(role = Role.Button) { onOpen(line.roomId) }
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("UH ${line.number}", style = MaterialTheme.typography.titleMedium)
                Text(line.kind)
                Text("Recepção: ${line.frontDesk}")
                Text("Governança: ${line.observed}")
                Text("${line.author} · ${line.at}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
