package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.quati.kotlin.util.Option

private val ROOM_TEXTS =
    RegistryListTexts("rooms", RoomRegistryText.ROOM_NEW, RoomRegistryText.ROOMS_READ_ONLY)

/**
 * A aba "UHs": o filtro por tipo, a lista com número, tipo e andar e o formulário da UH, com o tipo e as
 * características para escolher.
 */
@Composable
fun RoomRegistryRoomsScreen(state: RoomRegistryRoomsState) {
    val tag = ROOM_TEXTS.tag
    RegistryListScreen(
        state = state,
        texts = ROOM_TEXTS,
        rowText = { it.number },
        rowDetail = { room ->
            val floor = (room.floor as? Option.Some)?.value.orEmpty()
            listOf(state.typeName(room), floor).filter { it.isNotEmpty() }.joinToString(" · ")
        },
        beforeList = { TypeFilter(state) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val enabled = !state.opening && !state.saving
            val errors = state.fieldErrors
            RegistryField(tag, "number", RoomRegistryText.ROOM_NUMBER, state.number, errors["number"], enabled) {
                state.number = it
            }
            TypeChoices(state, enabled)
            RegistryField(tag, "floor", RoomRegistryText.ROOM_FLOOR, state.floor, errors["floor"], enabled) {
                state.floor = it
            }
            RegistryField(tag, "notes", RoomRegistryText.ROOM_NOTES, state.notes, errors["notes"], enabled) {
                state.notes = it
            }
            FeatureChoices(state, enabled)
            RegistryFormActions(state, tag)
        }
    }
}

/** O filtro da lista por tipo: "Todos os tipos" e um botão por tipo, ativo ou não. */
@Composable
private fun TypeFilter(state: RoomRegistryRoomsState) {
    val tag = ROOM_TEXTS.tag
    Text(RoomRegistryText.FILTER_BY_TYPE, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
            selected = state.typeFilter == null,
            onClick = { state.typeFilter = null },
            label = { Text(RoomRegistryText.ALL_TYPES) },
            modifier = Modifier.testTag("$tag-filter-all"),
        )
        state.filterTypes.forEach { type ->
            val id = type.id.toString()
            FilterChip(
                selected = state.typeFilter == id,
                onClick = { state.typeFilter = id },
                label = { Text(type.name) },
                modifier = Modifier.testTag("$tag-filter-$id"),
            )
        }
    }
}

/** O tipo da UH: os ativos e o já escolhido (marcado como inativo, se for o caso). */
@Composable
private fun TypeChoices(
    state: RoomRegistryRoomsState,
    enabled: Boolean,
) {
    val tag = ROOM_TEXTS.tag
    Text(RoomRegistryText.ROOM_TYPE, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.typeChoices.forEach { type ->
            val id = type.id.toString()
            val label = if (type.active) type.name else "${type.name} ${RoomRegistryText.INACTIVE_FEATURE}"
            FilterChip(
                selected = state.roomTypeId == id,
                onClick = { state.roomTypeId = id },
                label = { Text(label) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-type-$id"),
            )
        }
    }
    state.fieldErrors["roomTypeId"]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error-roomTypeId"))
    }
}

/** As características da UH: as ativas e as já atribuídas. */
@Composable
private fun FeatureChoices(
    state: RoomRegistryRoomsState,
    enabled: Boolean,
) {
    val tag = ROOM_TEXTS.tag
    Text(RoomRegistryText.ROOM_FEATURES, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.featureChoices.forEach { feature ->
            val id = feature.id.toString()
            FilterChip(
                selected = id in state.selectedFeatures,
                onClick = { state.toggleFeature(id) },
                label = { Text(featureLabel(feature)) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-feature-$id"),
            )
        }
    }
}
