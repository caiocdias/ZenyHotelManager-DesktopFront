package com.zeny.desktop.app.housekeeping

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState

private const val SEPARATOR = " · "

/**
 * A aba "Plano do dia", na data da aba "Tarefas" (o mesmo campo e os mesmos botões de data, de [tasks]): "Atualizar",
 * "Sugerir" e, com o plano, "Publicar" e a situação; o aviso de quem não lê a escala; a mensagem do plano; a
 * publicação; a falha com "Tentar de novo"; sem plano, o aviso. Com ele, as camareiras (`hk-plan-housekeeper-<i>`,
 * com as tarefas `hk-plan-task-<i>-<j>`), "Sem camareira" (`hk-plan-unassigned-<j>`) e "Fora do plano"
 * (`hk-plan-outside-<j>`, com "Incluir", `hk-plan-include-<j>`). Cada tarefa do plano tem "Mover"
 * (`hk-plan-move-<n>`, que abre o seletor de camareira) e "Retirar" (`hk-plan-remove-<n>`), com `n` o índice da linha
 * no plano; a indisponível só tem "Retirar". As escritas ficam desabilitadas com uma em voo.
 */
@Composable
fun HousekeepingPlanScreen(
    state: HousekeepingPlanState,
    tasks: HousekeepingTasksState,
) {
    LaunchedEffect(tasks.date) { state.sync() }
    DisposableEffect(state) {
        state.setVisible(true)
        onDispose { state.setVisible(false) }
    }
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PlanHeader(state)
        HousekeepingDatePicker(tasks)
        state.scheduleNotice?.let { Text(it, Modifier.testTag("hk-plan-schedule-notice")) }
        state.notice?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("hk-plan-notice"))
        }
        state.publication?.let { Publication(it) }
        state.moving?.let { Selector(state, it) }
        state.error?.let { error ->
            Text(
                error.userMessage,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("hk-plan-error"),
            )
            Button(onClick = state::refresh, modifier = Modifier.testTag("hk-plan-retry")) {
                Text(HousekeepingText.RETRY)
            }
        }
        PlanBody(state)
    }
}

@Composable
private fun PlanHeader(state: HousekeepingPlanState) {
    val view = state.view
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(HousekeepingText.TAB_PLAN, style = MaterialTheme.typography.titleLarge)
        view?.status?.let { Text(it, Modifier.testTag("hk-plan-status")) }
        OutlinedButton(
            onClick = state::refresh,
            enabled = !state.loading,
            modifier = Modifier.testTag("hk-plan-refresh"),
        ) { Text(HousekeepingText.REFRESH) }
        if (view != null) {
            OutlinedButton(
                onClick = state::suggest,
                enabled = !state.writing,
                modifier = Modifier.testTag("hk-plan-suggest"),
            ) { Text(HousekeepingText.SUGGEST) }
        }
        if (view?.exists == true) {
            Button(
                onClick = state::publish,
                enabled = !state.writing,
                modifier = Modifier.testTag("hk-plan-publish"),
            ) { Text(HousekeepingText.PUBLISH) }
        }
    }
}

@Composable
private fun PlanBody(state: HousekeepingPlanState) {
    val view = state.view
    when {
        view == null -> {
            if (state.error == null) LoadingState()
        }

        !view.exists -> {
            Text(HousekeepingText.NO_PLAN, Modifier.testTag("hk-plan-empty"))
        }

        else -> {
            view.housekeepers.forEachIndexed { i, housekeeper ->
                Text(
                    housekeeper.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag("hk-plan-housekeeper-$i"),
                )
                housekeeper.tasks.forEachIndexed { j, line -> PlanRow(state, line, "hk-plan-task-$i-$j") }
            }
            Text(HousekeepingText.NO_HOUSEKEEPER, style = MaterialTheme.typography.titleMedium)
            view.unassigned.forEachIndexed { j, line -> PlanRow(state, line, "hk-plan-unassigned-$j") }
            Text(HousekeepingText.OUTSIDE, style = MaterialTheme.typography.titleMedium)
            view.outside.forEachIndexed { j, line -> OutsideRow(state, line, j) }
        }
    }
}

@Composable
private fun PlanRow(
    state: HousekeepingPlanState,
    line: PlanTaskLine,
    tag: String,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LineText(line, Modifier.weight(1f).testTag(tag))
        if (!line.unavailable) {
            OutlinedButton(
                onClick = { state.startMove(line.taskId) },
                enabled = !state.writing,
                modifier = Modifier.testTag("hk-plan-move-${line.index}"),
            ) { Text(HousekeepingText.MOVE) }
        }
        TextButton(
            onClick = { state.remove(line.taskId) },
            enabled = !state.writing,
            modifier = Modifier.testTag("hk-plan-remove-${line.index}"),
        ) { Text(HousekeepingText.REMOVE) }
    }
}

@Composable
private fun OutsideRow(
    state: HousekeepingPlanState,
    line: PlanTaskLine,
    index: Int,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LineText(line, Modifier.weight(1f).testTag("hk-plan-outside-$index"))
        OutlinedButton(
            onClick = { state.include(line.taskId) },
            enabled = !state.writing,
            modifier = Modifier.testTag("hk-plan-include-$index"),
        ) { Text(HousekeepingText.INCLUDE) }
    }
}

/** O texto da tarefa e, abaixo, a recusa da publicação que caiu nela. */
@Composable
private fun LineText(
    line: PlanTaskLine,
    modifier: Modifier,
) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(textOf(line))
        line.refusal?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

/** O seletor de camareira da tarefa [line]: as escaladas, "Sem camareira" e a recusa da camareira. */
@Composable
private fun Selector(
    state: HousekeepingPlanState,
    line: PlanTaskLine,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)
            .padding(8.dp)
            .semantics(mergeDescendants = true) {}
            .testTag("hk-plan-selector"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("${HousekeepingText.MOVE_TO}: ${textOf(line)}", style = MaterialTheme.typography.titleMedium)
        state.scheduleNotice?.let { Text(it) }
        state.targets.forEachIndexed { k, housekeeper ->
            OutlinedButton(
                onClick = { state.moveTo(housekeeper.employeeId) },
                enabled = !state.writing,
                modifier = Modifier.testTag("hk-plan-target-$k"),
            ) { Text(housekeeper.name) }
        }
        OutlinedButton(
            onClick = { state.moveTo(null) },
            enabled = !state.writing,
            modifier = Modifier.testTag("hk-plan-target-none"),
        ) { Text(HousekeepingText.NO_HOUSEKEEPER) }
        state.targetError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("hk-plan-target-error"))
        }
        TextButton(onClick = state::cancelMove, modifier = Modifier.testTag("hk-plan-target-cancel")) {
            Text(HousekeepingText.CANCEL)
        }
    }
}

@Composable
private fun Publication(publication: PublicationView) {
    Column(
        Modifier.semantics(mergeDescendants = true) {}.testTag("hk-plan-publication"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(publication.notified)
        publication.notNotified.forEach { Text(it) }
    }
}

/** "<local>[ · De dd/MM] · <situação> · <tipo> · <créditos>[ · Chegada prevista]"; a sumida, só o aviso. */
private fun textOf(line: PlanTaskLine): String =
    listOfNotNull(
        line.location,
        line.from,
        line.status,
        line.cleaningType,
        line.credits,
        line.arrival,
    ).joinToString(SEPARATOR)
