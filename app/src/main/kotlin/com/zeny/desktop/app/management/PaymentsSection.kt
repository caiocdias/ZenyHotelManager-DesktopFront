@file:Suppress("MatchingDeclarationName") // o arquivo traz a seção e o enum PaymentsTab

package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** As abas da seção "Pagamentos"; "Status", "Pedidos" e "Pré-autorizações" vêm com `payments.integration.manage`. */
enum class PaymentsTab(
    val label: String,
) {
    SETTINGS(PaymentProvidersText.TAB_SETTINGS),
    STATUS(PaymentProvidersText.TAB_STATUS),
    REQUESTS(PaymentProvidersText.TAB_REQUESTS),
    AUTHORIZATION_REQUESTS(PaymentProvidersText.TAB_AUTHORIZATION_REQUESTS),
}

/** A seção "Pagamentos" aparece com `payments.settings.manage` ou `payments.integration.manage`. */
internal fun readsPayments(permissions: Set<String>): Boolean =
    PAYMENTS_SETTINGS_MANAGE in permissions || PAYMENTS_INTEGRATION_MANAGE in permissions

/** As abas do perfil: "Configuração" com `payments.settings.manage`, as outras com `payments.integration.manage`. */
private fun tabsOf(permissions: Set<String>): List<PaymentsTab> =
    listOfNotNull(
        PaymentsTab.SETTINGS.takeIf { PAYMENTS_SETTINGS_MANAGE in permissions },
        PaymentsTab.STATUS.takeIf { PAYMENTS_INTEGRATION_MANAGE in permissions },
        PaymentsTab.REQUESTS.takeIf { PAYMENTS_INTEGRATION_MANAGE in permissions },
        PaymentsTab.AUTHORIZATION_REQUESTS.takeIf { PAYMENTS_INTEGRATION_MANAGE in permissions },
    )

/**
 * A seção "Pagamentos" da "Gestão". A aba nasce ao abrir e fecha ao sair dela (o segredo digitado some); o provedor
 * escolhido vale para as duas abas. Sem nenhuma aba para as [permissions], a seção fica vazia.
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
    var provider by remember(sessionId, permissions) { mutableStateOf(KNOWN_PAYMENT_PROVIDER_CODES.first()) }
    var busy by remember(sessionId, permissions) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(tab)) {
            tabs.forEach {
                Tab(
                    selected = tab == it,
                    onClick = { chosen = it },
                    enabled = !busy,
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("payments-tab-${it.name}"),
                )
            }
        }
        when (tab) {
            PaymentsTab.SETTINGS -> PaymentSettingsTab(source, permissions, provider, { provider = it }) { busy = it }
            PaymentsTab.STATUS -> PaymentStatusTab(source, permissions, provider) { provider = it }
            PaymentsTab.REQUESTS -> PaymentRequestsTab(source, permissions, ProviderRequestQueue.PAYMENTS)
            PaymentsTab.AUTHORIZATION_REQUESTS -> AuthorizationRequestsTab(source, permissions)
        }
    }
}

@Composable
private fun PaymentSettingsTab(
    source: PaymentProvidersSource,
    permissions: Set<String>,
    provider: String,
    onProvider: (String) -> Unit,
    onBusy: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state =
        remember(source, permissions) { PaymentProviderSettingsState(source, scope, permissions, provider, onProvider) }
    DisposableEffect(state) {
        onDispose {
            onBusy(false)
            state.close()
        }
    }
    // Trocar de aba com a geração do segredo em voo descartaria o estado e o segredo já gerado.
    LaunchedEffect(state.saving) { onBusy(state.saving) }
    PaymentProviderSettingsScreen(state)
}

@Composable
private fun PaymentStatusTab(
    source: PaymentProvidersSource,
    permissions: Set<String>,
    provider: String,
    onProvider: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state =
        remember(source, permissions) { PaymentProviderStatusState(source, scope, permissions, provider, onProvider) }
    DisposableEffect(state) { onDispose { state.close() } }
    PaymentProviderStatusScreen(state)
}

@Composable
private fun AuthorizationRequestsTab(
    source: PaymentProvidersSource,
    permissions: Set<String>,
) = PaymentRequestsTab(source, permissions, ProviderRequestQueue.CARD_AUTHORIZATIONS)

@Composable
private fun PaymentRequestsTab(
    source: PaymentProvidersSource,
    permissions: Set<String>,
    queue: ProviderRequestQueue,
) {
    val scope = rememberCoroutineScope()
    val state = remember(source, permissions, queue) { PaymentProviderRequestsState(source, scope, permissions, queue) }
    DisposableEffect(state) { onDispose { state.close() } }
    PaymentProviderRequestsScreen(state)
}
