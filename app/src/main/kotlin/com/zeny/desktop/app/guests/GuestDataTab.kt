package com.zeny.desktop.app.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.design.form.FormErrorBanner
import com.zeny.desktop.design.form.FormTextField
import com.zeny.desktop.sdk.model.GuestAddressDto
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option

/** Os dados editáveis do perfil, só para leitura; o gênero e a situação, pelos rótulos em pt-BR. */
@Composable
internal fun GuestDataView(guest: GuestResponse) {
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
        Line("Situação", GuestText.status(guest.status))
    }
}

/** O que esta etapa não edita: aparece só para leitura e a fachada o reenvia com o valor lido. */
@Composable
internal fun GuestReadOnlyData(guest: GuestResponse) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Só leitura", style = MaterialTheme.typography.titleSmall)
        Line("Endereço", (guest.address as? Option.Some)?.value?.let(::addressText))
        Line("Preferências", preferencesText(guest))
        Line("Restrição alimentar", guest.dietaryRestrictions.text())
        Line("Empresa", "Empresa vinculada".takeIf { (guest.companyId as? Option.Some)?.value != null })
    }
}

/** A aba Documentos: os documentos com o número mascarado que o servidor manda. */
@Composable
internal fun GuestDocumentsList(guest: GuestResponse) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("guest-documents")) {
        if (guest.documents.isEmpty()) Text("Nenhum documento.")
        guest.documents.forEach {
            Text(
                "${ReceptionText.document(it.type.value, it.maskedNumber)} · ${it.issuingCountry}",
                modifier = Modifier.testTag("guest-document-${it.id}"),
            )
        }
    }
}

/** O formulário da aba Dados: os campos editáveis, o gênero por escolha e os avisos antes do envio. */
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
        FormErrorBanner(edit.form)
        if (edit.busy) Text("Salvando…")
        edit.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("guest-edit-message"))
        }
    }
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

private fun addressText(address: GuestAddressDto): String {
    val complement = (address.complement as? Option.Some)?.value?.let { " - $it" }.orEmpty()
    return "${address.street}, ${address.number}$complement, ${address.district}, " +
        "${address.city}/${address.state.value}, CEP ${address.postalCode}"
}

private fun preferencesText(guest: GuestResponse): String? {
    val preferences = guest.preferences
    return listOfNotNull(
        preferences.floor.text()?.let { "Andar: $it" },
        preferences.bed.text()?.let { "Cama: $it" },
        preferences.pillow.text()?.let { "Travesseiro: $it" },
    ).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
