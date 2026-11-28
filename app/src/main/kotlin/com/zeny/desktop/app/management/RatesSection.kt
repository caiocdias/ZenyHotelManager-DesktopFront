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
import com.zeny.desktop.app.approval.LocalApprovalCoordinatorOrNull

/** As abas da seção "Tarifas". */
private enum class RatesTab(
    val label: String,
) {
    SEASONS(RateRegistryText.TAB_SEASONS),
    PLANS(RateRegistryText.TAB_PLANS),
}

/**
 * A seção "Tarifas" da "Gestão": as abas "Temporadas" e "Planos". As abas nascem com a chave da porta, do [sessionId]
 * e das [permissions] e fecham ao sair da seção. Sem a permissão de escrita da aba, ficam só leitura.
 */
@Composable
fun RatesSection(
    source: RateRegistrySource,
    sessionId: String,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val seasons = remember(source, sessionId, permissions) { SeasonsState(source, scope, permissions) }
    DisposableEffect(seasons) { onDispose { seasons.close() } }
    var tab by remember(sessionId) { mutableStateOf(RatesTab.SEASONS) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab.ordinal) {
            RatesTab.entries.forEach {
                Tab(
                    selected = tab == it,
                    onClick = { tab = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("rates-tab-${it.name}"),
                )
            }
        }
        when (tab) {
            RatesTab.SEASONS -> {
                SeasonsScreen(seasons)
            }

            RatesTab.PLANS -> {
                val approvals = LocalApprovalCoordinatorOrNull.current
                val plans =
                    remember(source, sessionId, permissions, approvals) {
                        RatePlansState(source, scope, permissions, approve = { action ->
                            if (approvals == null) action.run(null) else approvals.run(action)
                        })
                    }
                DisposableEffect(plans) { onDispose { plans.close() } }
                RatePlansScreen(plans)
            }
        }
    }
}
