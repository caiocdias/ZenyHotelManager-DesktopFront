package com.zeny.desktop.app.checklists

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.ExecutionStatus
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.ErrorState
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.theme.ZenyColors

private enum class ChecklistsTab(
    val label: String,
    val tag: String,
) {
    EXECUTIONS(ChecklistText.TAB_EXECUTIONS, "checklists-tab-executions"),
    REPORTS(ChecklistText.TAB_REPORTS, "checklists-tab-reports"),
}

/**
 * A área "Checklists": a lista das execuções com os filtros, "Atualizar", "Nova execução", "Assumir", "Abrir" e
 * "Carregar mais"; com uma execução aberta, o formulário dela com "Salvar" e "Concluir" (só para o executor; o
 * formulário fica só para leitura enquanto uma ação voa) e "Voltar". O resultado da última ação aparece em cima,
 * nas duas. Com os [reports] oferecidos (`checklists.reports.read`), a área ganha as abas "Execuções" (a primeira,
 * com o que está acima) e "Relatórios", que lê ao ser aberta; os estados vivem acima das abas.
 */
@Composable
fun ChecklistsScreen(
    list: ChecklistListState,
    execution: ChecklistExecutionState,
    reports: ChecklistReportsState? = null,
) {
    if (reports?.offered == true) {
        ChecklistsTabs(list, execution, reports)
    } else {
        Executions(list, execution)
    }
}

@Composable
private fun ChecklistsTabs(
    list: ChecklistListState,
    execution: ChecklistExecutionState,
    reports: ChecklistReportsState,
) {
    var tab by remember(reports) { mutableStateOf(ChecklistsTab.EXECUTIONS) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab.ordinal) {
            ChecklistsTab.entries.forEach {
                Tab(
                    selected = tab == it,
                    onClick = { tab = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag(it.tag),
                )
            }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                ChecklistsTab.EXECUTIONS -> {
                    Executions(list, execution)
                }

                ChecklistsTab.REPORTS -> {
                    LaunchedEffect(reports) { reports.open() }
                    ChecklistReportsScreen(reports)
                }
            }
        }
    }
}

@Composable
private fun Executions(
    list: ChecklistListState,
    execution: ChecklistExecutionState,
) {
    val form = execution.form
    if (form == null) ExecutionList(list, execution) else ExecutionView(execution, form)
    if (execution.choosing) NewExecutionDialog(execution)
}

@Composable
private fun ExecutionList(
    list: ChecklistListState,
    execution: ChecklistExecutionState,
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(ChecklistText.AREA, style = MaterialTheme.typography.titleLarge)
            OutlinedButton(
                onClick = list::refresh,
                enabled = !list.loading,
                modifier = Modifier.testTag("checklists-refresh"),
            ) { Text(ChecklistText.REFRESH) }
            if (list.canStartNew) {
                Button(
                    onClick = execution::newExecution,
                    enabled = !execution.busy,
                    modifier = Modifier.testTag("checklist-new"),
                ) { Text(ChecklistText.NEW_EXECUTION) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExecutionStatus.entries.forEach { status ->
                FilterChip(
                    selected = list.filter == status,
                    onClick = { list.select(status) },
                    label = { Text(ChecklistText.filter(status)) },
                    modifier = Modifier.testTag("checklists-filter-${status.name}"),
                )
            }
        }
        Message(execution)
        val error = list.error
        when {
            error != null -> ErrorState(error, onRetry = list::refresh)
            list.empty -> EmptyState(ChecklistText.EMPTY, Modifier.testTag("checklists-empty"))
            list.lines.isEmpty() -> LoadingState()
            else -> Rows(list, execution)
        }
    }
}

@Composable
private fun Rows(
    list: ChecklistListState,
    execution: ChecklistExecutionState,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        list.lines.forEachIndexed { index, line -> ExecutionRow(execution, line, index) }
        if (list.hasMore) {
            OutlinedButton(
                onClick = list::loadMore,
                enabled = !list.loading,
                modifier = Modifier.testTag("checklists-more"),
            ) { Text(ChecklistText.MORE) }
        }
    }
}

