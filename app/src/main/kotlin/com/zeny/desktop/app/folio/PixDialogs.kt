package com.zeny.desktop.app.folio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.ReceiptRequestProblem
import com.zeny.desktop.design.input.MoneyField
import kotlinx.coroutines.launch
import java.awt.datatransfer.StringSelection

private val PIX_DIALOG_WIDTH = 560.dp

/**
 * "Pedir Pix": o valor, "Depósito (sinal)" e a "Validade (minutos)"; feito o pedido, a situação, a validade e o copia
 * e cola num campo só de leitura com "Copiar" (a área de transferência só no clique). Sem copia e cola, ou com o
 * pagamento em conferência, o texto explica. Com o turno fechado e o atalho, "Abrir turno" fecha o diálogo e leva ao
 * caixa. O lugar do QR Code é logo abaixo do copia e cola.
 */
@Composable
internal fun PixDialog(
    form: PixRequestState,
    onLeave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (form.closesOnEscape) onLeave() },
        modifier = Modifier.widthIn(max = PIX_DIALOG_WIDTH).testTag("pix-dialog"),
        title = { Text(PixText.TITLE) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (form.requested) PixResult(form) else PixFields(form)
                if (form.busy) Text("Enviando…")
                form.message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("pix-message"))
                }
                OpenShiftButton(form.offersOpenShift, form::openShiftAndClose)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onLeave,
                    enabled = !form.busy,
                    modifier = Modifier.testTag("pix-back"),
                ) { Text(if (form.requested || form.closeOnly) "Fechar" else "Voltar") }
                if (!form.requested && !form.closeOnly) {
                    Button(
                        onClick = form::confirm,
                        enabled = form.canConfirm,
                        modifier = Modifier.testTag("pix-submit"),
                    ) { Text(if (form.unconfirmed) "Tentar de novo" else PixText.SUBMIT) }
                }
            }
        },
    )
}

@Composable
private fun PixFields(form: PixRequestState) {
    MoneyField(
        value = form.amount,
        onValueChange = { form.amount = it },
        label = "Valor",
        error = form.errors[ReceiptRequestProblem.AMOUNT],
        modifier = Modifier.fillMaxWidth().testTag("pix-amount"),
        enabled = !form.locked,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = form.deposit,
            onCheckedChange = { form.deposit = it },
            enabled = !form.locked,
            modifier = Modifier.testTag("pix-deposit"),
        )
        Text("Depósito (sinal)")
    }
    val expiryError = form.errors[ReceiptRequestProblem.EXPIRY]
    OutlinedTextField(
        value = form.expiresInMinutes,
        onValueChange = { form.expiresInMinutes = it },
        label = { Text("Validade (minutos)") },
        singleLine = true,
        isError = expiryError != null,
        supportingText = expiryError?.let { { Text(it) } },
        enabled = !form.locked,
        modifier = Modifier.fillMaxWidth().testTag("pix-expiry"),
    )
}

@Composable
private fun PixResult(form: PixRequestState) {
    form.statusText?.let { Text("Situação: $it", modifier = Modifier.testTag("pix-status")) }
    form.chargeText?.let { Text("Cobrança: $it", modifier = Modifier.testTag("pix-charge")) }
    form.sendText?.let { Text("Envio: $it", modifier = Modifier.testTag("pix-send")) }
    form.expiresAtText?.let { Text("Validade: $it", modifier = Modifier.testTag("pix-expires")) }
    form.warning?.let { Text(it, modifier = Modifier.testTag("pix-warning")) }
    form.pollWarning?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("pix-poll-warning"))
    }
    form.copyAndPaste?.let { CopyAndPaste(form, it) }
}

/** O copia e cola num campo só de leitura e "Copiar"; o QR Code, desenhado em memória, fica logo abaixo. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CopyAndPaste(
    form: PixRequestState,
    text: String,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        value = text,
        onValueChange = {},
        readOnly = true,
        label = { Text("Copia e cola") },
        modifier = Modifier.fillMaxWidth().testTag("pix-copy-and-paste"),
    )
    OutlinedButton(
        onClick = {
            form.copy { copied ->
                scope.launch { clipboard.setClipEntry(ClipEntry(StringSelection(copied))) }
            }
        },
        modifier = Modifier.testTag("pix-copy"),
    ) { Text("Copiar") }
    form.copyNotice?.let { Text(it, modifier = Modifier.testTag("pix-copy-notice")) }
    PixQrCode(text)
}
