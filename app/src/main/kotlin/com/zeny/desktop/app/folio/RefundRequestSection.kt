package com.zeny.desktop.app.folio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * A seção "Pedidos de devolução" do painel da conta: só aparece com pedidos (ou com o aviso da leitura que falhou);
 * cada linha mostra o valor, a forma, a situação e a recusa em pt-BR, e um `UNALLOCATED` com permissão tem "Alocar".
 * Sem pedidos, a conta fica como era antes.
 */
@Composable
internal fun RefundRequestSection(state: RefundRequestsState) {
    if (state.rows.isEmpty() && state.error == null) return
    Text(
        RefundRequestText.SECTION,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp).testTag("refund-requests"),
    )
    state.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("refund-requests-error"))
        OutlinedButton(onClick = state::reload, modifier = Modifier.testTag("refund-requests-retry")) {
            Text("Tentar de novo")
        }
    }
    state.message?.let { Text(it, modifier = Modifier.testTag("refund-allocate-message")) }
    if (state.offersOpenShift) {
        OutlinedButton(onClick = state::openShift, modifier = Modifier.testTag("refund-allocate-open-shift")) {
            Text("Abrir turno")
        }
    }
    state.rows.forEachIndexed { index, row ->
        key(row.id) { RefundRequestLine(index, row, if (row.canAllocate) state else null) }
    }
}

/** Uma linha dos pedidos; com [onAllocate], o botão "Alocar" (desabilitado com a alocação em voo). */
@Composable
private fun RefundRequestLine(
    index: Int,
    row: RefundRequestRow,
    onAllocate: RefundRequestsState?,
) {
    FlowRow(
        Modifier.fillMaxWidth().testTag("refund-request-row-$index"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Valor: ${row.amount}")
        Text("Forma: ${row.method}")
        Text("Situação: ${row.status}")
        row.failure?.let { Text("Motivo da recusa: $it") }
        if (onAllocate != null) {
            TextButton(
                onClick = { onAllocate.allocate(row) },
                enabled = !onAllocate.allocating(row),
                modifier = Modifier.testTag("refund-allocate-$index"),
            ) {
                Text("Alocar")
            }
        }
    }
}
