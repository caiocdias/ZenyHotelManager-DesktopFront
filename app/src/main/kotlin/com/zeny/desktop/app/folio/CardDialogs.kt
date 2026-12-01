package com.zeny.desktop.app.folio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.facade.CardReceiptProblem
import com.zeny.desktop.design.input.MoneyField

private val CARD_DIALOG_WIDTH = 560.dp

/**
 * "Cartão no terminal": o valor, "Crédito" ou "Débito", o terminal (escolha entre os apelidos do servidor) e
 * "Depósito (sinal)"; o único campo de texto é o valor (ADR 0017). Feito o pedido, a situação em pt-BR e, só onde é
 * seguro, "Pedir de novo". Com o turno fechado e o atalho, "Abrir turno" fecha o diálogo e leva ao caixa.
 */
@Composable
internal fun CardDialog(
    form: CardRequestState,
    onLeave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (form.closesOnEscape) onLeave() },
        modifier = Modifier.widthIn(max = CARD_DIALOG_WIDTH).testTag("card-dialog"),
        title = { Text(CardText.TITLE) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (form.requested) CardResult(form) else CardFields(form)
                if (form.busy) Text("Enviando…")
                form.message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("card-message"))
                }
                OpenShiftButton(form.offersOpenShift, form::openShiftAndClose)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onLeave,
                    enabled = !form.busy,
                    modifier = Modifier.testTag("card-back"),
                ) { Text(if (form.requested || form.closeOnly) "Fechar" else "Voltar") }
                if (form.canAskAgain) {
                    Button(onClick = form::askAgain, modifier = Modifier.testTag("card-ask-again")) {
                        Text("Pedir de novo")
                    }
                }
                if (!form.requested && !form.closeOnly) {
                    Button(
                        onClick = form::confirm,
                        enabled = form.canConfirm,
                        modifier = Modifier.testTag("card-submit"),
                    ) { Text(if (form.unconfirmed) "Tentar de novo" else "Pedir") }
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardFields(form: CardRequestState) {
    MoneyField(
        value = form.amount,
        onValueChange = { form.amount = it },
        label = "Valor",
        error = form.errors[CardReceiptProblem.AMOUNT],
        modifier = Modifier.fillMaxWidth().testTag("card-amount"),
        enabled = !form.locked,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(CardMethod.CREDIT to "Crédito", CardMethod.DEBIT to "Débito").forEach { (method, label) ->
            FilterChip(
                selected = form.method == method,
                onClick = { form.method = method },
                label = { Text(label) },
                enabled = !form.locked,
                modifier = Modifier.testTag("card-method-${method.name.lowercase()}"),
            )
        }
    }
    Text("Terminal", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        form.terminals.forEachIndexed { index, terminal ->
            FilterChip(
                selected = form.terminal == terminal,
                onClick = { form.terminal = terminal },
                label = { Text(terminal) },
                enabled = !form.locked,
                modifier = Modifier.testTag("card-terminal-$index"),
            )
        }
    }
    form.errors[CardReceiptProblem.TERMINAL]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("card-terminal-error"))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = form.deposit,
            onCheckedChange = { form.deposit = it },
            enabled = !form.locked,
            modifier = Modifier.testTag("card-deposit"),
        )
        Text("Depósito (sinal)")
    }
}

@Composable
private fun CardResult(form: CardRequestState) {
    form.situationText?.let { Text(it, modifier = Modifier.testTag("card-situation")) }
    form.verificationText?.let { Text("Verificação: $it", modifier = Modifier.testTag("card-verification")) }
    form.pollWarning?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("card-poll-warning"))
    }
}
