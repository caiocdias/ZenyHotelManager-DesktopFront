package com.zeny.desktop.app.folio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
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
import com.zeny.desktop.core.facade.ReceiptRequestStatus

private val FILTERS: List<Pair<ReceiptRequestStatus?, String>> =
    listOf(
        null to "Todas",
        ReceiptRequestStatus.AWAITING_PAYMENT to "Aguardando pagamento",
        ReceiptRequestStatus.UNALLOCATED to "A alocar",
        ReceiptRequestStatus.RECORDED to "Registrado na conta",
    )

/**
 * A seção "Pedidos de recebimento" do painel da conta: o filtro por situação, as linhas (valor, sinal, forma,
 * terminal do cartão, situação, cobrança, pedido em e confirmado em; nunca o copia e cola), "Carregar mais" e, num
 * `UNALLOCATED` com permissão, "Alocar".
 */
@Composable
internal fun ReceiptRequestSection(state: ReceiptRequestsState) {
    Text(
        "Pedidos de recebimento",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp).testTag("pix-requests"),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FILTERS.forEach { (status, label) ->
            FilterChip(
                selected = state.filter == status,
                onClick = { state.filter = status },
                label = { Text(label) },
                modifier = Modifier.testTag("pix-filter-${status?.name ?: "ALL"}"),
            )
        }
    }
    state.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("pix-requests-error"))
        if (state.rows.isEmpty()) {
            OutlinedButton(onClick = state::reload, modifier = Modifier.testTag("pix-requests-retry")) {
                Text("Tentar de novo")
            }
        }
    }
    state.allocateMessage?.let { Text(it, modifier = Modifier.testTag("pix-allocate-message")) }
    if (state.showsReopenPath) Text("Use \"Reabrir conta\" no alto da conta.")
    if (state.offersOpenShift) {
        OutlinedButton(onClick = state::openShift, modifier = Modifier.testTag("pix-allocate-open-shift")) {
            Text("Abrir turno")
        }
    }
    if (state.loaded && state.error == null && state.rows.isEmpty()) Text("Nenhum pedido de recebimento nesta conta.")
    state.rows.forEachIndexed { index, row ->
        key(row.id) { ReceiptRequestLine(index, row, onAllocate = if (state.canAllocate(row)) state else null) }
    }
    if (state.hasMore) {
        OutlinedButton(
            onClick = state::loadMore,
            enabled = !state.loading,
            modifier = Modifier.testTag("pix-load-more"),
        ) {
            Text("Carregar mais")
        }
    }
}

/** Uma linha dos pedidos; com [onAllocate], o botão "Alocar" (desabilitado com a alocação em voo). */
@Composable
private fun ReceiptRequestLine(
    index: Int,
    row: ReceiptRequestRow,
    onAllocate: ReceiptRequestsState?,
) {
    FlowRow(
        Modifier.fillMaxWidth().testTag("pix-request-row-$index"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Valor: ${row.amount}")
        Text(if (row.deposit) "Sinal: sim" else "Sinal: não")
        Text("Forma: ${row.method}")
        row.terminal?.let { Text("Terminal: $it") }
        Text("Situação: ${row.status}")
        row.charge?.let { Text("Cobrança: $it") }
        Text("Pedido em: ${row.requestedAt}")
        row.confirmedAt?.let { Text("Confirmado em: $it") }
        if (onAllocate != null) {
            TextButton(
                onClick = { onAllocate.allocate(row) },
                enabled = !onAllocate.allocating(row),
                modifier = Modifier.testTag("pix-allocate-$index"),
            ) {
                Text("Alocar")
            }
        }
    }
}
