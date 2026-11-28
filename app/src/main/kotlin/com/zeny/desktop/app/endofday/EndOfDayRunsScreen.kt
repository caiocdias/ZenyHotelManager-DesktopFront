package com.zeny.desktop.app.endofday

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState

/**
 * A aba "Execuções": "Fechar o dia" (com a confirmação) e o aviso da escrita, a falha com "Tentar de novo" (só relê),
 * a lista das execuções (cada uma abre o detalhe), o vazio e "Carregar mais"; ao lado, a execução aberta com as
 * etapas, as pendências dela e, se ela falhou, "Retomar". Os botões de escrita ficam desabilitados com uma em voo.
 */
@Composable
internal fun EndOfDayRunsScreen(state: EndOfDayRunsState) {
    Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = state::askStart,
                enabled = !state.writing,
                modifier = Modifier.testTag("eod-start"),
            ) { Text(EndOfDayText.START) }
            state.writeMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("eod-write-error"))
            }
            state.error?.let { error ->
                Text(
                    error.userMessage,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("eod-error"),
                )
                Button(onClick = state::retry, modifier = Modifier.testTag("eod-retry")) { Text(EndOfDayText.RETRY) }
            }
            RunList(state)
        }
        if (state.openId != null) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .testTag("eod-run-detail"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RunDetail(state)
            }
        }
    }
    state.confirmation?.let { StartConfirmation(it, state) }
}

/** A confirmação de "Fechar o dia" com a data que vai ao servidor; "Cancelar" não envia nada. */
@Composable
private fun StartConfirmation(
    text: String,
    state: EndOfDayRunsState,
) {
    AlertDialog(
        onDismissRequest = state::cancelStart,
        modifier = Modifier.testTag("eod-confirm"),
        title = { Text(EndOfDayText.START) },
        text = { Text(text) },
        confirmButton = {
            Button(onClick = state::confirmStart, modifier = Modifier.testTag("eod-confirm-ok")) {
                Text(EndOfDayText.START)
            }
        },
        dismissButton = {
            TextButton(onClick = state::cancelStart, modifier = Modifier.testTag("eod-confirm-cancel")) {
                Text(EndOfDayText.CANCEL)
            }
        },
    )
}

@Composable
private fun RunList(state: EndOfDayRunsState) {
    val runs = state.runs
    when {
        runs == null -> {
            if (state.error == null) LoadingState()
        }

        runs.isEmpty() -> {
            Text(EndOfDayText.NO_RUNS, Modifier.testTag("eod-runs-empty"))
        }

        else -> {
            runs.forEachIndexed { index, run ->
                Item(run.text, Modifier.clickable { state.open(run.id) }.testTag("eod-run-$index"))
            }
        }
    }
    if (state.hasMore) {
        OutlinedButton(
            onClick = state::loadMore,
            enabled = !state.loading,
            modifier = Modifier.testTag("eod-runs-more"),
        ) { Text(EndOfDayText.LOAD_MORE) }
    }
}

@Composable
private fun RunDetail(state: EndOfDayRunsState) {
    val detail = state.detail
    OutlinedButton(onClick = state::closeDetail, modifier = Modifier.testTag("eod-run-detail-close")) {
        Text(EndOfDayText.CLOSE)
    }
    if (detail == null) {
        if (state.error == null) LoadingState()
        return
    }
    Text(detail.title, style = MaterialTheme.typography.titleMedium)
    if (state.canResume) {
        Button(onClick = state::resume, enabled = !state.writing, modifier = Modifier.testTag("eod-resume")) {
            Text(EndOfDayText.RESUME)
        }
    }
    Text(EndOfDayText.STEPS, style = MaterialTheme.typography.titleSmall)
    detail.steps.forEachIndexed { index, step -> Item(step, Modifier.testTag("eod-step-$index")) }
    Text(EndOfDayText.RUN_ISSUES, style = MaterialTheme.typography.titleSmall)
    if (detail.issues.isEmpty()) {
        Text(EndOfDayText.NO_ISSUES, Modifier.testTag("eod-issues-empty"))
    } else {
        detail.issues.forEachIndexed { index, issue -> Item(issue.text, Modifier.testTag("eod-issue-$index")) }
    }
    if (detail.issuesHasMore) {
        OutlinedButton(onClick = state::loadMoreIssues, modifier = Modifier.testTag("eod-issues-more")) {
            Text(EndOfDayText.LOAD_MORE)
        }
    }
}

@Composable
private fun Item(
    text: String,
    modifier: Modifier,
) {
    Text(
        text,
        modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .padding(8.dp),
    )
}
