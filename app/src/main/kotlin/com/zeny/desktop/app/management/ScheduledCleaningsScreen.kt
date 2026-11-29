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
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.sdk.model.ScheduledCleaningResponse
import de.quati.kotlin.util.Option
import java.time.LocalDate

private val SCHEDULE_TEXTS =
    RegistryListTexts(
        "scheduled-cleanings",
        HousekeepingConfigText.SCHEDULE_NEW,
        HousekeepingConfigText.SCHEDULE_READ_ONLY,
    )

/** A aba "Faxinas programadas": a lista com o tipo, a frequência, a última faxina e a próxima data, e o formulário. */
@Composable
fun ScheduledCleaningsScreen(state: ScheduledCleaningsState) {
    RegistryListScreen(
        state = state,
        texts = SCHEDULE_TEXTS,
        rowText = { "${state.locationOf(it)} · ${state.typeNameOf(it)}" },
        rowDetail = ::scheduleSummary,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = SCHEDULE_TEXTS.tag
            val enabled = !state.opening && !state.saving
            val errors = state.fieldErrors
            Text(HousekeepingConfigText.LOCATION)
            if (state.editing) {
                Text(state.locationLabel, modifier = Modifier.testTag("$tag-location"))
                Text(HousekeepingConfigText.LOCATION_FIXED)
            } else {
                LocationChoice(state, tag, enabled)
            }
            (errors["location"] ?: errors["roomId"] ?: errors["areaId"])?.let { FieldError(it, "$tag-error-location") }
            TypeChoice(state, tag, enabled)
            errors["cleaningTypeId"]?.let { FieldError(it, "$tag-error-cleaningTypeId") }
            RegistryField(
                tag,
                "frequencyDays",
                HousekeepingConfigText.FREQUENCY,
                state.frequency,
                errors["frequencyDays"],
                enabled,
            ) { state.frequency = it }
            RegistryField(
                tag,
                "lastDoneOn",
                if (state.editing) HousekeepingConfigText.LAST_DONE_FIXED else HousekeepingConfigText.LAST_DONE,
                state.lastDoneText,
                errors["lastDoneOn"],
                enabled && !state.editing,
            ) { state.lastDoneText = it }
            RegistryFormActions(state, tag)
        }
    }
}

@Composable
private fun FieldError(
    message: String,
    tag: String,
) {
    Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(tag))
}

/** O local: as UHs e as áreas ativas, uma só escolha; sem `rooms.registry.read`, só o aviso. */
@Composable
private fun LocationChoice(
    state: ScheduledCleaningsState,
    tag: String,
    enabled: Boolean,
) {
    if (!state.canListLocations) {
        Text(state.locationsNote, modifier = Modifier.testTag("$tag-locations-no-read"))
        return
    }
    Text(HousekeepingConfigText.LOCATION_ROOMS)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.offeredRooms.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.roomId == id,
                onClick = { state.chooseRoom(id) },
                label = { Text(it.number) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-room-$id"),
            )
        }
    }
    Text(HousekeepingConfigText.LOCATION_AREAS)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.offeredAreas.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.areaId == id,
                onClick = { state.chooseArea(id) },
                label = { Text(it.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-area-$id"),
            )
        }
    }
}

/** O tipo de limpeza: os ativos (e o da faxina aberta, mesmo inativo). */
@Composable
private fun TypeChoice(
    state: ScheduledCleaningsState,
    tag: String,
    enabled: Boolean,
) {
    Text(HousekeepingConfigText.CLEANING_TYPE)
    if (!state.typesRead) {
        Text(HousekeepingConfigText.CLEANING_TYPES_UNAVAILABLE, modifier = Modifier.testTag("$tag-types-unavailable"))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.offeredTypes.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.cleaningTypeId == id,
                onClick = { state.chooseType(id) },
                label = { Text(it.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-type-$id"),
            )
        }
    }
}

/** "a cada 7 dias · última 10/11/2026 · próxima 17/11/2026"; a data da próxima é a do servidor. */
private fun scheduleSummary(item: ScheduledCleaningResponse): String {
    val last =
        (item.lastDoneOn as? Option.Some)?.value?.let(::scheduleDateText) ?: HousekeepingConfigText.LAST_DONE_NEVER
    return listOf(
        "${HousekeepingConfigText.EVERY} ${item.frequencyDays} ${HousekeepingConfigText.DAYS}",
        "${HousekeepingConfigText.LAST_DONE_SHORT} $last",
        "${HousekeepingConfigText.NEXT_DUE} ${scheduleDateText(item.nextDueOn)}",
    ).joinToString(" · ")
}

/** A data como o servidor mandou, em dd/mm/aaaa; se não for uma data, o texto como veio (sem quebrar a tela). */
internal fun scheduleDateText(iso: String): String =
    runCatching { DateInput.format(BusinessDate(LocalDate.parse(iso))) }.getOrDefault(iso)
