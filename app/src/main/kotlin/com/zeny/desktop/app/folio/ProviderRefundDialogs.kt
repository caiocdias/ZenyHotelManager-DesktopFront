package com.zeny.desktop.app.folio

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.zeny.desktop.core.facade.ProviderRefundProblem
import com.zeny.desktop.design.input.MoneyField

private const val REASON_MAX = 200

/** O diálogo "Devolver pelo provedor": o valor e o motivo; depois do pedido, a situação relida. */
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
            enabled = !form.locked,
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
