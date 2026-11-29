package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState

private const val TAG = "fnrh-domains"

/** A aba "Domínios": a escolha do domínio, os rótulos dos valores e "Atualizar do Serpro" com a contagem. */
@Composable
internal fun FnrhDomainsScreen(state: FnrhDomainsState) {
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.canRefresh) {
            Button(onClick = state::refresh, enabled = !state.refreshing, modifier = Modifier.testTag("$TAG-refresh")) {
                Text(FnrhText.REFRESH_DOMAINS)
            }
        }
        state.message?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("$TAG-message"),
            )
        }
        state.counts.forEachIndexed { index, text -> Text(text, modifier = Modifier.testTag("$TAG-count-$index")) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.domains.forEach {
                FilterChip(
                    selected = state.selected == it.apiName,
                    onClick = { state.choose(it.apiName) },
                    label = { Text(it.label) },
                    modifier = Modifier.testTag("$TAG-domain-${it.apiName}"),
                )
            }
        }
        if (!state.canRead) Text(FnrhText.DOMAINS_NO_READ, modifier = Modifier.testTag("$TAG-no-read"))
        state.error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("$TAG-error"),
            )
        }
        if (state.loading) LoadingState()
        state.values.forEachIndexed { index, label -> Text(label, modifier = Modifier.testTag("$TAG-value-$index")) }
    }
}
