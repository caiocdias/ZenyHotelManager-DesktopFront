package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val TAG = "inventory"
private val DAY_FORMAT = DateTimeFormatter.ofPattern("EEE dd/MM/yyyy", Locale.forLanguageTag("pt-BR"))

/**
 * A aba "Inventário": o tipo de UH e o período, a grade por data (o sobrevendido em destaque) e, com
 * `reservations.inventory.manage`, "Definir limite" e "Recontar".
 */
@Composable
fun InventoryScreen(state: InventoryState) {
    LazyColumn(
        Modifier.fillMaxWidth().padding(16.dp).testTag("$TAG-screen"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { QueryForm(state) }
        state.message?.let {
            item { Text(it, modifier = Modifier.testTag("$TAG-message")) }
        }
        if (state.empty) {
            item { Text(GroupsText.EMPTY, modifier = Modifier.testTag("$TAG-empty")) }
        }
        item { HeaderRow() }
        items(state.rows, key = { it.date.toString() }) { DayRow(it) }
        item {
            if (state.canManage) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LimitForm(state)
                    RecountForm(state)
                }
            } else {
                Text(GroupsText.READ_ONLY, modifier = Modifier.testTag("$TAG-read-only"))
            }
        }
    }
}

@Composable
private fun QueryForm(state: InventoryState) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(GroupsText.ROOM_TYPE, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            state.roomTypes.forEach { type ->
                FilterChip(
                    selected = state.roomTypeId == type.id.toString(),
                    onClick = { state.chooseRoomType(type.id.toString()) },
                    label = { Text(type.name) },
                    modifier = Modifier.testTag("$TAG-type-${type.id}"),
                )
            }
        }
        state.errors["roomTypeId"]?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-error-roomTypeId"))
        }
        RegistryField(TAG, "from", GroupsText.FROM, state.fromText, state.errors["from"], !state.loading) {
            state.fromText = it
        }
        RegistryField(TAG, "to", GroupsText.TO, state.toText, state.errors["to"], !state.loading) {
            state.toText = it
        }
        Button(onClick = state::search, modifier = Modifier.testTag("$TAG-search")) { Text(GroupsText.SEARCH) }
    }
}

@Composable
private fun HeaderRow() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(
            GroupsText.COLUMN_DATE,
            GroupsText.COLUMN_TOTAL,
            GroupsText.COLUMN_SOLD,
            GroupsText.COLUMN_BLOCKED,
            GroupsText.COLUMN_OUT_OF_ORDER,
            GroupsText.COLUMN_LIMIT,
            GroupsText.COLUMN_AVAILABLE,
        ).forEach { Text(it, style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
private fun DayRow(row: InventoryRow) {
    val color = if (row.oversold) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().testTag("$TAG-day-${row.date}"), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(row.date.format(DAY_FORMAT))
        listOf(row.total, row.sold, row.blocked, row.outOfOrder, row.limit).forEach { Text("$it") }
        Text(
            if (row.oversold) "${row.available} (${GroupsText.OVERSOLD})" else "${row.available}",
            color = color,
            modifier = Modifier.testTag("$TAG-available-${row.date}"),
        )
    }
}

@Composable
private fun LimitForm(state: InventoryState) {
    val enabled = !state.busy
    Text(GroupsText.LIMIT_TITLE, style = MaterialTheme.typography.titleMedium)
    Text(GroupsText.ROOM_TYPES, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.roomTypes.forEach { type ->
            FilterChip(
                selected = type.id.toString() in state.limitTypes,
                onClick = { state.toggleLimitType(type.id.toString()) },
                label = { Text(type.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$TAG-limit-type-${type.id}"),
            )
        }
    }
    state.limitErrors["roomTypeIds"]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-limit-error-roomTypeIds"))
    }
    RegistryField("$TAG-limit", "from", GroupsText.FROM, state.limitFromText, state.limitErrors["from"], enabled) {
        state.limitFromText = it
    }
    RegistryField("$TAG-limit", "to", GroupsText.TO, state.limitToText, state.limitErrors["to"], enabled) {
        state.limitToText = it
    }
    RegistryField("$TAG-limit", "limit", GroupsText.LIMIT_FIELD, state.limitText, state.limitErrors["limit"], enabled) {
        state.limitText = it
    }
    Text(GroupsText.WEEKDAYS, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
            selected = state.limitAllDays,
            onClick = state::chooseAllLimitDays,
            label = { Text(GroupsText.ALL_DAYS) },
            enabled = enabled,
            modifier = Modifier.testTag("$TAG-limit-all-days"),
        )
        DayOfWeek.entries.forEach { day ->
            FilterChip(
                selected = day in state.limitDays,
                onClick = { state.toggleLimitDay(day) },
                label = { Text(weekdayLabel(day)) },
                enabled = enabled,
                modifier = Modifier.testTag("$TAG-limit-day-$day"),
            )
        }
    }
    state.limitErrors["weekdays"]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-limit-error-weekdays"))
    }
    Button(onClick = state::submitLimit, enabled = enabled, modifier = Modifier.testTag("$TAG-limit-save")) {
        Text(GroupsText.LIMIT_SAVE)
    }
}

@Composable
private fun RecountForm(state: InventoryState) {
    val enabled = !state.busy
    Text(GroupsText.RECOUNT_TITLE, style = MaterialTheme.typography.titleMedium)
    Text(GroupsText.RECOUNT_HINT)
    RegistryField(
        "$TAG-recount",
        "from",
        GroupsText.FROM,
        state.recountFromText,
        state.recountErrors["from"],
        enabled,
    ) {
        state.recountFromText = it
    }
    RegistryField("$TAG-recount", "to", GroupsText.TO, state.recountToText, state.recountErrors["to"], enabled) {
        state.recountToText = it
    }
    Button(onClick = state::recount, enabled = enabled, modifier = Modifier.testTag("$TAG-recount-run")) {
        Text(GroupsText.RECOUNT)
    }
}
