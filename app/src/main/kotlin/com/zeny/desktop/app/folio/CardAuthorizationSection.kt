package com.zeny.desktop.app.folio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.CardAuthorization

private const val DASH = "—"

/** O que a linha da caução pode fazer: onde "Capturar" e "Liberar" valem e o que cada um chama com o id. */
internal class CardAuthorizationRowActions(
    val canCapture: (CardAuthorization) -> Boolean,
    val canRelease: (CardAuthorization) -> Boolean,
    val onCapture: (String) -> Unit,
    val onRelease: (String) -> Unit,
    val hint: (CardAuthorization) -> String? = { null },
) {
    companion object {
        /** Sem ação nenhuma na linha. */
        val NONE = CardAuthorizationRowActions({ false }, { false }, {}, {})
    }
}

/**
 * A seção "Cauções integradas" do painel da conta: só aparece com caução na lista ou com a ação de pedir disponível.
 * Cada linha mostra modo, situação, valor, capturado, liberado, validade, bandeira e 4 últimos, terminal e o que
 * fazer (no Smart POS, o envio ao terminal, a conciliação e a liberação). Nunca NSU nem código de autorização.
 * [onRequest] é o "Caução no terminal" e [onRequestTef] o "Caução TEF"; sem eles (ação indisponível), o botão não
 * aparece. "Capturar" e "Liberar"
 * aparecem na linha onde [rowActions] diz que valem, e chamam os avisos dele com o id da caução.
 */
@Composable
internal fun CardAuthorizationSection(
    state: CardAuthorizationsState,
    onRequest: (() -> Unit)?,
    onRequestTef: (() -> Unit)? = null,
    rowActions: CardAuthorizationRowActions = CardAuthorizationRowActions.NONE,
) {
    if (!state.visible) return
    Text(
        CardAuthorizationText.TITLE,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp).testTag("card-authorizations"),
    )
    onRequest?.let {
        OutlinedButton(onClick = it, modifier = Modifier.testTag("request-card-authorization")) {
            Text(CardAuthorizationText.REQUEST)
        }
    }
    onRequestTef?.let {
        OutlinedButton(onClick = it, modifier = Modifier.testTag("request-card-authorization-tef")) {
            Text(CardAuthorizationText.REQUEST_TEF)
        }
    }
    state.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("card-authorizations-error"))
        OutlinedButton(onClick = state::reread, modifier = Modifier.testTag("card-authorizations-retry")) {
            Text("Tentar de novo")
        }
    }
    if (state.loaded && state.error == null && state.items.isEmpty()) {
        Text(CardAuthorizationText.EMPTY, modifier = Modifier.testTag("card-authorizations-empty"))
    }
    state.items.forEachIndexed { index, item ->
        key(item.id) {
            CardAuthorizationLine(
                index,
                item,
                state.validUntil(item),
                state.guidance(item) + listOfNotNull(rowActions.hint(item)),
                onCapture = { rowActions.onCapture(item.id) }.takeIf { rowActions.canCapture(item) },
                onRelease = { rowActions.onRelease(item.id) }.takeIf { rowActions.canRelease(item) },
            )
        }
    }
}

@Suppress("LongParameterList") // a linha e o que a tela mostra dela, mais as duas ações
@Composable
private fun CardAuthorizationLine(
    index: Int,
    item: CardAuthorization,
    validUntil: String,
    guidance: List<String>,
    onCapture: (() -> Unit)?,
    onRelease: (() -> Unit)?,
) {
    Column(Modifier.fillMaxWidth().testTag("card-authorization-row-$index")) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(CardAuthorizationText.mode(item.mode))
            Text("Situação: ${CardAuthorizationText.situation(item)}")
            Text("Valor: ${FolioText.money(item.amount.toApi())}")
            Text("Capturado: ${FolioText.money(item.capturedAmount.toApi())}")
            Text("Liberado: ${FolioText.money(item.releasedAmount.toApi())}")
            Text("Validade: $validUntil")
            Text("Cartão: ${cardOf(item)}")
            Text("Terminal: ${item.terminal?.takeIf { it.isNotBlank() } ?: DASH}")
        }
        guidance.forEach { Text(it) }
        if (onCapture != null || onRelease != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                onCapture?.let {
                    OutlinedButton(onClick = it, modifier = Modifier.testTag("capture-card-authorization-$index")) {
                        Text("Capturar")
                    }
                }
                onRelease?.let {
                    OutlinedButton(onClick = it, modifier = Modifier.testTag("release-card-authorization-$index")) {
                        Text("Liberar")
                    }
                }
            }
        }
    }
}

private fun cardOf(item: CardAuthorization): String =
    listOfNotNull(item.brand?.takeIf { it.isNotBlank() }, item.last4?.takeIf { it.isNotBlank() }?.let { "final $it" })
        .joinToString(" ")
        .ifEmpty { DASH }
