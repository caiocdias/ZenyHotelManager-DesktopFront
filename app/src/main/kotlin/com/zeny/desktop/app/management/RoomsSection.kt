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

/** As abas da seção "UHs". */
private enum class RoomsTab(
    val label: String,
) {
    ROOMS(RoomRegistryText.TAB_ROOMS),
    TYPES(RoomRegistryText.TAB_TYPES),
    AREAS(RoomRegistryText.TAB_AREAS),
    FEATURES(RoomRegistryText.TAB_FEATURES),
}

/**
 * A seção "UHs" da "Gestão": as abas "UHs", "Tipos", "Áreas" e "Características". As abas nascem com a chave da porta,
 * do [sessionId] e das [permissions] e fecham ao sair da seção. Sem `rooms.registry.manage`, ficam só leitura.
 */
@Composable
fun RoomsSection(
    source: RoomRegistrySource,
    sessionId: String,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val areas = remember(source, sessionId, permissions) { AreasState(source, scope, permissions) }
    DisposableEffect(areas) { onDispose { areas.close() } }
    val rooms = remember(source, sessionId, permissions) { RoomRegistryRoomsState(source, scope, permissions) }
    DisposableEffect(rooms) { onDispose { rooms.close() } }
    val types = remember(source, sessionId, permissions) { RoomTypesState(source, scope, permissions) }
    DisposableEffect(types) { onDispose { types.close() } }
    val features = remember(source, sessionId, permissions) { RoomFeaturesState(source, scope, permissions) }
    DisposableEffect(features) { onDispose { features.close() } }
    var tab by remember(sessionId) { mutableStateOf(RoomsTab.ROOMS) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab.ordinal) {
            RoomsTab.entries.forEach {
                Tab(
                    selected = tab == it,
                    onClick = {
                        tab = it
                        when (it) {
                            RoomsTab.ROOMS -> rooms.refreshChoices()
                            RoomsTab.TYPES -> types.refreshChoices()
                            else -> Unit
                        }
                    },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("rooms-tab-${it.name}"),
                )
            }
        }
        when (tab) {
            RoomsTab.ROOMS -> RoomRegistryRoomsScreen(rooms)
            RoomsTab.TYPES -> RoomTypesScreen(types)
            RoomsTab.AREAS -> AreasScreen(areas)
            RoomsTab.FEATURES -> RoomFeaturesScreen(features)
        }
    }
}
