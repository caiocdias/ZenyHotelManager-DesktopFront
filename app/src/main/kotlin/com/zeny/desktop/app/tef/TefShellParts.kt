package com.zeny.desktop.app.tef

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** O botão da casca que abre "Terminal TEF desta estação"; só existe com o simulador ligado. */
@Composable
fun TefStationMenu() {
    val desk = LocalTefDesk.current?.takeIf { it.station.simulatorEnabled } ?: return
    var open by remember(desk) { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag("tef-station-open")) {
        Text(TefStationState.TITLE)
    }
    if (open) {
        val state = remember(desk) { TefStationState(desk.station) }
        TefStationDialog(state, onClose = { open = false })
    }
}

/**
 * O aviso, uma venda por vez, das vendas que a abertura do app achou interrompidas: a desfeita com "Entendi", a
 * deixada para conferência com "Conferido" (que a tira do diário). Só valor e terminal; nunca dados do cartão.
 */
@Composable
fun TefRecoveryNotices() {
    val desk = LocalTefDesk.current ?: return
    val sale = desk.notices.firstOrNull() ?: return
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.testTag("tef-notice"),
        title = { Text("Venda no cartão interrompida") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(sale.noticeText(), modifier = Modifier.testTag("tef-notice-text"))
            }
        },
        confirmButton = {
            Button(onClick = { desk.dismiss(sale) }, modifier = Modifier.testTag("tef-notice-ack")) {
                Text(if (sale.undone) "Entendi" else "Conferido")
            }
        },
    )
}
