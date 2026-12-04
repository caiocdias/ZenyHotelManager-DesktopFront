package com.zeny.desktop.app.housekeeping

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.input.DateField

private val DATE_WIDTH = 180.dp
private const val SEPARATOR = " · "

/**
 * A aba "Tarefas": a data (o campo, "Dia anterior", "Próximo dia" e "Hoje"), "Atualizar", a falha com "Tentar de
 * novo", as tarefas da data na ordem do servidor (cada uma abre o detalhe), o vazio e "Carregar mais"; ao lado, a
 * tarefa aberta, com as observações (que só aparecem aqui). Com o formulário da avulsa ([request]), "Nova tarefa
 * avulsa" aparece na data que ele aceita, ou o aviso de quem pede sem ler os tipos de limpeza; a falha da data
 * operacional dele mostra o aviso com "Tentar de novo", e "Atualizar" da aba também a relê.
 */
@Composable
fun HousekeepingTasksScreen(
    state: HousekeepingTasksState,
    request: HousekeepingRequestFormState? = null,
) {
    Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(HousekeepingText.TAB_TASKS, style = MaterialTheme.typography.titleLarge)
                OutlinedButton(
                    onClick = {
                        state.refresh()
                        request?.reloadBusinessDate()
                    },
                    enabled = !state.loading,
                    modifier = Modifier.testTag("hk-tasks-refresh"),
                ) { Text(HousekeepingText.REFRESH) }
                if (request?.offeredOn(state.date) == true) {
                    Button(
                        onClick = { state.date?.let(request::open) },
                        modifier = Modifier.testTag("hk-request"),
                    ) { Text(HousekeepingText.NEW_REQUEST) }
                }
            }
            request?.notice?.let { Text(it, Modifier.testTag("hk-request-unavailable")) }
            request?.businessDateError?.let { RequestDateError(it, request) }
            HousekeepingDatePicker(state)
            state.error?.let { error ->
                Text(
                    error.userMessage,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("hk-tasks-error"),
                )
                Button(
                    onClick = {
                        state.retry()
                        request?.reloadBusinessDate()
                    },
                    modifier = Modifier.testTag("hk-tasks-retry"),
                ) {
                    Text(HousekeepingText.RETRY)
                }
            }
            TaskList(state)
        }
        if (state.openId != null) OpenTask(state)
    }
    request?.let { HousekeepingRequestDialog(it) }
}

/** A tarefa aberta: "Fechar", o detalhe, a falha da leitura por id com "Tentar de novo" e as ações. */
@Composable
private fun RowScope.OpenTask(state: HousekeepingTasksState) {
    Column(
        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(onClick = state::closeDetail, modifier = Modifier.testTag("hk-task-detail-close")) {
            Text(HousekeepingText.CLOSE)
        }
        state.detail?.let { TaskDetail(it) }
        state.detailError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("hk-task-read-error"))
            OutlinedButton(onClick = state::retryOpen, modifier = Modifier.testTag("hk-task-read-retry")) {
                Text(HousekeepingText.RETRY)
            }
        }
        state.execution?.let { HousekeepingExecutionPanel(it) }
    }
}

/** A data operacional da avulsa não veio: o aviso com "Tentar de novo", que relê só ela. */
@Composable
private fun RequestDateError(
    message: String,
    request: HousekeepingRequestFormState,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("hk-request-date-error"))
        OutlinedButton(
            onClick = request::reloadBusinessDate,
            modifier = Modifier.testTag("hk-request-date-retry"),
        ) { Text(HousekeepingText.RETRY) }
    }
}

/** A data das abas da Governança (o campo, "Dia anterior", "Próximo dia" e "Hoje"), que vive nas [state] "Tarefas". */
@Composable
internal fun HousekeepingDatePicker(state: HousekeepingTasksState) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = state::previous, modifier = Modifier.testTag("hk-tasks-previous")) {
            Text(HousekeepingText.PREVIOUS)
        }
        DateField(
            value = state.dateText,
            onValueChange = state::setDate,
            label = HousekeepingText.DATE,
            modifier = Modifier.width(DATE_WIDTH).testTag("hk-tasks-date"),
        )
        OutlinedButton(onClick = state::next, modifier = Modifier.testTag("hk-tasks-next")) {
            Text(HousekeepingText.NEXT)
        }
        OutlinedButton(onClick = state::today, modifier = Modifier.testTag("hk-tasks-today")) {
            Text(HousekeepingText.TODAY)
        }
    }
    state.dateError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("hk-tasks-date-error"))
    }
}

@Composable
private fun TaskList(state: HousekeepingTasksState) {
    val tasks = state.tasks
    when {
        tasks == null -> {
            if (state.error == null) LoadingState()
        }

        state.empty -> {
            Text(HousekeepingText.EMPTY, Modifier.testTag("hk-tasks-empty"))
        }

        else -> {
            tasks.forEachIndexed { index, line ->
                Text(
                    textOf(line),
                    Modifier
                        .fillMaxWidth()
                        .testTag("hk-task-$index")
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
            modifier = Modifier.testTag("hk-tasks-more"),
        ) { Text(HousekeepingText.LOAD_MORE) }
    }
}

@Composable
private fun TaskDetail(detail: TaskDetailView) {
    Column(
        Modifier.semantics(mergeDescendants = true) {}.testTag("hk-task-detail"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(detail.title, style = MaterialTheme.typography.titleMedium)
        detail.lines.forEach { Text(it) }
        detail.notes?.let { Text("${HousekeepingText.NOTES}: $it") }
    }
}

/** "<local> · <situação> · <tipo> · <camareira> · <prioridade> · <créditos>[ · Chegada prevista]". */
private fun textOf(line: TaskLine): String =
    listOfNotNull(
        line.location,
        line.status,
        line.cleaningType,
        line.housekeeper,
        line.priority,
        line.credits,
        line.arrival,
    ).joinToString(SEPARATOR)
