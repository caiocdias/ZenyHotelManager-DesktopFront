@file:Suppress("MatchingDeclarationName") // o arquivo traz a seção e o enum PrintingTab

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

/** As abas da seção "Impressão". */
enum class PrintingTab(
    val label: String,
) {
    AGENTS(PrintingText.TAB_AGENTS),
    PRINTERS(PrintingText.TAB_PRINTERS),
    JOBS(PrintingText.TAB_JOBS),
}

/** A seção "Impressão" aparece com `printing.agents.manage` ou `printing.jobs.read`. */
internal fun readsPrinting(permissions: Set<String>): Boolean =
    PRINTING_AGENTS_MANAGE in permissions || PRINTING_JOBS_READ in permissions

/** As abas que o perfil vê: "Agentes" com `printing.agents.manage`; "Impressoras" e "Fila" com `printing.jobs.read`. */
private fun tabsOf(permissions: Set<String>): List<PrintingTab> =
    listOfNotNull(
        PrintingTab.AGENTS.takeIf { PRINTING_AGENTS_MANAGE in permissions },
        PrintingTab.PRINTERS.takeIf { PRINTING_JOBS_READ in permissions },
        PrintingTab.JOBS.takeIf { PRINTING_JOBS_READ in permissions },
    )

/**
 * A seção "Impressão" da "Gestão": "Agentes", "Impressoras" e "Fila". A aba nasce ao abrir e fecha ao sair dela
 * (o token que estava no diálogo some). Sem nenhuma aba para as [permissions], a seção fica vazia.
 */
@Composable
fun PrintingSection(
    source: PrintingSource,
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
                    modifier = Modifier.testTag("printing-tab-${it.name}"),
                )
            }
        }
        when (tab) {
            PrintingTab.AGENTS -> PrintAgentsTab(source, permissions)
            PrintingTab.PRINTERS -> PrintersTab(source, permissions)
            PrintingTab.JOBS -> PrintJobsTab(source)
        }
    }
}

@Composable
private fun PrintAgentsTab(
    source: PrintingSource,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val state = remember(source, permissions) { PrintAgentsState(source, scope, permissions) }
    DisposableEffect(state) { onDispose { state.close() } }
    PrintAgentsScreen(state)
}

@Composable
private fun PrintersTab(
    source: PrintingSource,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val state = remember(source, permissions) { PrintersState(source, scope, permissions) }
    DisposableEffect(state) { onDispose { state.close() } }
    PrintersScreen(state)
}

@Composable
private fun PrintJobsTab(source: PrintingSource) {
    val scope = rememberCoroutineScope()
    val state = remember(source) { PrintJobsState(source, scope) }
    DisposableEffect(state) { onDispose { state.close() } }
    PrintJobsScreen(state)
}
