@file:Suppress("MatchingDeclarationName") // o arquivo traz a seção e o enum PaymentsTab

package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** As abas da seção "Pagamentos"; "Status" e "Pedidos ao provedor" (`payments.integration.manage`) vêm depois. */
enum class PaymentsTab(
    val label: String,
) {
    SETTINGS(PaymentProvidersText.TAB_SETTINGS),
}

/** A seção "Pagamentos" aparece com `payments.settings.manage` ou `payments.integration.manage`. */
internal fun readsPayments(permissions: Set<String>): Boolean =
    PAYMENTS_SETTINGS_MANAGE in permissions || PAYMENTS_INTEGRATION_MANAGE in permissions

/** As abas que o perfil vê: "Configuração" só com `payments.settings.manage`. */
private fun tabsOf(permissions: Set<String>): List<PaymentsTab> =
    listOfNotNull(PaymentsTab.SETTINGS.takeIf { PAYMENTS_SETTINGS_MANAGE in permissions })

/**
 * A seção "Pagamentos" da "Gestão". A aba nasce ao abrir e fecha ao sair dela (o segredo digitado some). Sem nenhuma
 * aba para as [permissions], a seção fica vazia.
 */
@Composable
fun PaymentsSection(
    source: PaymentProvidersSource,
    sessionId: String,
    permissions: Set<String>,
) {
    val tabs = tabsOf(permissions)
    var chosen by remember(sessionId, permissions) { mutableStateOf(tabs.firstOrNull()) }
    val tab = chosen?.takeIf { it in tabs } ?: tabs.firstOrNull()
    if (tab == null) return
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(tab)) {
            tabs.forEach {
                Tab(
                    selected = tab == it,
                    onClick = { chosen = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("payments-tab-${it.name}"),
                )
            }
        }
        when (tab) {
            PaymentsTab.SETTINGS -> PaymentSettingsTab(source, permissions)
        }
    }
}

@Composable
private fun PaymentSettingsTab(
    source: PaymentProvidersSource,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val state = remember(source, permissions) { PaymentProviderSettingsState(source, scope, permissions) }
    DisposableEffect(state) { onDispose { state.close() } }
    PaymentProviderSettingsScreen(state)
}
