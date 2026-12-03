package com.zeny.desktop.app.folio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.ProviderRefundProblem
import com.zeny.desktop.design.input.MoneyField
import com.zeny.desktop.design.input.MoneyInput

private const val REASON_MAX = 200

/**
 * O diálogo "Devolver pelo provedor": o valor (fixo no cartão) e o motivo; depois do pedido, a situação relida e, no
 * estorno TEF, o prazo, o simulador do terminal e o resultado, com "Repetir o reporte" onde ele ficou retido.
 */
@Composable
internal fun ProviderRefundDialog(
    form: ProviderRefundState,
    onLeave: () -> Unit,
) {
    val row = form.payment
    WriteDialog(
        form,
        WriteDialogTexts("provider-refund", RefundRequestText.DIALOG_TITLE, "Pedir devolução"),
        onLeave,
        afterMessage = {
            OpenShiftButton(form.offersOpenShift, form::openShiftAndClose)
            form.statusText?.let { Text("Situação: $it", modifier = Modifier.testTag("provider-refund-status")) }
            form.result?.let { Text(it, modifier = Modifier.testTag("provider-refund-result")) }
            form.pollWarning?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("provider-refund-poll"))
            }
            form.deadline?.let { Text(it, modifier = Modifier.testTag("provider-refund-deadline")) }
            TefRefundPart(form)
            if (form.offersManualRefund) {
                OutlinedButton(onClick = form::manualRefund, modifier = Modifier.testTag("provider-refund-manual")) {
                    Text(RefundRequestText.MANUAL_REFUND)
                }
            }
        },
    ) {
        Text(listOf(row.date, row.method, row.amount).joinToString(" · "))
        form.refundable?.let { Text(it, modifier = Modifier.testTag("provider-refund-refundable")) }
        MoneyField(
            value = form.amount,
            onValueChange = { form.amount = it },
            label = "Valor",
            error = form.errors[ProviderRefundProblem.AMOUNT],
            modifier = Modifier.fillMaxWidth().testTag("provider-refund-amount"),
            enabled = !form.amountLocked,
        )
        val reasonError = form.errors[ProviderRefundProblem.REASON]
        OutlinedTextField(
            value = form.reason,
            onValueChange = { form.reason = it },
            label = { Text("Motivo") },
            isError = reasonError != null,
            supportingText = { Text(reasonError ?: "${form.reason.length}/$REASON_MAX") },
            enabled = !form.locked,
            modifier = Modifier.fillMaxWidth().testTag("provider-refund-reason"),
        )
    }
}

/** O estorno TEF: o simulador à espera da escolha, o reporte em curso, o resultado e "Repetir o reporte". */
@Composable
private fun TefRefundPart(form: ProviderRefundState) {
    form.tefPrompt?.let { prompt ->
        Text(
            "Simulador do terminal TEF — estorno de ${MoneyInput.format(prompt.amount)}",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.testTag("provider-refund-simulator"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = form::approveOnTerminal, modifier = Modifier.testTag("provider-refund-approve")) {
                Text("Aprovar")
            }
            OutlinedButton(onClick = form::declineOnTerminal, modifier = Modifier.testTag("provider-refund-decline")) {
                Text("Recusar")
            }
        }
    }
    if (form.tefRunning && form.tefPrompt == null) Text("Estorno no terminal em andamento…")
    form.tefResult?.let { Text(it, modifier = Modifier.testTag("provider-refund-tef-result")) }
    if (form.canRetryReport) {
        OutlinedButton(onClick = form::retryReport, modifier = Modifier.testTag("provider-refund-retry")) {
            Text("Repetir o reporte")
        }
    }
}
