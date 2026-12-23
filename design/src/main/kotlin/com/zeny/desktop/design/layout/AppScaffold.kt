@file:Suppress("MatchingDeclarationName") // arquivo agrupa NavItem, navState e AppScaffold, nome fixado pelo plano

package com.zeny.desktop.design.layout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.theme.ZenyColors

/** Entrada do menu lateral. */
data class NavItem(
    val id: String,
    val label: String,
)

/** Pares (item, selecionado) na ordem dada; um `selected` desconhecido não marca nenhum. */
fun navState(
    items: List<NavItem>,
    selected: String?,
): List<Pair<NavItem, Boolean>> = items.map { it to (it.id == selected) }

private val NavWidth = 192.dp
private val NavSelectionWidth = 3.dp
private val NavFocusWidth = 2.dp

@Composable
fun AppScaffold(
    items: List<NavItem>,
    selected: String?,
    onSelect: (String) -> Unit,
    topBar: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxSize().background(ZenyColors.Background)) {
        Column(
            Modifier
                .width(NavWidth)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surface)
                .testTag("scaffold-nav-scroll")
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp),
        ) {
            navState(items, selected).forEach { (item, isSelected) ->
                SidebarItem(item, isSelected) { onSelect(item.id) }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            topBar()
            Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp)) { content() }
        }
    }
}

@Composable
private fun SidebarItem(
    item: NavItem,
    selected: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val container = if (selected) colors.primaryContainer else colors.surface
    val textColor = if (selected) colors.onPrimaryContainer else colors.onSurface
    val focusOutline = if (focused) Modifier.border(NavFocusWidth, colors.onSurface) else Modifier

    Box(
        Modifier
            .testTag("nav-${item.id}")
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .background(container)
            .then(focusOutline)
            .onFocusChanged { focused = it.isFocused }
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (selected) {
            // Reserva espaço para o contorno sem encobrir a faixa quando o item também tem foco.
            Box(Modifier.matchParentSize().padding(NavFocusWidth)) {
                Box(Modifier.fillMaxHeight().width(NavSelectionWidth).background(colors.primary))
            }
        }
        Text(
            item.label,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = textColor,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
