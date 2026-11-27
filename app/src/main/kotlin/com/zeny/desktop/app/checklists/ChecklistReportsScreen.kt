package com.zeny.desktop.app.checklists

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.ErrorState
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.input.DateField
import com.zeny.desktop.design.theme.ZenyColors

private val DATE_WIDTH = 160.dp
private val BAR_WIDTH = 120.dp

/** O peso da coluna larga (o modelo e o item); as outras pesam 1 ou 2. */
private const val WIDE = 3f

/**
 * A aba "Relatórios": o período ("De", "Até" e "Aplicar"), comum às três partes; a conformidade por modelo, com a
 * barra da taxa; os itens mais reprovados; e o histórico da UH escolhida, com "Carregar mais". Cada parte mostra o
 * seu vazio, a sua leitura e a sua falha com "Tentar de novo".
 */
@Composable
fun ChecklistReportsScreen(state: ChecklistReportsState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PeriodFilter(state)
        state.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("reports-message"))
        }
        SectionTitle(ChecklistText.COMPLIANCE)
        Section(state.compliance, ChecklistText.NO_COMPLETED, "compliance-empty", state::retryCompliance) {
            ComplianceRows(it)
        }
        SectionTitle(ChecklistText.FAILED_ITEMS)
        Section(state.failed, ChecklistText.NO_FAILED, "failed-empty", state::retryFailed) { FailedRows(it) }
        SectionTitle(ChecklistText.ROOM_HISTORY)
        RoomHistory(state)
    }
}

@Composable
private fun PeriodFilter(state: ChecklistReportsState) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        DateField(
            value = state.from,
            onValueChange = { state.from = it },
            label = ChecklistText.FROM,
            modifier = Modifier.width(DATE_WIDTH).testTag("reports-from"),
        )
        DateField(
            value = state.to,
            onValueChange = { state.to = it },
            label = ChecklistText.TO,
            modifier = Modifier.width(DATE_WIDTH).testTag("reports-to"),
        )
        Button(onClick = state::apply, modifier = Modifier.testTag("reports-apply")) { Text(ChecklistText.APPLY) }
    }
    state.fromError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error-from"))
    }
    state.toError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error-to"))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
}

/** A falha com "Tentar de novo", o vazio, a leitura em voo ou as linhas. */
@Composable
private fun <T> Section(
    section: ReportSection<T>,
    emptyText: String,
    emptyTag: String,
    onRetry: () -> Unit,
    rows: @Composable (List<T>) -> Unit,
) {
    val error = section.error
    when {
        error != null -> ErrorState(error, onRetry = onRetry)
        section.empty -> EmptyState(emptyText, Modifier.testTag(emptyTag))
        section.loading && section.lines.isEmpty() -> LoadingState()
        section.lines.isNotEmpty() -> rows(section.lines)
    }
}

@Composable
private fun ComplianceRows(lines: List<ComplianceLine>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Header(
            ChecklistText.COLUMN_TEMPLATE to WIDE,
            ChecklistText.COLUMN_EXECUTIONS to 1f,
            ChecklistText.COLUMN_OK to 1f,
            ChecklistText.COLUMN_NOT_OK to 1f,
            ChecklistText.COLUMN_NOT_APPLICABLE to 1f,
            ChecklistText.COLUMN_COMPLIANCE to 2f,
        )
        lines.forEachIndexed { index, line ->
            ReportRow("compliance-row-$index") {
                Text(line.template, Modifier.weight(WIDE))
                Text(line.executions, Modifier.weight(1f))
                Text(line.ok, Modifier.weight(1f))
                Text(line.notOk, Modifier.weight(1f))
                Text(line.notApplicable, Modifier.weight(1f))
                Row(
                    Modifier.weight(2f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LinearProgressIndicator(
                        progress = { line.bar },
                        // Fronteira própria: a barra segue achável (e com a sua faixa) dentro da linha mesclada.
                        modifier =
                            Modifier
                                .width(BAR_WIDTH)
                                .testTag("compliance-bar-$index")
                                .semantics(mergeDescendants = true) {},
                    )
                    Text(line.rate)
                }
            }
        }
    }
}

@Composable
private fun FailedRows(lines: List<FailedLine>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Header(
            ChecklistText.COLUMN_ITEM to WIDE,
            ChecklistText.COLUMN_FAILURES to 1f,
            ChecklistText.COLUMN_FAILURE_RATE to 1f,
        )
        lines.forEachIndexed { index, line ->
            ReportRow("failed-row-$index") {
                Column(Modifier.weight(WIDE)) {
                    Text(line.item)
                    Text(line.template, style = MaterialTheme.typography.bodySmall)
                }
                Text(line.failures, Modifier.weight(1f))
                Text(line.rate, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RoomHistory(state: ChecklistReportsState) {
    if (!state.canChooseRoom) {
        Text(ChecklistText.NO_ROOMS_ACCESS)
        return
    }
    RoomChoices(state)
    if (state.room == null) {
        Text(ChecklistText.CHOOSE_ROOM)
        return
    }
    Section(state.history, ChecklistText.NO_ROOM_HISTORY, "history-empty", state::retryHistory) { lines ->
        HistoryRows(lines)
        if (state.historyHasMore) {
            OutlinedButton(
                onClick = state::loadMoreHistory,
                enabled = !state.history.loading,
                modifier = Modifier.testTag("history-more"),
            ) { Text(ChecklistText.MORE) }
        }
    }
}

@Composable
private fun RoomChoices(state: ChecklistReportsState) {
    val error = state.roomsError
    when {
        error != null -> {
            ErrorState(error, onRetry = state::retryRooms)
        }

        state.roomsLoading -> {
            LoadingState()
        }

        else -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(ChecklistText.ROOM, style = MaterialTheme.typography.labelLarge)
                FlowRow(Modifier.testTag("history-room"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.rooms.forEachIndexed { index, room ->
                        FilterChip(
                            selected = state.room == room,
                            onClick = { state.selectRoom(index) },
                            label = { Text(room.number) },
                            modifier = Modifier.testTag("history-room-$index"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryRows(lines: List<HistoryLine>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Header(
            ChecklistText.COLUMN_DATE to 2f,
            ChecklistText.COLUMN_TEMPLATE to WIDE,
            ChecklistText.COLUMN_SITUATION to 2f,
            ChecklistText.COLUMN_EXECUTOR to 2f,
            ChecklistText.COLUMN_COMPLIANCE to 1f,
        )
        lines.forEachIndexed { index, line ->
            ReportRow("history-row-$index") {
                Text(line.date, Modifier.weight(2f))
                Text(line.template, Modifier.weight(WIDE))
                Text(line.situation, Modifier.weight(2f))
                Text(line.executor, Modifier.weight(2f))
                Text(line.rate, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Header(vararg columns: Pair<String, Float>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        columns.forEach { (label, weight) ->
            Text(label, Modifier.weight(weight), fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ReportRow(
    tag: String,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(tag)
            .semantics(mergeDescendants = true) {}
            .border(1.dp, ZenyColors.Outline, MaterialTheme.shapes.small)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
