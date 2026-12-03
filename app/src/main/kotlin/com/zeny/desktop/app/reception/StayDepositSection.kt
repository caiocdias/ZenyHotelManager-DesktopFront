package com.zeny.desktop.app.reception

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.folio.TefCautionBody
import com.zeny.desktop.app.tef.TefOperationKind
import com.zeny.desktop.core.facade.StayDepositMode
import com.zeny.desktop.design.input.MoneyField

private const val OPTION_TITLE = "Caução no terminal"
private const val NO_TERMINAL_TEXT = "Nenhum terminal disponível. Desmarque a caução para continuar sem ela."

/**
 * O bloco "Caução no terminal" do check-in e do walk-in: a caixa, o modo e o terminal (escolhas, não texto) e o valor,
 * o único campo de texto (ADR 0017). Sem a opção disponível, não desenha nada. [locked] trava as entradas (envio em
 * andamento ou check-in feito). Nenhum controle de Pix.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StayDepositSection(
    option: StayDepositOptionState,
    locked: Boolean,
) {
    if (!option.available) return
    Text(OPTION_TITLE, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = option.enabled,
            onCheckedChange = { option.enabled = it },
            enabled = !locked,
            modifier = Modifier.testTag("stay-deposit-enabled"),
        )
        Text(OPTION_TITLE)
    }
    if (!option.enabled) return
    if (option.modes.size > 1 || (option.modes.isNotEmpty() && option.mode == null)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            option.modes.forEach { mode ->
                FilterChip(
                    selected = option.mode == mode,
                    onClick = { option.mode = mode },
                    label = { Text(modeLabel(mode)) },
                    enabled = !locked,
                    modifier = Modifier.testTag("stay-deposit-mode-$mode"),
                )
            }
        }
    }
    if (option.modes.isEmpty()) {
        Text(NO_TERMINAL_TEXT, modifier = Modifier.testTag("stay-deposit-none"))
    }
    if (option.mode == StayDepositMode.SMART_POS && option.terminals.size > 1) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            option.terminals.forEachIndexed { index, terminal ->
                FilterChip(
                    selected = option.terminal == terminal,
                    onClick = { option.terminal = terminal },
                    label = { Text(terminal) },
                    enabled = !locked,
                    modifier = Modifier.testTag("stay-deposit-terminal-$index"),
                )
            }
        }
    }
    option.terminalError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("stay-deposit-terminal-error"))
    }
    MoneyField(
        value = option.amount,
        onValueChange = { option.amount = it },
        label = "Valor da caução",
        error = option.amountError,
        modifier = Modifier.fillMaxWidth().testTag("stay-deposit-amount"),
        enabled = !locked,
    )
    option.depositError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("stay-deposit-error"))
    }
}

private fun modeLabel(mode: StayDepositMode) =
    when (mode) {
        StayDepositMode.SMART_POS -> "Smart POS"
        StayDepositMode.TEF -> "TEF"
    }

/** O acompanhamento depois do check-in ou do walk-in: a situação (Smart POS) ou o TEF (simulador e resultado). */
@Composable
fun StayDepositFollowUp(state: StayDepositFollowUpState) {
    Text(OPTION_TITLE, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
    state.situationText?.let { Text(it, modifier = Modifier.testTag("stay-deposit-situation")) }
    state.guidance.forEach { Text(it) }
    state.notice?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("stay-deposit-notice"))
    }
    state.closeWarning?.let { Text(it, modifier = Modifier.testTag("stay-deposit-close-warning")) }
    state.tef?.let { TefCautionBody(it, TefOperationKind.PRE_AUTHORIZATION) }
}
