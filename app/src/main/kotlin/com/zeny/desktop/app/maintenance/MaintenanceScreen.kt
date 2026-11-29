package com.zeny.desktop.app.maintenance

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.WorkOrderPriority
import com.zeny.desktop.core.facade.WorkOrderStatus
import com.zeny.desktop.design.feedback.LoadingState

private const val SEPARATOR = " · "

/**
 * A área "Manutenção": "Atualizar" e "Nova OS" (só com `.request`), os filtros (a UH, a área e o responsável só quando
 * a leitura de apoio deu opções), a falha com "Tentar de novo", as ordens na ordem do servidor (cada uma abre o
 * detalhe), o vazio e "Carregar mais"; ao lado, a ordem aberta.
 */
@Composable
fun MaintenanceScreen(state: WorkOrdersState) {
    Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Header(state)
            Filters(state)
            state.error?.let { error ->
                Text(
                    error.userMessage,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("mt-error"),
                )
                Button(onClick = state::retry, modifier = Modifier.testTag("mt-retry")) { Text(MaintenanceText.RETRY) }
            }
            OrderList(state)
        }
        state.detail?.let { detail ->
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { WorkOrderDetailPane(detail, state::closeDetail) }
        }
    }
    state.form?.let { WorkOrderOpenDialog(it) }
}

@Composable
private fun Header(state: WorkOrdersState) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(MaintenanceText.TITLE, style = MaterialTheme.typography.titleLarge)
        OutlinedButton(
            onClick = state::refresh,
            enabled = !state.loading,
            modifier = Modifier.testTag("mt-refresh"),
        ) { Text(MaintenanceText.REFRESH) }
        state.form?.let { form ->
            Button(onClick = form::open, modifier = Modifier.testTag("mt-new")) { Text(MaintenanceText.NEW_ORDER) }
        }
    }
}

@Composable
private fun Filters(state: WorkOrdersState) {
    ChipRow(
        MaintenanceText.STATUS,
        "mt-filter-status",
        WorkOrderStatus.entries,
        state.statusFilter,
        { MaintenanceText.status(it.name) },
        state::setStatus,
    )
    ChipRow(
        MaintenanceText.PRIORITY,
        "mt-filter-priority",
        WorkOrderPriority.entries,
        state.priorityFilter,
        { MaintenanceText.priority(it.name) },
        state::setPriority,
    )
    OptionRow(MaintenanceText.ROOM, "mt-filter-room", state.roomOptions.map { it.id to it.label }, state.roomFilter) {
        state.setRoom(it)
    }
    OptionRow(MaintenanceText.AREA, "mt-filter-area", state.areaOptions.map { it.id to it.label }, state.areaFilter) {
        state.setArea(it)
    }
    OptionRow(
        MaintenanceText.ASSIGNEE,
        "mt-filter-assignee",
        state.employeeOptions.map { it.id to it.label },
        state.assigneeFilter,
    ) { state.setAssignee(it) }
}

/** Um filtro de lista de ids (UH, área, responsável); sem opções, o filtro nem aparece. */
@Composable
private fun OptionRow(
    label: String,
    tag: String,
    options: List<Pair<String, String>>,
    selected: String?,
    choose: (String?) -> Unit,
) {
    if (options.isEmpty()) return
    ChipRow(label, tag, options.map { it.first }, selected, { id -> options.first { it.first == id }.second }, choose)
}

/** Uma fileira de fichas com "Todas" (nulo) e os [values]; a escolhida fica marcada. */
@Composable
@Suppress("LongParameterList") // o rótulo, a marca, os valores, o escolhido, o texto e a ação de cada fileira
internal fun <T : Any> ChipRow(
    label: String,
    tag: String,
    values: List<T>,
    selected: T?,
    text: (T) -> String,
    choose: (T?) -> Unit,
    allLabel: String? = MaintenanceText.ALL,
) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    FlowRow(Modifier.testTag(tag), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        allLabel?.let {
            FilterChip(
                selected = selected == null,
                onClick = { choose(null) },
                label = { Text(it) },
                modifier = Modifier.testTag("$tag-ALL"),
            )
        }
        values.forEach { value ->
            FilterChip(
                selected = selected == value,
                onClick = { choose(value) },
                label = { Text(text(value)) },
                modifier = Modifier.testTag("$tag-${if (value is Enum<*>) value.name else value}"),
            )
        }
    }
}

@Composable
private fun OrderList(state: WorkOrdersState) {
    val items = state.items
    when {
        items == null -> {
            if (state.error == null) LoadingState()
        }

        state.empty -> {
            Text(MaintenanceText.EMPTY, Modifier.testTag("mt-empty"))
        }

        else -> {
            items.forEachIndexed { index, line ->
                Text(
                    listOf(
                        line.number,
                        line.statusLabel,
                        line.priorityLabel,
                        line.categoryLabel,
                        line.location,
                        line.assignee,
                    ).joinToString(SEPARATOR),
                    Modifier
                        .fillMaxWidth()
                        .testTag("mt-item-$index")
                        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
                        .clickable(role = Role.Button) { state.open(line.id) }
                        .padding(8.dp),
                )
            }
        }
    }
    if (state.hasMore) {
        OutlinedButton(
            onClick = state::loadMore,
            enabled = !state.loading,
            modifier = Modifier.testTag("mt-more"),
        ) { Text(MaintenanceText.LOAD_MORE) }
    }
}
