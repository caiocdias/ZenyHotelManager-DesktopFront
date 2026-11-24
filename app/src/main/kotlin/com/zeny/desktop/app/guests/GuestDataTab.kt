package com.zeny.desktop.app.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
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
import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.design.form.FormErrorBanner
import com.zeny.desktop.design.form.FormTextField
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option

/**
 * Os dados editáveis do perfil, só para leitura; o gênero e a situação, pelos rótulos em pt-BR. [companyText] é a
 * empresa vinculada (o nome, com "(desativada)", ou "Empresa vinculada"); sem empresa, "não informado".
 */
@Composable
internal fun GuestDataView(
    guest: GuestResponse,
    companyText: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Line("Nome completo", guest.fullName)
        Line("Nome social", guest.socialName.text())
        Line("E-mail", guest.email.text())
        Line("Telefone", guest.phone.text())
        Line("Data de nascimento", guest.birthDate.text()?.let(ReceptionText::date))
        Line("Nacionalidade", guest.nationality.text())
        Line("País de residência", guest.residenceCountry.text())
        val gender = (guest.gender as? Option.Some)?.value
        Line("Gênero", gender?.let { GuestText.gender(it.value) })
        if (gender == GuestResponse.Gender.OTHER) Line("Descrição do gênero", guest.genderDescription.text())
        Line("VIP", if (guest.vip) "Sim" else "Não")
        Line("Observações", guest.notes.text())
        Line("Endereço", (guest.address as? Option.Some)?.value?.let(GuestText::address))
        Line("Preferências", GuestText.preferences(guest))
        Line("Restrição alimentar", guest.dietaryRestrictions.text())
        Line("Empresa", companyText)
        Line("Situação", GuestText.status(guest.status))
    }
}

/**
 * O campo "Empresa" da edição: a vinculada (ou "Sem empresa"), com "Escolher empresa"/"Trocar" e "Sem empresa" só com
 * `guests.companies.read`; a busca é por nome entre as ativas, em páginas. A recusa do servidor fica no campo.
 */
@Composable
private fun CompanyBlock(edit: GuestEditState) {
    Text("Empresa: ${edit.companyLabel}", modifier = Modifier.testTag("guest-company"))
    if (edit.canChooseCompany) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = edit::openCompanyPicker,
                modifier = Modifier.testTag("guest-company-pick"),
            ) { Text(if (edit.companyId == null) GuestText.CHOOSE_COMPANY else GuestText.CHANGE_COMPANY) }
            OutlinedButton(
                onClick = { edit.chooseCompany(null) },
                enabled = edit.companyId != null,
                modifier = Modifier.testTag("guest-company-none"),
            ) { Text(GuestText.NO_COMPANY) }
        }
        edit.companyPicker?.takeIf { edit.pickingCompany }?.let { CompanyPicker(edit, it) }
    }
    edit.companyMessage?.let { Warning(it, "error-company") }
}

@Composable
private fun CompanyPicker(
    edit: GuestEditState,
    picker: GuestCompanyPicker,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = picker.query,
            onValueChange = { picker.query = it },
            label = { Text("Buscar empresa pelo nome") },
            singleLine = true,
            modifier = Modifier.weight(1f).testTag("guest-company-query"),
        )
        OutlinedButton(onClick = picker::search, modifier = Modifier.testTag("guest-company-search")) { Text("Buscar") }
        OutlinedButton(
            onClick = edit::closeCompanyPicker,
            modifier = Modifier.testTag("guest-company-close"),
        ) { Text("Fechar") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        picker.rows.forEachIndexed { index, company ->
            FilterChip(
                selected = edit.companyId == company.id,
                onClick = { edit.chooseCompany(company) },
                label = { Text(company.name) },
                modifier = Modifier.testTag("guest-company-$index"),
            )
        }
    }
    if (picker.loaded && picker.rows.isEmpty()) Text("Nenhuma empresa ativa encontrada.")
    if (picker.loading) Text("Buscando as empresas…")
    picker.error?.let { Warning(it, "guest-company-error") }
    if (picker.hasMore || picker.error != null) {
        OutlinedButton(
            onClick = picker::loadMore,
            enabled = !picker.loading,
            modifier = Modifier.testTag("guest-company-more"),
        ) { Text(if (picker.error != null) "Tentar de novo" else "Carregar mais") }
    }
}

