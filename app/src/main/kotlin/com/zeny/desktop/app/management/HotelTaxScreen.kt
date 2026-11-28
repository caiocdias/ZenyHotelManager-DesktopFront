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
 * A aba "Taxas" da seção "Hotel": taxa de serviço padrão e ISS em percentual e a taxa de turismo por pessoa-noite em
 * reais (vazia = não cobrada), com a recusa de cada campo embaixo dele. Sem `hotel.settings.manage`, só leitura. Com
 * o `412`, "Recarregar" no lugar do salvar; com a leitura falha, "Tentar de novo".
 */
@Composable
fun HotelTaxScreen(state: HotelTaxState) {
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
                    modifier = Modifier.testTag("tax-error"),
                )
                Button(onClick = state::reload, modifier = Modifier.testTag("tax-retry")) {
                    Text(HotelSettingsText.RETRY)
                }
            }
        }

        else -> {
            TaxForm(state)
        }
    }
}

@Composable
private fun TaxForm(state: HotelTaxState) {
    val enabled = state.canEdit && !state.saving
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!state.canEdit) {
            Text(HotelSettingsText.TAXES_READ_ONLY, modifier = Modifier.testTag("tax-read-only"))
        }
        TaxField(state, SERVICE_CHARGE_RATE, HotelSettingsText.SERVICE_CHARGE_RATE, state.serviceChargeRate, enabled) {
            state.serviceChargeRate = it
        }
        TaxField(state, ISS_RATE, HotelSettingsText.ISS_RATE, state.issRate, enabled) { state.issRate = it }
        TaxField(state, TOURISM_FEE, HotelSettingsText.TOURISM_FEE, state.tourismFee, enabled) {
            state.tourismFee = it
        }
        Text(HotelSettingsText.TOURISM_FEE_HINT, style = MaterialTheme.typography.bodySmall)
        state.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("tax-message"))
        }
        if (state.canEdit) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.staleOffered) {
                    Button(onClick = state::reload, modifier = Modifier.testTag("tax-reload")) {
                        Text(HotelSettingsText.RELOAD)
                    }
                } else {
                    Button(onClick = state::save, enabled = state.canSave, modifier = Modifier.testTag("tax-save")) {
                        Text(HotelSettingsText.SAVE)
                    }
                }
            }
        }
    }
}

/** Um campo de texto com a recusa embaixo; [name] é o nome do campo no contrato. */
@Suppress("LongParameterList") // o campo, o rótulo, o valor e o que a tela entrega, como os helpers da casca
@Composable
private fun TaxField(
    state: HotelTaxState,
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
        modifier = Modifier.fillMaxWidth().testTag("tax-$name"),
    )
}
