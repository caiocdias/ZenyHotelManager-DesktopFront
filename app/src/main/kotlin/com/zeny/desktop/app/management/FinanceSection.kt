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

/** As abas da seção "Financeiro". */
private enum class FinanceTab(
    val label: String,
) {
    CASH_POINTS(FinanceText.TAB_CASH_POINTS),
    CODES(FinanceText.TAB_CODES),
}

/** A seção "Financeiro" aparece com `billing.codes.read` ou `billing.cashpoints.manage`. */
internal fun readsFinance(permissions: Set<String>): Boolean =
    BILLING_CODES_READ in permissions || BILLING_CASHPOINTS_MANAGE in permissions

/** A lista de caixas vale com a escrita dela ou com a leitura dos turnos; a de códigos, com a leitura deles. */
private fun tabsOf(permissions: Set<String>): List<FinanceTab> =
    listOfNotNull(
        FinanceTab.CASH_POINTS.takeIf {
            BILLING_CASHPOINTS_MANAGE in permissions || BILLING_SHIFTS_READ in permissions
        },
        FinanceTab.CODES.takeIf { BILLING_CODES_READ in permissions },
    )

/**
 * A seção "Financeiro" da "Gestão": as abas "Caixas" (com `billing.cashpoints.manage` ou `billing.shifts.read`) e
 * "Códigos" (com `billing.codes.read`). As abas nascem com a chave da porta, do [sessionId] e das [permissions] e
 * fecham ao sair da seção. Sem a permissão de escrita da aba, ficam só leitura.
 */
@Composable
fun FinanceSection(
    source: FinanceRegistrySource,
    sessionId: String,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val tabs = tabsOf(permissions)
    val cashPoints =
        remember(source, sessionId, permissions) {
            if (FinanceTab.CASH_POINTS in tabs) CashPointsState(source, scope, permissions) else null
        }
    DisposableEffect(cashPoints) { onDispose { cashPoints?.close() } }
    val codes =
        remember(source, sessionId, permissions) {
            if (FinanceTab.CODES in tabs) TransactionCodesState(source, scope, permissions) else null
        }
    DisposableEffect(codes) { onDispose { codes?.close() } }
    var chosen by remember(sessionId, permissions) { mutableStateOf(tabs.firstOrNull()) }
    val tab = chosen?.takeIf { it in tabs } ?: tabs.firstOrNull() ?: return
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(tab)) {
            tabs.forEach {
                Tab(
                    selected = tab == it,
                    onClick = { chosen = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("finance-tab-${it.name}"),
                )
            }
        }
        when (tab) {
            FinanceTab.CASH_POINTS -> cashPoints?.let { CashPointsScreen(it) }
            FinanceTab.CODES -> codes?.let { TransactionCodesScreen(it) }
        }
    }
}
