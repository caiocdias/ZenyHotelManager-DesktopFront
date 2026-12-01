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
import com.zeny.desktop.design.input.MoneyInput

private val TEF_DIALOG_WIDTH = 560.dp

/**
 * "Cartão TEF": o valor, "Crédito" ou "Débito" e "Depósito (sinal)"; o único campo de texto é o valor (ADR 0017).
 * Feito o pedido, o simulador do terminal ("Aprovar" ou "Recusar") e depois o resultado em pt-BR, com "Repetir o
 * reporte" onde a venda ficou retida e nenhum reporte corre.
 */
@Composable
internal fun TefDialog(
    form: TefRequestState,
    onLeave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (form.closesOnEscape) onLeave() },
        modifier = Modifier.widthIn(max = TEF_DIALOG_WIDTH).testTag("tef-dialog"),
        title = { Text(CardText.TEF_TITLE) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (form.requested) TefSaleBody(form) else TefFields(form)
                if (form.busy) Text("Enviando…")
                form.message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("tef-message"))
                }
                OpenShiftButton(form.offersOpenShift, form::openShiftAndClose)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onLeave,
                    enabled = !form.busy,
                    modifier = Modifier.testTag("tef-back"),
                ) { Text(if (form.requested || form.closeOnly) "Fechar" else "Voltar") }
                if (!form.requested && !form.closeOnly) {
                    Button(
                        onClick = form::confirm,
                        enabled = form.canConfirm,
                        modifier = Modifier.testTag("tef-submit"),
                    ) { Text(if (form.unconfirmed) "Tentar de novo" else "Pedir") }
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TefFields(form: TefRequestState) {
    MoneyField(
        value = form.amount,
        onValueChange = { form.amount = it },
        label = "Valor",
        error = form.errors[CardReceiptProblem.AMOUNT],
        modifier = Modifier.fillMaxWidth().testTag("tef-amount"),
        enabled = !form.locked,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(CardMethod.CREDIT to "Crédito", CardMethod.DEBIT to "Débito").forEach { (method, label) ->
            FilterChip(
                selected = form.method == method,
                onClick = { form.method = method },
                label = { Text(label) },
                enabled = !form.locked,
                modifier = Modifier.testTag("tef-method-${method.name.lowercase()}"),
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = form.deposit,
            onCheckedChange = { form.deposit = it },
            enabled = !form.locked,
            modifier = Modifier.testTag("tef-deposit"),
        )
        Text("Depósito (sinal)")
    }
}

/** O simulador à espera da escolha, o reporte em curso ou o resultado da venda. */
@Composable
private fun TefSaleBody(form: TefRequestState) {
    form.prompt?.let { sale ->
        Text(
            "Simulador do terminal TEF — ${MoneyInput.format(sale.amount)}",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.testTag("tef-simulator"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = form::approve, modifier = Modifier.testTag("tef-approve")) { Text("Aprovar") }
            OutlinedButton(onClick = form::decline, modifier = Modifier.testTag("tef-decline")) { Text("Recusar") }
        }
    }
    if (form.prompt == null && form.reporting) {
        Text(CardText.TEF_REPORTING, modifier = Modifier.testTag("tef-reporting"))
    }
    form.resultText?.let { Text(it, modifier = Modifier.testTag("tef-result")) }
    form.cardLine?.let { Text(it, modifier = Modifier.testTag("tef-card")) }
    if (form.canRetry) {
        Button(onClick = form::retryReport, modifier = Modifier.testTag("tef-retry")) { Text("Repetir o reporte") }
    }
}
