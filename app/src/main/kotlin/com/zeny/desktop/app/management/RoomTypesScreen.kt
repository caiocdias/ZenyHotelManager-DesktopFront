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

private val TYPE_TEXTS =
    RegistryListTexts("types", RoomRegistryText.TYPE_NEW, RoomRegistryText.TYPES_READ_ONLY)

/** A aba "Tipos": a lista com código, camas e ocupação e o formulário do tipo, com as características para marcar. */
@Composable
fun RoomTypesScreen(state: RoomTypesState) {
    RegistryListScreen(
        state = state,
        texts = TYPE_TEXTS,
        rowText = { it.name },
        rowDetail = { type ->
            val beds = (type.bedSetup as? Option.Some)?.value.orEmpty()
            val standard = "${type.standardAdults}+${type.standardChildren}"
            val occupancy = "$standard (máx. ${type.maxAdults}+${type.maxChildren})"
            listOf(type.code, beds, occupancy).filter { it.isNotEmpty() }.joinToString(" · ")
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = TYPE_TEXTS.tag
            val enabled = !state.opening && !state.saving
            val errors = state.fieldErrors
            RegistryField(tag, "code", RoomRegistryText.CODE, state.code, errors["code"], enabled) { state.code = it }
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, errors["name"], enabled) { state.name = it }
            TypeTextFields(state, enabled)
            TypeOccupancyFields(state, enabled)
            Text(RoomRegistryText.TYPE_FEATURES, style = MaterialTheme.typography.labelLarge)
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
            RegistryFormActions(state, tag)
        }
    }
}

/** Descrição, camas, ordem e ocupação: os campos de texto do tipo que vêm depois do código e do nome. */
@Composable
private fun TypeTextFields(
    state: RoomTypesState,
    enabled: Boolean,
) {
    val tag = TYPE_TEXTS.tag
    val errors = state.fieldErrors
    RegistryField(
        tag,
        "description",
        RoomRegistryText.TYPE_DESCRIPTION,
        state.description,
        errors["description"],
        enabled,
    ) {
        state.description = it
    }
    RegistryField(tag, "bedSetup", RoomRegistryText.BED_SETUP, state.bedSetup, errors["bedSetup"], enabled) {
        state.bedSetup = it
    }
    RegistryField(
        tag,
        "displayOrder",
        RoomRegistryText.DISPLAY_ORDER,
        state.displayOrder,
        errors["displayOrder"],
        enabled,
    ) {
        state.displayOrder = it
    }
}

/** A ocupação padrão e máxima do tipo. */
@Composable
private fun TypeOccupancyFields(
    state: RoomTypesState,
    enabled: Boolean,
) {
    val tag = TYPE_TEXTS.tag
    val errors = state.fieldErrors
    val standardA = state.standardAdults
    RegistryField(
        tag,
        "standardAdults",
        RoomRegistryText.STANDARD_ADULTS,
        standardA,
        errors["standardAdults"],
        enabled,
    ) {
        state.standardAdults = it
    }
    val standardC = state.standardChildren
    RegistryField(
        tag,
        "standardChildren",
        RoomRegistryText.STANDARD_CHILDREN,
        standardC,
        errors["standardChildren"],
        enabled,
    ) {
        state.standardChildren = it
    }
    RegistryField(tag, "maxAdults", RoomRegistryText.MAX_ADULTS, state.maxAdults, errors["maxAdults"], enabled) {
        state.maxAdults = it
    }
    RegistryField(
        tag,
        "maxChildren",
        RoomRegistryText.MAX_CHILDREN,
        state.maxChildren,
        errors["maxChildren"],
        enabled,
    ) {
        state.maxChildren = it
    }
}
