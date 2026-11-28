package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import com.zeny.desktop.sdk.model.HotelRequest

/**
 * A aba "Dados" da seção "Hotel": o formulário dos dados do hotel com a recusa de cada campo embaixo dele, o
 * logotipo e "Salvar". Sem `hotel.settings.manage`, os campos ficam só leitura e não há "Salvar" nem "Escolher
 * logotipo". Com o `412`, "Recarregar" no lugar do salvar; com a leitura falha, "Tentar de novo".
 */
@Composable
fun HotelDataScreen(state: HotelDataState) {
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
                    modifier = Modifier.testTag("hotel-error"),
                )
                Button(onClick = state::reload, modifier = Modifier.testTag("hotel-retry")) {
                    Text(HotelSettingsText.RETRY)
                }
            }
        }

        else -> {
            Form(state)
        }
    }
}

@Composable
private fun Form(state: HotelDataState) {
    val enabled = state.canEdit && !state.saving
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!state.canEdit) Text(HotelSettingsText.READ_ONLY, modifier = Modifier.testTag("hotel-read-only"))
        Field(state, "tradeName", HotelSettingsText.TRADE_NAME, state.tradeName, enabled) { state.tradeName = it }
        Field(state, "legalName", HotelSettingsText.LEGAL_NAME, state.legalName, enabled) { state.legalName = it }
        Field(state, "cnpj", HotelSettingsText.CNPJ, state.cnpj, enabled) { state.cnpj = it }
        Field(state, "cadastur", HotelSettingsText.CADASTUR, state.cadastur, enabled) { state.cadastur = it }
        Field(
            state,
            "municipalRegistration",
            HotelSettingsText.MUNICIPAL_REGISTRATION,
            state.municipalRegistration,
            enabled,
        ) {
            state.municipalRegistration = it
        }
        TaxRegimeChoice(state, enabled)
        Field(state, "timezone", HotelSettingsText.TIMEZONE, state.timezone, enabled) { state.timezone = it }
        AddressFields(state, enabled)
        LogoRow(state)
        state.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("hotel-message"))
        }
        Actions(state)
    }
}

@Composable
private fun AddressFields(
    state: HotelDataState,
    enabled: Boolean,
) {
    Field(state, "address.street", HotelSettingsText.STREET, state.street, enabled) { state.street = it }
    Field(state, "address.number", HotelSettingsText.NUMBER, state.number, enabled) { state.number = it }
    Field(
        state,
        "address.complement",
        HotelSettingsText.COMPLEMENT,
        state.complement,
        enabled,
    ) { state.complement = it }
    Field(state, "address.district", HotelSettingsText.DISTRICT, state.district, enabled) { state.district = it }
    Field(state, "address.city", HotelSettingsText.CITY, state.city, enabled) { state.city = it }
    Field(state, "address.state", HotelSettingsText.STATE, state.uf, enabled) { state.uf = it }
    Field(
        state,
        "address.postalCode",
        HotelSettingsText.POSTAL_CODE,
        state.postalCode,
        enabled,
    ) { state.postalCode = it }
    Field(state, "address.ibgeCityCode", HotelSettingsText.IBGE_CITY_CODE, state.ibgeCityCode, enabled) {
        state.ibgeCityCode = it
    }
}

@Composable
private fun TaxRegimeChoice(
    state: HotelDataState,
    enabled: Boolean,
) {
    Text(HotelSettingsText.TAX_REGIME, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        HotelRequest.TaxRegime.entries.forEach { regime ->
            FilterChip(
                selected = state.taxRegime == regime,
                onClick = { state.taxRegime = regime },
                label = { Text(HotelSettingsText.taxRegime(regime)) },
                enabled = enabled,
                modifier = Modifier.testTag("hotel-tax-regime-${regime.name}"),
            )
        }
    }
    state.fieldErrors["taxRegime"]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error-taxRegime"))
    }
}

@Composable
private fun LogoRow(state: HotelDataState) {
    Text(HotelSettingsText.LOGO, style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(state.logoText, modifier = Modifier.testTag("hotel-logo-text"))
        if (state.canEdit) {
            OutlinedButton(
                onClick = state::chooseLogo,
                enabled = !state.saving,
                modifier = Modifier.testTag("hotel-choose-logo"),
            ) { Text(HotelSettingsText.CHOOSE_LOGO) }
        }
    }
}

@Composable
private fun Actions(state: HotelDataState) {
    if (!state.canEdit) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.staleOffered) {
            Button(onClick = state::reload, modifier = Modifier.testTag("hotel-reload")) {
                Text(HotelSettingsText.RELOAD)
            }
        } else {
            Button(onClick = state::save, enabled = state.canSave, modifier = Modifier.testTag("hotel-save")) {
                Text(HotelSettingsText.SAVE)
            }
        }
    }
}

/** Um campo de texto com a recusa embaixo; [name] é o nome do campo no contrato. */
@Suppress("LongParameterList") // o campo, o rótulo, o valor e o que a tela entrega, como os helpers da casca
@Composable
private fun Field(
    state: HotelDataState,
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
        isError = error != null,
        supportingText = error?.let { message -> { Text(message, modifier = Modifier.testTag("error-$name")) } },
        modifier = Modifier.fillMaxWidth().testTag("hotel-$name"),
    )
}
