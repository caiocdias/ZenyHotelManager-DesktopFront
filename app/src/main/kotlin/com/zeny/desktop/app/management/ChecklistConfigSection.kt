package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp

/** As abas da seção "Checklists"; a aba "Rotinas" chega com a Task 3. */
private enum class ChecklistConfigTab(
    val label: String,
) {
    TEMPLATES(ChecklistConfigText.TAB_TEMPLATES),
}

/** A seção "Checklists" aparece com `checklists.templates.read` ou `checklists.routines.read`. */
internal fun readsChecklistConfig(permissions: Set<String>): Boolean =
    CHECKLIST_TEMPLATES_READ in permissions || CHECKLIST_ROUTINES_READ in permissions

/**
 * A seção "Checklists" da "Gestão": a aba "Modelos" (com `checklists.templates.read`). As abas nascem com a chave da
 * porta, do [sessionId] e das [permissions] e fecham ao sair da seção. Sem `checklists.templates.manage`, ficam só
 * leitura.
 */
@Composable
fun ChecklistConfigSection(
    source: ChecklistConfigSource,
    sessionId: String,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val tabs =
        ChecklistConfigTab.entries.filter {
            it != ChecklistConfigTab.TEMPLATES ||
                CHECKLIST_TEMPLATES_READ in permissions
        }
    val templates =
        remember(source, sessionId, permissions) {
            lazy { ChecklistTemplatesState(source, scope, permissions) }
        }
    DisposableEffect(templates) { onDispose { if (templates.isInitialized()) templates.value.close() } }
    var chosen by remember(sessionId, permissions) { mutableStateOf(tabs.firstOrNull()) }
    val tab = chosen
    if (tab == null) {
        Text(ChecklistConfigText.NO_TAB, Modifier.padding(16.dp))
        return
    }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(tab)) {
            tabs.forEach {
                Tab(
                    selected = tab == it,
                    onClick = { chosen = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("checklist-config-tab-${it.name}"),
                )
            }
        }
        when (tab) {
            ChecklistConfigTab.TEMPLATES -> ChecklistTemplatesScreen(templates.value)
        }
    }
}
