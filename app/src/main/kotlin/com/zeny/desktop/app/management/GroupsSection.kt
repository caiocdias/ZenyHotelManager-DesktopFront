@file:Suppress("MatchingDeclarationName") // o plano nomeia o arquivo GroupsSection.kt; ele traz também o enum GroupsTab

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

/** As abas da seção "Grupos". */
enum class GroupsTab(
    val label: String,
) {
    BLOCKS(GroupsText.TAB_BLOCKS),
    INVENTORY(GroupsText.TAB_INVENTORY),
}

/** A seção "Grupos" aparece com `reservations.blocks.read` ou `reservations.availability.read`. */
internal fun readsGroups(permissions: Set<String>): Boolean =
    RESERVATIONS_BLOCKS_READ in permissions || RESERVATIONS_AVAILABILITY_READ in permissions

/** As abas que o perfil vê: "Bloqueios" com a leitura dos bloqueios, "Inventário" com a da disponibilidade. */
private fun tabsOf(permissions: Set<String>): List<GroupsTab> =
    listOfNotNull(
        GroupsTab.BLOCKS.takeIf { RESERVATIONS_BLOCKS_READ in permissions },
        GroupsTab.INVENTORY.takeIf { RESERVATIONS_AVAILABILITY_READ in permissions },
    )

/**
 * A seção "Grupos" da "Gestão": as abas "Bloqueios" (com `reservations.blocks.read`) e "Inventário" (com
 * `reservations.availability.read`). As abas nascem com a chave da porta, do [sessionId] e das [permissions] e
 * fecham ao sair da seção. Sem a permissão de escrita da aba, ficam só leitura. Um bloqueio gravado faz o "Inventário"
 * reler a grade que já mostra.
 */
@Composable
fun GroupsSection(
    source: GroupsSource,
    sessionId: String,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val tabs = tabsOf(permissions)
    val inventory =
        remember(source, sessionId, permissions) {
            if (GroupsTab.INVENTORY in tabs) InventoryState(source, scope, permissions) else null
        }
    DisposableEffect(inventory) { onDispose { inventory?.close() } }
    val blocks =
        remember(source, sessionId, permissions) {
            if (GroupsTab.BLOCKS in tabs) {
                RoomBlocksState(source, scope, permissions, onBlocksChanged = { inventory?.reload() })
            } else {
                null
            }
        }
    DisposableEffect(blocks) { onDispose { blocks?.close() } }
    val pickers = remember(source, permissions) { HolderPickers(source, permissions) }
    var chosen by remember(sessionId, permissions) { mutableStateOf(tabs.firstOrNull()) }
    val tab = chosen?.takeIf { it in tabs } ?: tabs.firstOrNull()
    if (tab == null) {
        Text(GroupsText.NO_TAB, Modifier.padding(24.dp).testTag("groups-no-tab"))
        return
    }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(tab)) {
            tabs.forEach {
                Tab(
                    selected = tab == it,
                    onClick = { chosen = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("groups-tab-${it.name}"),
                )
            }
        }
        when (tab) {
            GroupsTab.INVENTORY -> inventory?.let { InventoryScreen(it) }
            GroupsTab.BLOCKS -> blocks?.let { RoomBlocksScreen(it, pickers) }
        }
    }
}
