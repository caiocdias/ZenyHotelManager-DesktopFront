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

/** As abas da seção "Governança". */
private enum class HousekeepingConfigTab(
    val label: String,
) {
    TYPES(HousekeepingConfigText.TAB_TYPES),
    SCHEDULES(HousekeepingConfigText.TAB_SCHEDULES),
}

/** A seção "Governança" aparece com `housekeeping.config.read`. */
internal fun readsHousekeepingConfig(permissions: Set<String>): Boolean = HOUSEKEEPING_CONFIG_READ in permissions

/**
 * A seção "Governança" da "Gestão" (com `housekeeping.config.read`): as abas "Tipos de limpeza" e "Faxinas
 * programadas". As abas nascem com a chave da porta, do [sessionId] e das [permissions] e fecham ao sair da seção. Sem
 * `housekeeping.config.manage`, ficam só leitura.
 */
@Composable
fun HousekeepingConfigSection(
    source: HousekeepingConfigSource,
    sessionId: String,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val tabs = HousekeepingConfigTab.entries
    val types = remember(source, sessionId, permissions) { CleaningTypesState(source, scope, permissions) }
    val schedules =
        remember(source, sessionId, permissions) { lazy { ScheduledCleaningsState(source, scope, permissions) } }
    DisposableEffect(types) { onDispose { types.close() } }
    DisposableEffect(schedules) { onDispose { if (schedules.isInitialized()) schedules.value.close() } }
    var chosen by remember(sessionId, permissions) { mutableStateOf(tabs.first()) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(chosen)) {
            tabs.forEach {
                Tab(
                    selected = chosen == it,
                    onClick = { chosen = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("housekeeping-config-tab-${it.name}"),
                )
            }
        }
        when (chosen) {
            HousekeepingConfigTab.TYPES -> CleaningTypesScreen(types)
            HousekeepingConfigTab.SCHEDULES -> ScheduledCleaningsScreen(schedules.value)
        }
    }
}
