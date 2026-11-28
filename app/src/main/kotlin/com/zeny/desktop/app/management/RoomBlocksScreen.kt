package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter

private const val TAG = "blocks"
private val DAY_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** O que o formulário do bloqueio precisa para as buscas do titular e as permissões delas. */
class HolderPickers(
    val source: GroupsSource,
    val permissions: Set<String>,
)

/**
 * A aba "Bloqueios": a lista com o filtro, o detalhe do bloqueio aberto (a grade por tipo de UH e noite e a conta
 * master) e, com `reservations.blocks.manage`, "Novo bloqueio" e "Editar", que abrem o [RoomBlockFormDialog]; com
 * `reservations.blocks.pickup`, "Converter" e "Rooming list", que abrem o [BlockPickUpDialog].
 */
@Composable
fun RoomBlocksScreen(
    state: RoomBlocksState,
    pickers: HolderPickers,
) {
    val detail = state.detail
    LazyColumn(
        Modifier.fillMaxWidth().padding(16.dp).testTag("$TAG-screen"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.notice?.let {
            item { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-notice")) }
        }
        if (detail != null) {
            detailItems(state, detail)
        } else {
            listItems(state)
        }
    }
    state.form?.let { RoomBlockFormDialog(it, pickers, onClose = state::closeForm) }
    state.pickUp?.let { BlockPickUpDialog(it, pickers, onClose = state::closePickUp) }
}

private fun androidx.compose.foundation.lazy.LazyListScope.listItems(state: RoomBlocksState) {
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BlockFilter.entries.forEach {
                FilterChip(
                    selected = state.filter == it,
                    onClick = { state.chooseFilter(it) },
                    label = { Text(it.label) },
                    modifier = Modifier.testTag("$TAG-filter-${it.name}"),
                )
            }
        }
    }
    item { NewOrReadOnly(state) }
    if (state.rows.isEmpty() && !state.loading && state.notice == null) {
        item { Text(GroupsText.BLOCKS_EMPTY, modifier = Modifier.testTag("$TAG-empty")) }
    }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                GroupsText.COLUMN_CODE,
                GroupsText.COLUMN_NAME,
                GroupsText.COLUMN_HOLDER,
                GroupsText.COLUMN_CUTOFF,
                GroupsText.COLUMN_STATUS,
                GroupsText.COLUMN_UNITS,
            ).forEach { Text(it, style = MaterialTheme.typography.labelMedium) }
        }
    }
    items(state.rows, key = { it.id }) { row ->
        Row(
            Modifier.fillMaxWidth().testTag("$TAG-row-${row.id}"),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(row.code)
            Text(row.name)
            Text(row.holder)
            Text(row.cutoff.format(DAY_FORMAT))
            Text(row.statusLabel)
            Text("${row.contracted} / ${row.pickedUp}")
            OutlinedButton(
                onClick = { state.openDetail(row.id) },
                modifier = Modifier.testTag("$TAG-open-${row.id}"),
            ) { Text(GroupsText.OPEN) }
        }
    }
    if (state.hasMore) {
        item {
            OutlinedButton(
                onClick = state::loadMore,
                enabled = !state.loading,
                modifier = Modifier.testTag("$TAG-more"),
            ) { Text(GroupsText.LOAD_MORE) }
        }
    }
}

@Composable
private fun NewOrReadOnly(state: RoomBlocksState) {
    if (state.canManage) {
        Button(onClick = state::startCreate, modifier = Modifier.testTag("$TAG-new")) { Text(GroupsText.NEW_BLOCK) }
    } else {
        Text(GroupsText.BLOCKS_READ_ONLY, modifier = Modifier.testTag("$TAG-read-only"))
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.detailItems(
    state: RoomBlocksState,
    detail: BlockDetail,
) {
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = state::closeDetail, modifier = Modifier.testTag("$TAG-back")) {
                Text(GroupsText.BACK_TO_LIST)
            }
            if (detail.canEdit) {
                Button(onClick = state::startEdit, modifier = Modifier.testTag("$TAG-edit")) {
                    Text(GroupsText.EDIT_BLOCK)
                }
            }
            if (detail.canPickUp) {
                Button(onClick = state::startPickUp, modifier = Modifier.testTag("$TAG-pick-up")) {
                    Text(GroupsText.PICK_UP)
                }
                Button(onClick = state::startRoomingList, modifier = Modifier.testTag("$TAG-rooming")) {
                    Text(GroupsText.ROOMING_LIST)
                }
            }
        }
    }
    item {
        SelectionContainer {
            androidx.compose.foundation.layout.Column(Modifier.testTag("$TAG-detail")) {
                Text("${detail.code} - ${detail.name}", style = MaterialTheme.typography.titleMedium)
                Text("${GroupsText.COLUMN_HOLDER}: ${detail.holder}")
                Text("${GroupsText.COLUMN_CUTOFF}: ${detail.cutoff.format(DAY_FORMAT)}")
                Text("${GroupsText.COLUMN_STATUS}: ${detail.statusLabel}")
                Text("${GroupsText.COLUMN_UNITS}: ${detail.contracted} / ${detail.pickedUp}")
                Text(GroupsText.MASTER_ACCOUNT, modifier = Modifier.testTag("$TAG-master"))
            }
        }
    }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                GroupsText.ROOM_TYPE,
                GroupsText.COLUMN_DATE,
                GroupsText.COLUMN_CONTRACTED,
                GroupsText.COLUMN_PICKED_UP,
                GroupsText.COLUMN_RELEASED,
                GroupsText.COLUMN_REMAINING,
                GroupsText.COLUMN_RATE,
            ).forEach { Text(it, style = MaterialTheme.typography.labelMedium) }
        }
    }
    items(detail.cells, key = { "${it.roomTypeName}-${it.date}" }) { cell ->
        Row(
            Modifier.fillMaxWidth().testTag("$TAG-cell-${cell.roomTypeName}-${cell.date}"),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(cell.roomTypeName)
            Text(cell.date.format(DAY_FORMAT))
            listOf(cell.contracted, cell.pickedUp, cell.released, cell.remaining).forEach { Text("$it") }
            Text(cell.rate)
        }
    }
}
