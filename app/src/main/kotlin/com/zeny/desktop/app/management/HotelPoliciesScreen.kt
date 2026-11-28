package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState

/**
 * A aba "Políticas" da seção "Hotel": horários, janela de arrumação, early e late (ligáveis), idade limite, faixas de
 * criança e os dois textos, com a recusa de cada campo embaixo dele. Sem `hotel.settings.manage`, só leitura (sem
 * "Salvar" nem edição de faixas). Com o `412`, "Recarregar" no lugar do salvar; com a leitura falha, "Tentar de novo".
 */
@Composable
fun HotelPoliciesScreen(state: HotelPoliciesState) {
    val error = state.error
    when {
        state.loading -> {
            LoadingState()
        }

        error != null -> {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    error.userMessage,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("policies-error"),
                )
                Button(onClick = state::reload, modifier = Modifier.testTag("policies-retry")) {
                    Text(HotelSettingsText.RETRY)
                }
            }
        }

        else -> {
            PoliciesForm(state)
        }
    }
}

@Composable
private fun PoliciesForm(state: HotelPoliciesState) {
    val enabled = state.canEdit && !state.saving
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!state.canEdit) {
            Text(HotelSettingsText.POLICIES_READ_ONLY, modifier = Modifier.testTag("policies-read-only"))
        }
        PolicyField(state, CHECK_IN_TIME, HotelSettingsText.CHECK_IN_TIME, state.checkInTime, enabled) {
            state.checkInTime = it
        }
        PolicyField(state, CHECK_OUT_TIME, HotelSettingsText.CHECK_OUT_TIME, state.checkOutTime, enabled) {
            state.checkOutTime = it
        }
        PolicyField(state, CLEANING_WINDOW, HotelSettingsText.CLEANING_WINDOW, state.cleaningWindow, enabled) {
            state.cleaningWindow = it
        }
        EarlyLateSection(state, enabled)
        PolicyField(state, CHILD_MAX_AGE, HotelSettingsText.CHILD_MAX_AGE, state.childMaxAge, enabled) {
            state.childMaxAge = it
        }
        BandsSection(state, enabled)
        PolicyField(state, STAY_TEXT, HotelSettingsText.STAY_TEXT, state.stayText, enabled, singleLine = false) {
            state.stayText = it
        }
        PolicyField(
            state,
            ADDITIONAL_TEXT,
            HotelSettingsText.ADDITIONAL_TEXT,
            state.additionalText,
            enabled,
            singleLine = false,
        ) { state.additionalText = it }
        state.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("policies-message"))
        }
        PolicyActions(state)
    }
}

@Composable
private fun EarlyLateSection(
    state: HotelPoliciesState,
    enabled: Boolean,
) {
    Toggle("early", HotelSettingsText.EARLY_CHECK_IN, state.earlyOn, enabled) { state.earlyOn = it }
    if (state.earlyOn) {
        PolicyField(state, EARLY_LIMIT, HotelSettingsText.LIMIT_TIME, state.earlyLimit, enabled) {
            state.earlyLimit = it
        }
        PolicyField(state, EARLY_FEE, HotelSettingsText.FEE, state.earlyFee, enabled) { state.earlyFee = it }
    }
    Toggle("late", HotelSettingsText.LATE_CHECK_OUT, state.lateOn, enabled) { state.lateOn = it }
    if (state.lateOn) {
        PolicyField(state, LATE_LIMIT, HotelSettingsText.LIMIT_TIME, state.lateLimit, enabled) {
            state.lateLimit = it
        }
        PolicyField(state, LATE_FEE, HotelSettingsText.FEE, state.lateFee, enabled) { state.lateFee = it }
    }
}

@Composable
private fun Toggle(
    name: String,
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
            modifier = Modifier.testTag("policies-$name-on"),
        )
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun BandsSection(
    state: HotelPoliciesState,
    enabled: Boolean,
) {
    Text(HotelSettingsText.CHILD_AGE_BANDS, style = MaterialTheme.typography.labelLarge)
    state.bands.forEachIndexed { index, row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BandField(index, "label", HotelSettingsText.BAND_LABEL, row.label, enabled) { row.label = it }
            BandField(index, "min", HotelSettingsText.BAND_MIN, row.minAge, enabled) { row.minAge = it }
            BandField(index, "max", HotelSettingsText.BAND_MAX, row.maxAge, enabled) { row.maxAge = it }
            if (state.canEdit) {
                OutlinedButton(
                    onClick = { state.removeBand(index) },
                    enabled = enabled,
                    modifier = Modifier.testTag("policies-band-$index-remove"),
                ) { Text(HotelSettingsText.REMOVE_BAND) }
            }
        }
        state.fieldErrors["$CHILD_AGE_BANDS[$index]"]?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error-band-$index"))
        }
    }
    state.fieldErrors[CHILD_AGE_BANDS]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error-$CHILD_AGE_BANDS"))
    }
    if (state.canEdit) {
        OutlinedButton(
            onClick = state::addBand,
            enabled = enabled,
            modifier = Modifier.testTag("policies-add-band"),
        ) { Text(HotelSettingsText.ADD_BAND) }
    }
}

@Suppress("LongParameterList") // o campo, o rótulo, o valor e o que a tela entrega, como os helpers da casca
@Composable
private fun BandField(
    index: Int,
    part: String,
    label: String,
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        readOnly = !enabled,
        singleLine = true,
        modifier = Modifier.testTag("policies-band-$index-$part"),
    )
}

@Composable
private fun PolicyActions(state: HotelPoliciesState) {
    if (!state.canEdit) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.staleOffered) {
            Button(onClick = state::reload, modifier = Modifier.testTag("policies-reload")) {
                Text(HotelSettingsText.RELOAD)
            }
        } else {
            Button(onClick = state::save, enabled = state.canSave, modifier = Modifier.testTag("policies-save")) {
                Text(HotelSettingsText.SAVE)
            }
        }
    }
}

/** Um campo de texto com a recusa embaixo; [name] é o nome do campo no contrato. */
@Suppress("LongParameterList") // o campo, o rótulo, o valor e o que a tela entrega, como os helpers da casca
@Composable
private fun PolicyField(
    state: HotelPoliciesState,
    name: String,
    label: String,
    value: String,
    enabled: Boolean,
    singleLine: Boolean = true,
    onValueChange: (String) -> Unit,
) {
    val error = state.fieldErrors[name]
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        readOnly = !enabled,
        singleLine = singleLine,
        isError = error != null,
        supportingText = error?.let { message -> { Text(message, modifier = Modifier.testTag("error-$name")) } },
        modifier = Modifier.fillMaxWidth().testTag("policies-$name"),
    )
}
