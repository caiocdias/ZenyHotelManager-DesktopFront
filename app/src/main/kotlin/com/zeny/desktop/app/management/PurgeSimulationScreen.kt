package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState

private const val TAG = "purge"

/** A seção "Expurgo de dados sensíveis": o state nasce com a porta e a sessão da casca e fecha ao sair da seção. */
@Composable
internal fun PurgeSimulationSection(
    source: PurgeSimulationSource,
    sessionId: String,
) {
    val scope = rememberCoroutineScope()
    val state = remember(source, sessionId) { PurgeSimulationState(source, scope) }
    DisposableEffect(state) { onDispose { state.close() } }
    PurgeSimulationScreen(state)
}

/** O aviso, o quadro da simulação (modo, prazo, teto, corte e as seis contagens) e "Simular de novo". */
@Composable
internal fun PurgeSimulationScreen(state: PurgeSimulationState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(PurgeSimulationText.TITLE, style = MaterialTheme.typography.titleMedium)
        Text(PurgeSimulationText.NOTICE)
        Text(PurgeSimulationText.NOTE, style = MaterialTheme.typography.bodySmall)
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error"))
            if (state.retryable) {
                OutlinedButton(
                    onClick = state::simulate,
                    enabled = !state.loading,
                    modifier = Modifier.testTag("$TAG-retry"),
                ) { Text(PurgeSimulationText.RETRY) }
            }
        }
        state.view?.let { View(it) }
        if (state.loading) LoadingState()
        Button(onClick = state::simulate, enabled = !state.loading, modifier = Modifier.testTag("$TAG-again")) {
            Text(PurgeSimulationText.SIMULATE_AGAIN)
        }
    }
}

@Composable
private fun View(view: PurgeView) {
    Line(PurgeSimulationText.MODE, view.mode, "$TAG-mode")
    Line(PurgeSimulationText.RETENTION, view.retention, "$TAG-retention")
    Line(PurgeSimulationText.CAP, view.cap, "$TAG-cap")
    Line(PurgeSimulationText.CUTOFF, view.cutoff, "$TAG-cutoff")
    HorizontalDivider()
    view.counts.forEach { count ->
        Column(Modifier.testTag("$TAG-count-${count.key}")) {
            Text("${count.label}: ${count.value}", style = MaterialTheme.typography.titleSmall)
            Text(count.explanation, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Line(
    label: String,
    value: String,
    tag: String,
) {
    Column(Modifier.testTag(tag)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Text(value)
    }
}
