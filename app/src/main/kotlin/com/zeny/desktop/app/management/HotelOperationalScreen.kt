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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.LoadingState

/**
 * A aba "Parâmetros" da seção "Hotel": horário do fechamento do dia (com o aviso de que ele muda quando o dia fecha
 * sozinho), guarda de achados e perdidos e o aviso e a validade da pré-reserva, com a recusa de cada campo embaixo
 * dele. Sem `hotel.settings.manage`, só leitura. Com o `412`, "Recarregar" no lugar do salvar; com a leitura falha,
 * "Tentar de novo".
 */
@Composable
fun HotelOperationalScreen(state: HotelOperationalState) {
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
                    modifier = Modifier.testTag("operational-error"),
                )
                Button(onClick = state::reload, modifier = Modifier.testTag("operational-retry")) {
                    Text(HotelSettingsText.RETRY)
                }
            }
        }

        else -> {
            OperationalForm(state)
        }
    }
}

@Composable
private fun OperationalForm(state: HotelOperationalState) {
    val enabled = state.canEdit && !state.saving
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!state.canEdit) {
            Text(HotelSettingsText.OPERATIONAL_READ_ONLY, modifier = Modifier.testTag("operational-read-only"))
        }
        OperationalField(state, END_OF_DAY_TIME, HotelSettingsText.END_OF_DAY_TIME, state.endOfDayTime, enabled) {
            state.endOfDayTime = it
        }
        Text(
            HotelSettingsText.END_OF_DAY_NOTICE,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("operational-end-of-day-notice"),
        )
        OperationalField(
            state,
            LOST_AND_FOUND_DAYS,
            HotelSettingsText.LOST_AND_FOUND_DAYS,
            state.retentionDays,
            enabled,
        ) {
            state.retentionDays = it
        }
        OperationalField(state, ALERT_LEAD_HOURS, HotelSettingsText.ALERT_LEAD_HOURS, state.alertLeadHours, enabled) {
            state.alertLeadHours = it
        }
        OperationalField(state, EXPIRY_HOURS, HotelSettingsText.EXPIRY_HOURS, state.expiryHours, enabled) {
            state.expiryHours = it
        }
        state.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("operational-message"))
        }
        if (state.canEdit) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.staleOffered) {
                    Button(onClick = state::reload, modifier = Modifier.testTag("operational-reload")) {
                        Text(HotelSettingsText.RELOAD)
                    }
                } else {
                    Button(
                        onClick = state::save,
                        enabled = state.canSave,
                        modifier = Modifier.testTag("operational-save"),
                    ) { Text(HotelSettingsText.SAVE) }
                }
            }
        }
    }
}

/** Um campo de texto com a recusa embaixo; [name] é o nome do campo no contrato. */
@Suppress("LongParameterList") // o campo, o rótulo, o valor e o que a tela entrega, como os helpers da casca
@Composable
private fun OperationalField(
    state: HotelOperationalState,
    name: String,
    label: String,
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    val error = state.fieldErrors[name]
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        readOnly = !enabled,
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { message -> { Text(message, modifier = Modifier.testTag("error-$name")) } },
        modifier = Modifier.fillMaxWidth().testTag("operational-$name"),
    )
}
