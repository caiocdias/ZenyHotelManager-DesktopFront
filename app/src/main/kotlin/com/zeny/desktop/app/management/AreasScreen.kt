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

private val AREA_TEXTS = RegistryListTexts("areas", RoomRegistryText.AREA_NEW, RoomRegistryText.AREAS_READ_ONLY)

/** A aba "Áreas": a lista com o tipo em pt-BR e o formulário de nome, tipo e descrição. */
@Composable
fun AreasScreen(state: AreasState) {
    RegistryListScreen(
        state = state,
        texts = AREA_TEXTS,
        rowText = { it.name },
        rowDetail = { area ->
            val description = (area.description as? Option.Some)?.value.orEmpty()
            val kind = areaKindLabel(area.kind.value)
            if (description.isEmpty()) kind else "$kind · $description"
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = AREA_TEXTS.tag
            val enabled = !state.opening && !state.saving
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, state.fieldErrors["name"], enabled) {
                state.name = it
            }
            Text(RoomRegistryText.AREA_KIND, style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AREA_KINDS.forEach { value ->
                    FilterChip(
                        selected = state.kind == value,
                        onClick = { state.kind = value },
                        label = { Text(areaKindLabel(value)) },
                        enabled = enabled,
                        modifier = Modifier.testTag("$tag-kind-$value"),
                    )
                }
            }
            state.fieldErrors["kind"]?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error-kind"))
            }
            RegistryField(
                tag,
                "description",
                RoomRegistryText.AREA_DESCRIPTION,
                state.description,
                state.fieldErrors["description"],
                enabled,
            ) { state.description = it }
            RegistryFormActions(state, tag)
        }
    }
}