@Composable
private fun ExecutionRow(
    execution: ChecklistExecutionState,
    line: ChecklistLine,
    index: Int,
) {
    val id = line.execution.id.toString()
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("checklist-row-$index")
            .semantics(mergeDescendants = true) {}
            .border(1.dp, ZenyColors.Outline, MaterialTheme.shapes.small)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(line.template, Modifier.weight(2f), style = MaterialTheme.typography.titleSmall)
        Text(line.situation, Modifier.weight(1f))
        Text(line.executor, Modifier.weight(2f))
        Text(line.date, Modifier.weight(1f))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (line.canAssume) {
                TextButton(
                    onClick = { execution.assume(id) },
                    enabled = !execution.busy,
                    modifier = Modifier.testTag("checklist-assume-$index"),
                ) { Text(ChecklistText.ASSUME) }
            }
            if (line.canOpen) {
                TextButton(
                    onClick = { execution.open(id) },
                    enabled = !execution.busy,
                    modifier = Modifier.testTag("checklist-open-$index"),
                ) { Text(ChecklistText.OPEN) }
            }
        }
    }
}

@Composable
private fun ExecutionView(
    execution: ChecklistExecutionState,
    form: ChecklistAnswersState,
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextButton(
                onClick = execution::back,
                enabled = !execution.busy,
                modifier = Modifier.testTag("checklist-back"),
            ) { Text(ChecklistText.BACK) }
            Text(execution.title, style = MaterialTheme.typography.titleLarge)
        }
        Text(execution.situation, modifier = Modifier.testTag("checklist-situation"))
        Text(execution.executor)
        Message(execution)
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            // Com a gravação em voo, só leitura: o que se digitasse no intervalo sumiria na releitura.
            ChecklistAnswersForm(form, readOnly = !execution.editable || execution.busy)
        }
        if (execution.editable) Actions(execution)
    }
}

@Composable
private fun ColumnScope.Actions(execution: ChecklistExecutionState) {
    Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = execution::save,
            enabled = execution.canSave,
            modifier = Modifier.testTag("checklist-save"),
        ) { Text(ChecklistText.SAVE) }
        Button(
            onClick = execution::complete,
            enabled = execution.canSave,
            modifier = Modifier.testTag("checklist-complete"),
        ) { Text(ChecklistText.COMPLETE) }
    }
}

@Composable
private fun Message(execution: ChecklistExecutionState) {
    execution.message?.let { Text(it, modifier = Modifier.testTag("checklist-execution-message")) }
}

@Composable
private fun NewExecutionDialog(execution: ChecklistExecutionState) {
    AlertDialog(
        onDismissRequest = execution::dismissNew,
        title = { Text(ChecklistText.NEW_EXECUTION) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(ChecklistText.TEMPLATE, style = MaterialTheme.typography.labelLarge)
                TemplateChoices(execution)
            }
        },
        confirmButton = {
            Button(
                onClick = execution::start,
                enabled = execution.selectedTemplate != null && !execution.busy,
                modifier = Modifier.testTag("checklist-start"),
            ) { Text(ChecklistText.START) }
        },
        dismissButton = { TextButton(onClick = execution::dismissNew) { Text(ChecklistText.CANCEL) } },
    )
}

@Composable
private fun TemplateChoices(execution: ChecklistExecutionState) {
    val error = execution.templatesError
    when {
        execution.templatesLoading -> {
            LoadingState()
        }

        error != null -> {
            Text(error, color = MaterialTheme.colorScheme.error)
        }

        execution.templates.isEmpty() -> {
            Text(ChecklistText.NO_PUBLISHED_TEMPLATE)
        }

        else -> {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                execution.templates.forEachIndexed { index, template ->
                    FilterChip(
                        selected = execution.selectedTemplate == index,
                        onClick = { execution.selectTemplate(index) },
                        label = { Text(template.name) },
                        modifier = Modifier.testTag("checklist-template-$index"),
                    )
                }
            }
        }
    }
}
