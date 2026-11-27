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
import com.zeny.desktop.app.housekeeping.DamageReportsScreen
import com.zeny.desktop.app.housekeeping.DamageReportsState
import com.zeny.desktop.app.housekeeping.HousekeepingPlanScreen
import com.zeny.desktop.app.housekeeping.HousekeepingPlanState
import com.zeny.desktop.app.housekeeping.HousekeepingRequestFormState
import com.zeny.desktop.app.housekeeping.HousekeepingTasksScreen
import com.zeny.desktop.app.housekeeping.HousekeepingTasksState
import com.zeny.desktop.app.housekeeping.HousekeepingText
import com.zeny.desktop.app.housekeeping.LostAndFoundScreen
import com.zeny.desktop.app.housekeeping.LostAndFoundState
import com.zeny.desktop.app.housekeeping.OccurrenceText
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
    TASKS(HousekeepingText.TAB_TASKS, "hk-tab-tasks"),
    PLAN(HousekeepingText.TAB_PLAN, "hk-tab-plan"),
    LOST_FOUND(OccurrenceText.TAB_LOST_FOUND, "hk-tab-lostfound"),
    DAMAGES(OccurrenceText.TAB_DAMAGES, "hk-tab-damages"),
}

/**
 * As abas da Governança; a primeira visível é a padrão. Com o [map] (que a área cria só com `rooms.status.read` e que
 * vive acima das abas e não se perde ao trocar), "Mapa", "Divergências", cujo estado nasce ao abrir a aba (e por isso
 * lê a cada abertura) e fecha ao sair dela, e "Bloqueios", com os [blocks] da área (que vivem acima das abas, com os
 * filtros) quando eles são oferecidos: a lista lê a cada abertura da aba. Clicar numa divergência abre a UH no painel
 * do mapa. O [form] da área ("Bloquear UH" no painel e "Editar" na lista) aparece sobre a aba em que foi aberto. Com
 * as [tasks] (que a área cria só com `housekeeping.tasks.read`), "Tarefas", cujo estado também vive acima das abas,
 * com o formulário da avulsa ([request]). Com o [plan] oferecido (que a área cria só com as tarefas e
 * `housekeeping.assignments.manage`), "Plano do dia", na data da aba "Tarefas"; o estado dele também vive acima das
 * abas. Com o [lostAndFound] (que a área cria só com `housekeeping.occurrences.report` ou
 * `housekeeping.lostfound.manage` e a porta das ocorrências), "Achados", cujo estado também vive acima das abas. Com
 * os [damages] (que a área cria só com `housekeeping.occurrences.report` ou `housekeeping.damages.manage` e a porta
 * das ocorrências), "Danos", cujo estado também vive acima das abas.
 */
@Composable
@Suppress("LongParameterList") // o que a área entrega; os parâmetros novos ficam no fim, com padrão (C-M6)
fun HousekeepingTabs(
    map: RoomMapState?,
    source: RoomsSource?,
    sessionId: String?,
    permissions: Set<String>,
    authors: AuthorNames?,
    blocks: OutOfOrderListState? = null,
    form: OutOfOrderFormState? = null,
    tasks: HousekeepingTasksState? = null,
    request: HousekeepingRequestFormState? = null,
    plan: HousekeepingPlanState? = null,
    lostAndFound: LostAndFoundState? = null,
    damages: DamageReportsState? = null,
) {
    var chosen by remember(map, tasks) { mutableStateOf<HousekeepingTab?>(null) }
    val rooms = map != null && source != null && authors != null
    val tabs = tabsOf(rooms, blocks, tasks, plan, lostAndFound != null, damages != null)
    val current = chosen?.takeIf { it in tabs } ?: tabs.firstOrNull() ?: return
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(current)) {
            tabs.forEach {
                Tab(
                    selected = current == it,
                    onClick = { chosen = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag(it.tag),
                )
            }
        }
        Box(Modifier.weight(1f)) {
            when (current) {
                HousekeepingTab.MAP, HousekeepingTab.DISCREPANCIES -> {
                    RoomTab(current, map, source, sessionId, permissions, authors, form) {
                        chosen = HousekeepingTab.MAP
                    }
                }

                HousekeepingTab.BLOCKS -> {
                    if (blocks != null) {
                        LaunchedEffect(blocks) { blocks.open() }
                        OutOfOrderScreen(blocks, form)
                    }
                }

                HousekeepingTab.TASKS -> {
                    TasksTab(tasks, request)
                }

                HousekeepingTab.PLAN -> {
                    PlanTab(plan, tasks)
                }

                HousekeepingTab.LOST_FOUND -> {
                    LostAndFoundTab(lostAndFound)
                }

                HousekeepingTab.DAMAGES -> {
                    DamagesTab(damages)
                }
            }
        }
    }
    form?.let { OutOfOrderForm(it) }
}

