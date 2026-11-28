package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import de.quati.kotlin.util.Option

private val FEATURE_TEXTS =
    RegistryListTexts("features", RoomRegistryText.FEATURE_NEW, RoomRegistryText.FEATURES_READ_ONLY)

/** A aba "Características": a lista com código e papel no sistema e o formulário de código e nome. */
@Composable
fun RoomFeaturesScreen(state: RoomFeaturesState) {
    RegistryListScreen(
        state = state,
        texts = FEATURE_TEXTS,
        rowText = { featureLabel(it) },
        rowDetail = { feature ->
            val key = featureKeyLabel((feature.key as? Option.Some)?.value)
            if (key.isEmpty()) feature.code else "${feature.code} · $key"
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = FEATURE_TEXTS.tag
            val enabled = !state.opening && !state.saving
            RegistryField(tag, "code", RoomRegistryText.CODE, state.code, state.fieldErrors["code"], enabled) {
                state.code = it
            }
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, state.fieldErrors["name"], enabled) {
                state.name = it
            }
            RegistryFormActions(state, tag)
        }
    }
}
