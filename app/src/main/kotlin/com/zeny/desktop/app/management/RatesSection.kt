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
import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.app.approval.LocalApprovalCoordinatorOrNull
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.http.ApiResponse

/** As abas da seção "Tarifas". */
private enum class RatesTab(
    val label: String,
) {
    SEASONS(RateRegistryText.TAB_SEASONS),
    PLANS(RateRegistryText.TAB_PLANS),
    CANCELLATION(RateRegistryText.TAB_CANCELLATION),
    GUARANTEE(RateRegistryText.TAB_GUARANTEE),
    PACKAGES(PackagesText.TAB),
    PRICES(RateRegistryText.TAB_PRICES),
    RESTRICTIONS(RestrictionText.TAB),
}

/**
 * A seção "Tarifas" da "Gestão": as abas "Temporadas", "Planos", "Cancelamento", "Garantia", "Pacotes", "Preços" e
 * "Restrições" (as cinco últimas só quando a conexão oferece o [catalog] e o [pricing]). As abas nascem com a chave
 * das portas, do [sessionId] e das [permissions] e fecham ao sair da seção. Sem a permissão de escrita da aba, ficam
 * só leitura.
 */
@Composable
fun RatesSection(
    source: RateRegistrySource,
    catalog: RateCatalogSource?,
    pricing: RatePricingSource?,
    sessionId: String,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val seasons = remember(source, sessionId, permissions) { SeasonsState(source, scope, permissions) }
    DisposableEffect(seasons) { onDispose { seasons.close() } }
    val approvals = LocalApprovalCoordinatorOrNull.current
    val plans =
        remember(source, sessionId, permissions, approvals) {
            RatePlansState(source, scope, permissions, approve = approverOf(approvals))
        }
    DisposableEffect(plans) { onDispose { plans.close() } }
    val cancellation =
        remember(catalog, sessionId, permissions) { catalog?.let { CancellationPoliciesState(it, scope, permissions) } }
    DisposableEffect(cancellation) { onDispose { cancellation?.close() } }
    val guarantee =
        remember(catalog, sessionId, permissions) { catalog?.let { GuaranteePoliciesState(it, scope, permissions) } }
    DisposableEffect(guarantee) { onDispose { guarantee?.close() } }
    val packages = remember(catalog, sessionId, permissions) { catalog?.let { PackagesState(it, scope, permissions) } }
    DisposableEffect(packages) { onDispose { packages?.close() } }
    val prices =
        remember(source, pricing, sessionId, permissions, approvals) {
            pricing?.let { PriceGridState(source, it, scope, permissions, approve = approverOf(approvals)) }
        }
    DisposableEffect(prices) { onDispose { prices?.close() } }
    val restrictions =
        remember(source, pricing, sessionId, permissions) {
            pricing?.let { RestrictionGridState(source, it, scope, permissions) }
        }
    DisposableEffect(restrictions) { onDispose { restrictions?.close() } }
    val tabs = RatesTab.entries.filter { it.offered(catalog != null, pricing != null) }
    var tab by remember(sessionId) { mutableStateOf(RatesTab.SEASONS) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(tab)) {
            tabs.forEach {
                Tab(
                    selected = tab == it,
                    onClick = { tab = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("rates-tab-${it.name}"),
                )
            }
        }
        RatesTabBody(tab, seasons, plans, cancellation, guarantee, packages, prices, restrictions)
    }
}

@Composable
@Suppress("LongParameterList") // uma tela por aba
private fun RatesTabBody(
    tab: RatesTab,
    seasons: SeasonsState,
    plans: RatePlansState,
    cancellation: CancellationPoliciesState?,
    guarantee: GuaranteePoliciesState?,
    packages: PackagesState?,
    prices: PriceGridState?,
    restrictions: RestrictionGridState?,
) {
    when (tab) {
        RatesTab.SEASONS -> {
            SeasonsScreen(seasons)
        }

        RatesTab.PLANS -> {
            RatePlansScreen(plans)
        }

        RatesTab.CANCELLATION -> {
            cancellation?.let { CancellationPoliciesScreen(it) }
        }

        RatesTab.GUARANTEE -> {
            guarantee?.let { GuaranteePoliciesScreen(it) }
        }

        RatesTab.PACKAGES -> {
            packages?.let { PackagesScreen(it) }
        }

        RatesTab.PRICES -> {
            prices?.let { PriceGridScreen(it) }
        }

        RatesTab.RESTRICTIONS -> {
            restrictions?.let { RestrictionGridScreen(it) }
        }
    }
}

/** As abas de políticas e de pacotes só existem com o catálogo; a de preços, com a porta dos preços. */
private fun RatesTab.offered(
    hasCatalog: Boolean,
    hasPricing: Boolean,
): Boolean =
    when (this) {
        RatesTab.CANCELLATION, RatesTab.GUARANTEE, RatesTab.PACKAGES -> hasCatalog
        RatesTab.PRICES, RatesTab.RESTRICTIONS -> hasPricing
        else -> true
    }

/** A aprovação de superior pelo coordenador da sessão; sem ele, a ação roda sem token. */
internal fun <T : Any> approverOf(approvals: ApprovalCoordinator?): suspend (ApprovableAction<T>) -> ApiResponse<T>? =
    { action -> if (approvals == null) action.run(null) else approvals.run(action) }