/**
 * As abas visíveis, na ordem do enum: as do mapa com os estados dele ([rooms]), "Tarefas" com as [tasks], "Plano do
 * dia" com elas e o [plan] oferecido, "Achados" com o estado dele ([lostAndFound]) e "Danos" com o dele ([damages]).
 */
@Suppress("LongParameterList") // um sinal por aba que depende do que a área criou
private fun tabsOf(
    rooms: Boolean,
    blocks: OutOfOrderListState?,
    tasks: HousekeepingTasksState?,
    plan: HousekeepingPlanState?,
    lostAndFound: Boolean,
    damages: Boolean,
): List<HousekeepingTab> =
    HousekeepingTab.entries.filter {
        when (it) {
            HousekeepingTab.MAP, HousekeepingTab.DISCREPANCIES -> rooms
            HousekeepingTab.BLOCKS -> rooms && blocks?.offered == true
            HousekeepingTab.TASKS -> tasks != null
            HousekeepingTab.PLAN -> tasks != null && plan?.offered == true
            HousekeepingTab.LOST_FOUND -> lostAndFound
            HousekeepingTab.DAMAGES -> damages
        }
    }

/** "Tarefas", com o estado dela e o formulário da avulsa. */
@Composable
private fun TasksTab(
    tasks: HousekeepingTasksState?,
    request: HousekeepingRequestFormState?,
) {
    tasks?.let { HousekeepingTasksScreen(it, request) }
}

/** "Danos", com o estado dele. */
@Composable
private fun DamagesTab(state: DamageReportsState?) {
    state?.let { DamageReportsScreen(it) }
}

/** "Achados", com o estado dele. */
@Composable
private fun LostAndFoundTab(state: LostAndFoundState?) {
    state?.let { LostAndFoundScreen(it) }
}

/** "Plano do dia", com o estado dele e o das tarefas (a data). */
@Composable
private fun PlanTab(
    plan: HousekeepingPlanState?,
    tasks: HousekeepingTasksState?,
) {
    if (plan != null && tasks != null) HousekeepingPlanScreen(plan, tasks)
}

/** "Mapa" ou "Divergências" (sem os estados do mapa, nada); a divergência clicada abre a UH no mapa e [onShowMap]. */
@Composable
@Suppress("LongParameterList") // o que as duas abas do mapa usam
private fun RoomTab(
    tab: HousekeepingTab,
    map: RoomMapState?,
    source: RoomsSource?,
    sessionId: String?,
    permissions: Set<String>,
    authors: AuthorNames?,
    form: OutOfOrderFormState?,
    onShowMap: () -> Unit,
) {
    if (map == null || source == null || authors == null) return
    if (tab == HousekeepingTab.MAP) {
        RoomMapScreen(map, source, sessionId, permissions, authors, form)
        return
    }
    val scope = rememberCoroutineScope()
    val state = remember(source, sessionId, authors) { RoomDiscrepanciesState(source, scope, authors) }
    DisposableEffect(state) { onDispose { state.close() } }
    RoomDiscrepanciesScreen(state) { roomId ->
        map.select(roomId)
        onShowMap()
    }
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