/**
 * O formulário da aba Dados: os campos editáveis, o gênero e a UF por escolha, o endereço, as preferências, a restrição
 * alimentar (travada sem o consentimento ativo) e os avisos antes do envio.
 */
@Composable
internal fun GuestDataForm(edit: GuestEditState) {
    val fields = edit.form.fields.associateBy { it.name }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("fullName", "socialName", "email", "phone", "birthDate", "nationality").forEach {
            FormTextField(fields.getValue(it), Modifier.fillMaxWidth())
        }
        FormTextField(fields.getValue("residenceCountry"), Modifier.fillMaxWidth())
        edit.residenceCountryWarning?.let { Warning(it, "guest-residence-warning") }
        Text("Gênero", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GuestText.GENDERS.forEach { value ->
                FilterChip(
                    selected = edit.gender == value,
                    onClick = { edit.selectGender(value) },
                    label = { Text(GuestText.genderChoice(value)) },
                    modifier = Modifier.testTag("guest-gender-${value.ifEmpty { "none" }}"),
                )
            }
        }
        if (edit.showsGenderDescription) FormTextField(fields.getValue("genderDescription"), Modifier.fillMaxWidth())
        edit.genderDescriptionWarning?.let { Warning(it, "guest-gender-warning") }
        FormTextField(fields.getValue("notes"), Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = edit.vip,
                onCheckedChange = { edit.vip = it },
                modifier = Modifier.testTag("guest-vip"),
            )
            Text("VIP")
        }
        CompanyBlock(edit)
        AddressBlock(edit)
        Text("Preferências", style = MaterialTheme.typography.titleSmall)
        listOf("preferences.floor", "preferences.bed", "preferences.pillow").forEach {
            FormTextField(fields.getValue(it), Modifier.fillMaxWidth())
        }
        if (edit.dietaryLocked) {
            Line(
                "Restrição alimentar",
                edit.form.fields
                    .first { it.name == "dietaryRestrictions" }
                    .text,
            )
            edit.dietaryHint?.let { Text(it, modifier = Modifier.testTag("guest-dietary-hint")) }
            fields.getValue("dietaryRestrictions").error?.let { Warning(it, "error-dietaryRestrictions") }
        } else {
            FormTextField(fields.getValue("dietaryRestrictions"), Modifier.fillMaxWidth())
        }
        FormErrorBanner(edit.form)
        if (edit.busy) Text("Salvando…")
        edit.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("guest-edit-message"))
        }
    }
}

/** O endereço: tudo ou nada, com a UF numa lista fechada e "Remover endereço". */
@Composable
private fun AddressBlock(edit: GuestEditState) {
    val fields = edit.form.fields.associateBy { it.name }
    Text("Endereço", style = MaterialTheme.typography.titleSmall)
    listOf("address.street", "address.number", "address.complement", "address.district", "address.city")
        .forEach { FormTextField(fields.getValue(it), Modifier.fillMaxWidth()) }
    FormTextField(fields.getValue("address.ibgeCityCode"), Modifier.fillMaxWidth())
    Text("UF", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        GuestText.STATES.forEach { uf ->
            FilterChip(
                selected = edit.uf == uf,
                onClick = { edit.selectState(uf) },
                label = { Text(uf) },
                modifier = Modifier.testTag("guest-state-$uf"),
            )
        }
    }
    fields.getValue("address.state").error?.let { Warning(it, "error-address.state") }
    FormTextField(fields.getValue("address.postalCode"), Modifier.fillMaxWidth())
    edit.addressMessage?.let { Warning(it, "guest-address-message") }
    OutlinedButton(
        onClick = edit::removeAddress,
        enabled = edit.hasAddress,
        modifier = Modifier.testTag("guest-address-remove"),
    ) { Text("Remover endereço") }
}

@Composable
private fun Line(
    label: String,
    value: String?,
) {
    Text("$label: ${value?.takeIf { it.isNotBlank() } ?: GuestText.NOT_FILLED}")
}

@Composable
private fun Warning(
    text: String,
    tag: String,
) {
    Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(tag))
}

private fun Option<String?>.text(): String? = (this as? Option.Some)?.value
