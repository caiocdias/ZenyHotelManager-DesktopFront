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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.tef.TefOperationKind
import com.zeny.desktop.design.input.MoneyField
import com.zeny.desktop.design.input.MoneyInput

private val TEF_CAUTION_DIALOG_WIDTH = 560.dp

/**
 * "Caução TEF": o único campo de texto é o valor (ADR 0017). Feito o pedido, o simulador do terminal ("Aprovar" ou
 * "Recusar") e depois o resultado em pt-BR, com "Repetir o reporte" onde a operação ficou retida.
 */
@Composable
internal fun CardAuthorizationTefDialog(
    form: CardAuthorizationTefRequestState,
    onLeave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (form.closesOnEscape) onLeave() },
        modifier = Modifier.widthIn(max = TEF_CAUTION_DIALOG_WIDTH).testTag("card-authorization-tef-dialog"),
        title = { Text(CardAuthorizationText.REQUEST_TEF) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (form.requested) {
                    TefCautionBody(form.operation, TefOperationKind.PRE_AUTHORIZATION)
                } else {
                    MoneyField(
                        value = form.amount,
                        onValueChange = { form.amount = it },
                        label = "Valor",
                        modifier = Modifier.fillMaxWidth().testTag("card-authorization-tef-amount"),
                        enabled = !form.locked,
                    )
                }
                TefCautionMessages(form, "card-authorization-tef")
            }
        },
        confirmButton = {
            TefCautionButtons(form, "card-authorization-tef", "Pedir", form.requested, onLeave)
        },
    )
}

/** "Capturar" de uma linha TEF: o único campo de texto é o valor, com o da caução. */
@Composable
internal fun CardAuthorizationTefCaptureDialog(
    form: CardAuthorizationTefCaptureState,
    onLeave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (form.closesOnEscape) onLeave() },
        modifier = Modifier.widthIn(max = TEF_CAUTION_DIALOG_WIDTH).testTag("card-authorization-tef-capture-dialog"),
        title = { Text("Capturar a caução") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (form.requested) {
                    TefCautionBody(form.operation, TefOperationKind.CAPTURE)
                } else {
                    MoneyField(
                        value = form.amount,
                        onValueChange = { form.amount = it },
                        label = "Valor a capturar",
                        error = form.amountError,
                        modifier = Modifier.fillMaxWidth().testTag("card-authorization-tef-capture-amount"),
                        enabled = !form.locked,
                    )
                }
                TefCautionMessages(form, "card-authorization-tef-capture")
                OpenShiftButton(form.offersOpenShift, form::openShiftAndClose)
            }
        },
        confirmButton = {
            TefCautionButtons(form, "card-authorization-tef-capture", "Capturar", form.requested, onLeave)
        },
    )
}

/** "Liberar" de uma linha TEF: só a pergunta e dois botões, sem campo de texto. */
@Composable
internal fun CardAuthorizationTefReleaseDialog(
    form: CardAuthorizationTefReleaseState,
    onLeave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (form.closesOnEscape) onLeave() },
        modifier = Modifier.widthIn(max = TEF_CAUTION_DIALOG_WIDTH).testTag("card-authorization-tef-release-dialog"),
        title = { Text("Liberar a caução") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (form.requested) {
                    TefCautionBody(form.operation, TefOperationKind.RELEASE)
                } else {
                    Text(form.text, modifier = Modifier.testTag("card-authorization-tef-release-text"))
                }
                TefCautionMessages(form, "card-authorization-tef-release")
            }
        },
        confirmButton = {
            TefCautionButtons(form, "card-authorization-tef-release", "Liberar", form.requested, onLeave)
        },
    )
}

/** O simulador à espera da escolha, o reporte em curso ou o resultado da operação. */
@Composable
internal fun TefCautionBody(
    run: TefCautionRun,
    kind: TefOperationKind,
) {
    run.prompt?.let { prompt ->
        Text(
            "Simulador do terminal TEF — ${CardAuthorizationText.prompt(kind)} ${MoneyInput.format(prompt.amount)}",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.testTag("tef-simulator"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = run::approve, modifier = Modifier.testTag("tef-approve")) { Text("Aprovar") }
            OutlinedButton(onClick = run::decline, modifier = Modifier.testTag("tef-decline")) { Text("Recusar") }
        }
    }
    run.progressText?.let { Text(it, modifier = Modifier.testTag("tef-reporting")) }
    run.resultText?.let { Text(it, modifier = Modifier.testTag("tef-result")) }
    run.cardLine?.let { Text(it, modifier = Modifier.testTag("tef-card")) }
    if (run.canRetry) {
        Button(onClick = run::retryReport, modifier = Modifier.testTag("tef-retry")) { Text("Repetir o reporte") }
    }
}

@Composable
private fun TefCautionMessages(
    form: FolioWriteForm,
    tag: String,
) {
    if (form.busy) Text("Enviando…")
    form.message?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-message"))
    }
}

@Composable
private fun TefCautionButtons(
    form: FolioWriteForm,
    tag: String,
    submitLabel: String,
    requested: Boolean,
    onLeave: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = onLeave,
            enabled = !form.busy,
            modifier = Modifier.testTag("$tag-back"),
        ) { Text(if (requested || form.closeOnly) "Fechar" else "Voltar") }
        if (!requested && !form.closeOnly) {
            Button(
                onClick = form::confirm,
                enabled = form.canConfirm,
                modifier = Modifier.testTag("$tag-submit"),
            ) { Text(if (form.unconfirmed) "Tentar de novo" else submitLabel) }
        }
    }
}
