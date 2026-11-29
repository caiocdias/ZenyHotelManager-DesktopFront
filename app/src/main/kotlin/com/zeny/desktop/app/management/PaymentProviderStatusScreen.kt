package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState

private const val TAG = "payment-status"

/** A aba "Status": configurado, ligado, ambiente, as últimas chamadas e as contagens dos pedidos por situação. */
@Composable
internal fun PaymentProviderStatusScreen(state: PaymentProviderStatusState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ProviderChoice(
            tag = TAG,
            code = state.code,
            otherCode = state.otherCode,
            onOtherCode = { state.otherCode = it },
            codeError = state.codeError,
            onSelect = state::select,
            onOpenOther = state::openOther,
        )
        OutlinedButton(onClick = state::refresh, modifier = Modifier.testTag("$TAG-refresh")) {
            Text(PaymentProvidersText.REFRESH)
        }
        val error = state.error
        val notFound = state.notFound
        val panel = state.status
        when {
            state.loading -> {
                LoadingState()
            }

            error != null -> {
                Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error"))
                Button(onClick = state::refresh, modifier = Modifier.testTag("$TAG-retry")) {
                    Text(PaymentProvidersText.REFRESH)
                }
            }

            notFound != null -> {
                Text(PaymentProvidersText.NOT_FOUND_TITLE, modifier = Modifier.testTag("$TAG-not-found"))
                Text(notFound, modifier = Modifier.testTag("$TAG-not-found-detail"))
            }

            panel != null -> {
                StatusPanel(panel)
            }
        }
    }
}

@Composable
private fun StatusPanel(panel: PaymentStatusPanel) {
    Text(panel.integration, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("$TAG-state"))
    Text("${PaymentProvidersText.ENVIRONMENT}: ${panel.environment}", modifier = Modifier.testTag("$TAG-environment"))
    panel.calls.forEachIndexed { index, line -> Text(line, modifier = Modifier.testTag("$TAG-call-$index")) }
    panel.counts.forEachIndexed { index, line -> Text(line, modifier = Modifier.testTag("$TAG-count-$index")) }
}
