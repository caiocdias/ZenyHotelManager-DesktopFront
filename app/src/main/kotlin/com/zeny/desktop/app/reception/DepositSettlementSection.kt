package com.zeny.desktop.app.reception

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * O passo do acerto da caução no assistente de check-out: o aviso, o "aguardando", as contas com as capturas, as
 * liberações e as sugestões (com a situação ao vivo) e o que resta, o late já lançado com "Repetir", a recusa e
 * "Acertar a caução". Nenhum id nem código cru; nenhum dado do cartão.
 */
@Composable
fun DepositSettlementSection(state: DepositSettlementState) {
    Text(
        DepositSettlementText.TITLE,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = 8.dp),
    )
    Text(state.warning, modifier = Modifier.testTag("settlement-warning"))
    state.waiting?.forEachIndexed { index, line ->
        Text(line, modifier = Modifier.testTag("settlement-waiting-$index"))
    }
    state.lines.forEachIndexed { index, line ->
        Column(Modifier.testTag("settlement-line-$index"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Conta ${line.number}")
            line.items.forEachIndexed { position, item ->
                Text(item.text, modifier = Modifier.testTag("settlement-item-$index-$position"))
            }
            line.remaining?.let { Text(it, modifier = Modifier.testTag("settlement-remaining-$index")) }
        }
    }
    state.postedFee?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("settlement-late-posted"))
    }
    if (state.busy) Text("Enviando…")
    state.message?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("settlement-message"))
    }
    state.blockedReason?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("settlement-blocked"))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.offersOpenShift) {
            OutlinedButton(onClick = state::openShift, modifier = Modifier.testTag("settlement-open-shift")) {
                Text("Abrir turno")
            }
        }
        state.retryLabel?.let {
            OutlinedButton(
                onClick = state::retryWithPostedFee,
                enabled = !state.busy,
                modifier = Modifier.testTag("settlement-retry-posted"),
            ) { Text(it) }
        }
        if (state.canSettle || state.busy) {
            Button(
                onClick = state::settle,
                enabled = state.canSettle,
                modifier = Modifier.testTag("settlement-settle"),
            ) { Text(state.settleLabel) }
        }
    }
}
