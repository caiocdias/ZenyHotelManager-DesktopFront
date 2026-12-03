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
import com.zeny.desktop.app.folio.ProviderRefundDialog
import com.zeny.desktop.app.folio.TefCautionBody
import com.zeny.desktop.app.tef.TefOperationKind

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
                ItemActions(state, item, "$index-$position")
            }
            line.remaining?.let { Text(it, modifier = Modifier.testTag("settlement-remaining-$index")) }
        }
    }
    state.note?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("settlement-note"))
    }
    state.refundDialog?.let { ProviderRefundDialog(it, onLeave = state::closeRefund) }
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

/** A ação do item: capturar ou liberar no terminal TEF (com o simulador e o resultado) ou devolver pelo provedor. */
@Composable
private fun ItemActions(
    state: DepositSettlementState,
    item: SettlementItem,
    tag: String,
) {
    when (item) {
        is SettlementItem.Capture -> {
            TerminalAction(state, item, DepositSettlementText.CAPTURE_ON_TERMINAL, "settlement-capture-$tag") {
                state.captureOnTerminal(item)
            }
        }

        is SettlementItem.Release -> {
            TerminalAction(state, item, DepositSettlementText.RELEASE_ON_TERMINAL, "settlement-release-$tag") {
                state.releaseOnTerminal(item)
            }
        }

        is SettlementItem.Suggestion -> {
            OutlinedButton(
                onClick = { state.refund(item) },
                enabled = state.refundDialog == null && !state.busy,
                modifier = Modifier.testTag("settlement-refund-$tag"),
            ) { Text(DepositSettlementText.REFUND_BY_PROVIDER) }
        }
    }
}

/** A operação do terminal do item (o simulador, o reporte e o resultado) e, quando cabe, o botão que a inicia. */
@Composable
private fun TerminalAction(
    state: DepositSettlementState,
    item: SettlementItem,
    label: String,
    tag: String,
    onClick: () -> Unit,
) {
    val kind = if (item is SettlementItem.Capture) TefOperationKind.CAPTURE else TefOperationKind.RELEASE
    state.terminalRun(item)?.let { TefCautionBody(it, kind) }
    if (state.canActOnTerminal(item)) {
        OutlinedButton(onClick = onClick, modifier = Modifier.testTag(tag)) { Text(label) }
    }
}
