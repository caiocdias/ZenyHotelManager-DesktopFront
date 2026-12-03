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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.CardReceiptProblem
import com.zeny.desktop.design.input.MoneyField

private val DIALOG_WIDTH = 560.dp

/**
 * "Caução no terminal": o valor e o terminal (escolha entre os apelidos do servidor); o único campo de texto é o valor
 * (ADR 0017). Feito o pedido, a situação em pt-BR e o que fazer, até o usuário fechar.
 */
@Composable
internal fun CardAuthorizationDialog(
    form: CardAuthorizationRequestState,
    onLeave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (form.closesOnEscape) onLeave() },
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("card-authorization-dialog"),
        title = { Text(CardAuthorizationText.REQUEST) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (form.requested) AuthorizationResult(form) else AuthorizationFields(form)
                if (form.busy) Text("Enviando…")
                form.message?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("card-authorization-message"),
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onLeave,
                    enabled = !form.busy,
                    modifier = Modifier.testTag("card-authorization-back"),
                ) { Text(if (form.requested || form.closeOnly) "Fechar" else "Voltar") }
                if (!form.requested && !form.closeOnly) {
                    Button(
                        onClick = form::confirm,
                        enabled = form.canConfirm,
                        modifier = Modifier.testTag("card-authorization-submit"),
                    ) { Text(if (form.unconfirmed) "Tentar de novo" else "Pedir") }
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthorizationFields(form: CardAuthorizationRequestState) {
    MoneyField(
        value = form.amount,
        onValueChange = { form.amount = it },
        label = "Valor",
        error = form.errors[CardReceiptProblem.AMOUNT],
        modifier = Modifier.fillMaxWidth().testTag("card-authorization-amount"),
        enabled = !form.locked,
    )
    Text("Terminal", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        form.terminals.forEachIndexed { index, terminal ->
            FilterChip(
                selected = form.terminal == terminal,
                onClick = { form.terminal = terminal },
                label = { Text(terminal) },
                enabled = !form.locked,
                modifier = Modifier.testTag("card-authorization-terminal-$index"),
            )
        }
    }
    form.errors[CardReceiptProblem.TERMINAL]?.let {
        Text(
            it,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("card-authorization-terminal-error"),
        )
    }
}

@Composable
private fun AuthorizationResult(form: CardAuthorizationRequestState) {
    form.situationText?.let { Text(it, modifier = Modifier.testTag("card-authorization-situation")) }
    form.guidance.forEach { Text(it) }
    form.pollWarning?.let {
        Text(
            it,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("card-authorization-poll-warning"),
        )
    }
}

/**
 * "Capturar": o único campo é o valor (ADR 0017), preenchido com o valor da caução. Feito o pedido, a situação do
 * pagamento em pt-BR até o usuário fechar. Com o turno fechado e o atalho, "Abrir turno" fecha o diálogo e leva ao
 * caixa.
 */
@Composable
internal fun CardAuthorizationCaptureDialog(
    form: CardAuthorizationCaptureState,
    onLeave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (form.closesOnEscape) onLeave() },
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("card-authorization-capture-dialog"),
        title = { Text("Capturar a caução") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (form.requested) {
                    form.situationText?.let {
                        Text(it, modifier = Modifier.testTag("card-authorization-capture-situation"))
                    }
                    form.pollWarning?.let {
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("card-authorization-capture-poll-warning"),
                        )
                    }
                } else {
                    MoneyField(
                        value = form.amount,
                        onValueChange = { form.amount = it },
                        label = "Valor a capturar",
                        error = form.amountError,
                        modifier = Modifier.fillMaxWidth().testTag("card-authorization-capture-amount"),
                        enabled = !form.locked,
                    )
                }
                if (form.busy) Text("Enviando…")
                form.message?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("card-authorization-capture-message"),
                    )
                }
                OpenShiftButton(form.offersOpenShift, form::openShiftAndClose)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onLeave,
                    enabled = !form.busy,
                    modifier = Modifier.testTag("card-authorization-capture-back"),
                ) { Text(if (form.requested || form.closeOnly) "Fechar" else "Voltar") }
                if (!form.requested && !form.closeOnly) {
                    Button(
                        onClick = form::confirm,
                        enabled = form.canConfirm,
                        modifier = Modifier.testTag("card-authorization-capture-submit"),
                    ) { Text(if (form.unconfirmed) "Tentar de novo" else "Capturar") }
                }
            }
        },
    )
}

/** "Liberar": só a pergunta e dois botões, sem campo de texto. */
@Composable
internal fun CardAuthorizationReleaseDialog(
    form: CardAuthorizationReleaseState,
    onLeave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (form.closesOnEscape) onLeave() },
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("card-authorization-release-dialog"),
        title = { Text("Liberar a caução") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(form.text, modifier = Modifier.testTag("card-authorization-release-text"))
                if (form.busy) Text("Enviando…")
                form.message?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("card-authorization-release-message"),
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onLeave,
                    enabled = !form.busy,
                    modifier = Modifier.testTag("card-authorization-release-back"),
                ) { Text(if (form.closeOnly) "Fechar" else "Voltar") }
                if (!form.closeOnly) {
                    Button(
                        onClick = form::confirm,
                        enabled = form.canConfirm,
                        modifier = Modifier.testTag("card-authorization-release-submit"),
                    ) { Text(if (form.unconfirmed) "Tentar de novo" else "Liberar") }
                }
            }
        },
    )
}
