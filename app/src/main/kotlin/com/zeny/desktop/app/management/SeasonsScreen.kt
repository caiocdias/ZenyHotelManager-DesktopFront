package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SEASON_TEXTS =
    RegistryListTexts("seasons", RateRegistryText.SEASON_NEW, RateRegistryText.SEASONS_READ_ONLY)

/** A aba "Temporadas": a lista com o período em pt-BR e o formulário de nome, início e fim. */
@Composable
fun SeasonsScreen(state: SeasonsState) {
    RegistryListScreen(
        state = state,
        texts = SEASON_TEXTS,
        rowText = { it.name },
        rowDetail = { RateRegistryText.period(displayDate(it.startsOn), displayDate(it.endsOn)) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = SEASON_TEXTS.tag
            val enabled = !state.opening && !state.saving
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, state.fieldErrors["name"], enabled) {
                state.name = it
            }
            RegistryField(
                tag,
                "startsOn",
                RateRegistryText.SEASON_STARTS_ON,
                state.startsOn,
                state.fieldErrors["startsOn"],
                enabled,
            ) { state.startsOn = it }
            RegistryField(
                tag,
                "endsOn",
                RateRegistryText.SEASON_ENDS_ON,
                state.endsOn,
                state.fieldErrors["endsOn"],
                enabled,
            ) { state.endsOn = it }
            RegistryFormActions(state, tag)
        }
    }
}
