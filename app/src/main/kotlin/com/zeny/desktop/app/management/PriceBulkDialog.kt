package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.ConfirmDialog
import java.time.DayOfWeek

private const val TAG = "price-bulk"
private val DIALOG_WIDTH = 640.dp

/**
 * O diálogo dos preços em massa: a seleção (tipos de UH, período ou temporada, dias), os valores (um campo por faixa
 * de criança atual, com o aviso de que as datas passam a ter só as faixas preenchidas) e as ações "Gravar" e "Retirar"
 * (esta pede confirmação). A aprovação de superior, se o servidor pedir, vem do `ApprovalCoordinator` por cima.
 * "Fechar" chama [onClose].
 */
@Composable
internal fun PriceBulkDialog(
    state: PriceBulkState,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.busy) onClose() },
        modifier = Modifier.widthIn(max = DIALOG_WIDTH).testTag("$TAG-dialog"),
        title = { Text(RateRegistryText.BULK_TITLE) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RateSelectionFields(state.selection, state.selectionErrors, !state.busy, TAG)
                PriceValueFields(state)
                state.message?.let { Text(it, modifier = Modifier.testTag("$TAG-message")) }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onClose, enabled = !state.busy, modifier = Modifier.testTag("$TAG-close")) {
                    Text(RateRegistryText.BULK_CLOSE)
                }
                OutlinedButton(
                    onClick = state::askRemove,
                    enabled = !state.busy,
                    modifier = Modifier.testTag("$TAG-remove"),
                ) { Text(RateRegistryText.BULK_REMOVE) }
                Button(
                    onClick = state::submit,
                    enabled = !state.busy && !state.bandsLoading,
                    modifier = Modifier.testTag("$TAG-submit"),
                ) {
                    Text(RateRegistryText.BULK_SAVE)
                }
            }
        },
    )
    if (state.removeAsked) {
        ConfirmDialog(
            title = RateRegistryText.BULK_REMOVE,
            message = RateRegistryText.BULK_REMOVE_QUESTION,
            confirmLabel = RateRegistryText.BULK_REMOVE_CONFIRM,
            onConfirm = state::confirmRemove,
            onDismiss = state::cancelRemove,
        )
    }
}

@Composable
private fun PriceValueFields(state: PriceBulkState) {
    val enabled = !state.busy
    val errors = state.fieldErrors
    RegistryField(TAG, "oneAdult", RateRegistryText.ONE_ADULT, state.oneAdultText, errors["oneAdult"], enabled) {
        state.oneAdultText = it
    }
    RegistryField(TAG, "twoAdults", RateRegistryText.TWO_ADULTS, state.twoAdultsText, errors["twoAdults"], enabled) {
        state.twoAdultsText = it
    }
    RegistryField(
        TAG,
        "extraAdult",
        RateRegistryText.EXTRA_ADULT,
        state.extraAdultText,
        errors["extraAdult"],
        enabled,
    ) { state.extraAdultText = it }
    state.bands.orEmpty().forEachIndexed { index, band ->
        RegistryField(
            TAG,
            childField(index),
            band.label,
            state.childTexts[index].orEmpty(),
            errors[childField(index)],
            enabled,
        ) { state.setChildText(index, it) }
    }
    state.childWarning?.let { Text(it, modifier = Modifier.testTag("$TAG-child-warning")) }
    if (state.emptyBandLabels.isNotEmpty()) {
        Text(
            RateRegistryText.BULK_CHILD_EMPTY + state.emptyBandLabels.joinToString(", "),
            modifier = Modifier.testTag("$TAG-child-empty"),
        )
    }
}

/**
 * Os campos da seleção em massa: tipos de UH (com "Geral do plano" se [generalOption]), período (datas ou temporada) e
 * dias da semana ("Todos os dias").
 */
@Composable
internal fun RateSelectionFields(
    selection: RateSelectionState,
    errors: Map<String, String>,
    enabled: Boolean,
    tag: String,
    generalOption: Boolean = false,
) {
    Text(RateRegistryText.PLAN_ROOM_TYPES, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (generalOption) {
            FilterChip(
                selected = selection.general,
                onClick = selection::chooseGeneral,
                label = { Text(RestrictionText.GENERAL_PLAN) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-general"),
            )
        }
        selection.roomTypes.forEach { type ->
            FilterChip(
                selected = type.id.toString() in selection.selectedRoomTypes,
                onClick = { selection.toggleRoomType(type.id.toString()) },
                label = { Text(type.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-roomtype-${type.id}"),
            )
        }
    }
    FieldError(tag, SELECTION_ROOM_TYPES, errors)
    PeriodFields(selection, errors, enabled, tag)
    Text(RateRegistryText.BULK_WEEKDAYS, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
            selected = selection.allDays,
            onClick = selection::chooseAllDays,
            label = { Text(RateRegistryText.BULK_ALL_DAYS) },
            enabled = enabled,
            modifier = Modifier.testTag("$tag-all-days"),
        )
        DayOfWeek.entries.forEach { day ->
            FilterChip(
                selected = day in selection.days,
                onClick = { selection.toggleDay(day) },
                label = { Text(weekdayLabel(day)) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-day-$day"),
            )
        }
    }
    FieldError(tag, SELECTION_WEEKDAYS, errors)
}

@Composable
private fun PeriodFields(
    selection: RateSelectionState,
    errors: Map<String, String>,
    enabled: Boolean,
    tag: String,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PeriodMode.entries.forEach { mode ->
            FilterChip(
                selected = selection.mode == mode,
                onClick = { selection.mode = mode },
                label = {
                    Text(
                        if (mode == PeriodMode.DATES) {
                            RateRegistryText.BULK_PERIOD_DATES
                        } else {
                            RateRegistryText.BULK_PERIOD_SEASON
                        },
                    )
                },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-mode-${mode.name}"),
            )
        }
    }
    if (selection.mode == PeriodMode.DATES) {
        RegistryField(
            tag,
            SELECTION_FROM,
            RateRegistryText.BULK_FROM,
            selection.fromText,
            errors[SELECTION_FROM],
            enabled,
        ) {
            selection.fromText = it
        }
        RegistryField(tag, SELECTION_TO, RateRegistryText.BULK_TO, selection.toText, errors[SELECTION_TO], enabled) {
            selection.toText = it
        }
    } else {
        if (selection.seasons.isEmpty()) Text(RateRegistryText.BULK_NO_SEASONS)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            selection.seasons.forEach { season ->
                FilterChip(
                    selected = selection.seasonId == season.id.toString(),
                    onClick = { selection.seasonId = season.id.toString() },
                    label = {
                        Text(
                            "${season.name} (${displayDate(season.startsOn)} a ${displayDate(season.endsOn)})",
                        )
                    },
                    enabled = enabled,
                    modifier = Modifier.testTag("$tag-season-${season.id}"),
                )
            }
        }
        FieldError(tag, SELECTION_SEASON, errors)
    }
}

@Composable
private fun FieldError(
    tag: String,
    name: String,
    errors: Map<String, String>,
) {
    errors[name]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error-$name"))
    }
}
