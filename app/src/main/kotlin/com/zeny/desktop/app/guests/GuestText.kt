package com.zeny.desktop.app.guests

import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.sdk.model.DuplicateCandidateResponse
import com.zeny.desktop.sdk.model.GuestAddressDto
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
import java.util.Locale

private const val KILOBYTE = 1024.0
private const val MEGABYTE = KILOBYTE * 1024
private const val DECIMAL = 10

/**
 * Os textos da área Hóspedes. O gênero, o tipo de documento, a situação, a UF, a raça/cor, a finalidade e a origem do
 * consentimento, o motivo do par de duplicados e os campos da mesclagem são enums fechados do contrato; a finalidade do
 * anexo é texto do servidor.
 */
@Suppress("TooManyFunctions") // um rótulo por enum ou texto do contrato
internal object GuestText {
    const val SHORT_NAME = "Digite ao menos 2 letras do nome."
    const val NEED_NUMBER = "Informe o número do documento."
    const val NEED_COUNTRY = "Informe o país emissor."
    const val BAD_COUNTRY = "Use 2 letras, como AR."
    const val NO_RESULTS = "Nenhum hóspede encontrado."
    const val NEED_NAME = "Informe o nome completo."
    const val NAME_TOO_LONG = "Use até 200 caracteres."
    const val NEED_GENDER_DESCRIPTION = "Descreva o gênero."
    const val GENDER_DESCRIPTION_TOO_LONG = "Use até 100 caracteres."
    const val GENDER_DESCRIPTION_WILL_BE_CLEARED = "Ao salvar, a descrição do gênero será apagada."
    const val ADDRESS_NEEDS_BRAZIL =
        "O endereço é brasileiro: com outro país de residência, o servidor recusa a alteração."
    const val UNAVAILABLE = "Hóspedes indisponível nesta conexão."
    const val MERGED = "Este perfil foi unificado a outro e não pode ser alterado."
    const val ANONYMIZED = "Os dados deste hóspede foram anonimizados; o perfil não pode ser alterado."
    const val SAVED = "Perfil salvo."
    const val REVEAL_AUDITED = "Este acesso fica registrado na trilha de auditoria"
    const val FINISH_EDIT_FIRST = "Conclua ou cancele a edição dos Dados."
    const val NOT_FILLED = "—"
    const val WAIT_WRITE = "Aguarde a gravação terminar para editar."
    const val WAIT_OTHER_WRITE = "Aguarde a outra gravação do perfil terminar."
    const val REREAD_FAILED = "Não foi possível reler o perfil. Feche e abra de novo antes de editar."
    const val NEED_ADDRESS_FIELD = "Preencha para gravar o endereço, ou remova o endereço."
    const val BAD_POSTAL_CODE = "Use o CEP com 8 dígitos, como 88010-000."
    const val BAD_IBGE_CODE = "Use os 7 dígitos do código IBGE do município."
    const val PREFERENCE_TOO_LONG = "Use até 60 caracteres."
    const val DIETARY_TOO_LONG = "Use até 500 caracteres."
    const val DIETARY_NEEDS_CONSENT = "Exige o consentimento \"Restrições alimentares\" ativo."
    const val DIETARY_REVOKE_WARNING = "Revogar apaga as restrições alimentares gravadas."
    const val CHOOSE_PURPOSE_AND_SOURCE = "Escolha a finalidade e a origem."
    const val NO_CONSENTS = "Nenhum consentimento registrado."
    const val SENSITIVE_RECORDED = "Dados sensíveis gravados"
    const val NO_SENSITIVE_RECORDED = "Nenhum dado sensível gravado"
    const val SENSITIVE_SAVED = "Gravação concluída."
    const val SENSITIVE_OVERWRITE = "Gravar substitui os dois valores; o que ficar em branco é apagado."
    const val SENSITIVE_ERASE = "Apagar os dados sensíveis gravados?"
    const val RESTRICTION_TITLE = "Lista de restrição"
    const val RESTRICTED = "Hóspede na lista de restrição"
    const val NEED_RESTRICTION_REASON = "Informe o motivo."
    const val RESTRICTION_REASON_TOO_LONG = "O motivo tem no máximo 500 caracteres."
    const val LIFT_RESTRICTION_QUESTION = "Retirar o hóspede da lista de restrição?"
    const val RESTRICTION_NOT_SENT = "A alteração da lista de restrição não foi enviada."
    const val RESTRICTION_NOT_CONFIRMED = "Não foi possível confirmar a alteração da lista de restrição."
    const val BLANK = "Em branco"
    const val NO_ATTACHMENTS = "Nenhum anexo registrado."
    const val ATTACHMENT_SENT = "Arquivo enviado."
    const val ATTACHMENT_REMOVE_CONFIRM = "Retirar o anexo? O arquivo é apagado e não pode ser recuperado."
    const val CHOOSE_ATTACHMENT_PURPOSE = "Escolha a finalidade do arquivo."
    const val ATTACHMENT_TOO_LARGE = "O arquivo passa de 10 MB."
    const val ATTACHMENT_EMPTY = "O arquivo está vazio."
    const val ATTACHMENT_UNREADABLE = "Não foi possível ler o arquivo escolhido."
    const val ATTACHMENT_PHOTO_EXTENSION = "Para esta finalidade, escolha um arquivo JPG, JPEG ou PNG."
    const val ATTACHMENT_PDF_EXTENSION = "Para esta finalidade, escolha um arquivo PDF."
    const val ATTACHMENT_NOT_OPENED = "Não foi possível abrir o arquivo."
    const val ATTACHMENT_SAVE_NOTICE = "O arquivo contém dados pessoais do hóspede. Guarde-o só em local protegido."

    const val DUPLICATES = "Duplicados"
    const val NO_DUPLICATES = "Nenhum par de duplicados."
    const val MERGED_OK = "Perfis unificados."
    const val MERGE_IRREVERSIBLE = "O perfil absorvido fica como unificado e não volta."

    /** Regra do servidor (`takeFromMerged`): vale também para os campos sem caixa, como os sensíveis. */
    const val MERGE_FILLS_EMPTY_FIELDS =
        "Os campos vazios do perfil que fica recebem os do absorvido, mesmo sem marcar."

    /** A fachada recusou o pedido antes da rede: nada foi enviado, e a comparação continua aberta. */
    const val MERGE_NOT_SENT = "A mesclagem não foi enviada."
    const val RESTRICTION_PROPAGATES = "A restrição do perfil absorvido passa ao perfil que fica."
    const val MERGE_STALE = "Alguém alterou este registro; os dois perfis foram relidos. Revise e mescle de novo."
    const val MERGE_STALE_NOT_RELOADED =
        "Alguém alterou este registro, e não foi possível reler os perfis. Compare de novo."
    const val DUPLICATES_REREAD = "A lista de duplicados foi relida."

    /**
     * A confirmação da mesclagem: nomeia o perfil que fica e o que será absorvido e, como duplicados costumam ter o
     * mesmo nome, diz a coluna de cada um na comparação e os documentos mascarados. Lembra que os campos vazios do
     * sobrevivente recebem os do absorvido mesmo sem caixa marcada.
     */
    fun mergeConfirmation(
        survivor: GuestResponse,
        survivorIsFirst: Boolean,
        absorbed: GuestResponse,
    ): String =
        "Fica o perfil de ${mergeSide(survivor, survivorIsFirst)}; " +
            "o de ${mergeSide(absorbed, !survivorIsFirst)}, será absorvido. " +
            "$MERGE_FILLS_EMPTY_FIELDS $MERGE_IRREVERSIBLE"

    private fun mergeSide(
        guest: GuestResponse,
        left: Boolean,
    ): String {
        val side = if (left) "à esquerda" else "à direita"
        return "${guest.fullName}, $side (${documents(guest).ifEmpty { "sem documento" }})"
    }

    fun reason(reason: DuplicateCandidateResponse.ReasonsItem): String =
        when (reason) {
            DuplicateCandidateResponse.ReasonsItem.DOCUMENT -> "Documento igual"
            DuplicateCandidateResponse.ReasonsItem.EMAIL -> "Mesmo e-mail"
        }

    /**
     * As caixas do `takeFromMerged`, na ordem da tela: o valor serial e o rótulo, cada uma com o campo visível na
     * comparação. Ficam de fora `COMPANY` (a empresa ainda não tem nome legível), `SENSITIVE_DATA` (os valores nunca
     * voltam pela API) e `DIETARY_RESTRICTIONS` (dado de saúde preso ao consentimento do perfil).
     */
    val TAKE_FROM_MERGED: List<Pair<String, String>> =
        listOf(
            "FULL_NAME" to "Nome completo",
            "SOCIAL_NAME" to "Nome social",
            "NATIONALITY" to "Nacionalidade",
            "BIRTH_DATE" to "Nascimento",
            "GENDER" to "Gênero (com a descrição)",
            "EMAIL" to "E-mail",
            "PHONE" to "Telefone",
            "RESIDENCE" to "País de residência e endereço",
            "PREFERENCES" to "Preferências",
            "NOTES" to "Observações",
        )

    /** O gênero com a descrição, quando há: "Outro (descrição)". */
    fun genderWithDescription(guest: GuestResponse): String? {
        val gender = (guest.gender as? Option.Some)?.value ?: return null
        val description = (guest.genderDescription as? Option.Some)?.value?.takeIf { it.isNotBlank() }
        return gender(gender.value) + description?.let { " ($it)" }.orEmpty()
    }

    fun address(address: GuestAddressDto): String {
        val complement = (address.complement as? Option.Some)?.value?.let { " - $it" }.orEmpty()
        return "${address.street}, ${address.number}$complement, ${address.district}, " +
            "${address.city}/${address.state.value}, CEP ${address.postalCode}"
    }

    fun preferences(guest: GuestResponse): String? {
        val preferences = guest.preferences
        return listOfNotNull(
            (preferences.floor as? Option.Some)?.value?.let { "Andar: $it" },
            (preferences.bed as? Option.Some)?.value?.let { "Cama: $it" },
            (preferences.pillow as? Option.Some)?.value?.let { "Travesseiro: $it" },
        ).takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /** O campo "Empresa" sem o nome (sem `guests.companies.read`, ou com a leitura do nome falhando). */
    const val COMPANY_LINKED = "Empresa vinculada"

    const val NO_COMPANY = "Sem empresa"
    const val CHOOSE_COMPANY = "Escolher empresa"
    const val CHANGE_COMPANY = "Trocar"

    /** O nome da empresa vinculada; a desativada leva o aviso, porque só sai se o usuário a trocar ou tirar. */
    fun companyName(company: CompanyChoice): String =
        if (company.active) company.name else "${company.name} (desativada)"

    /** O aviso do `412`, depois de reler o perfil: a tela já recarregou, então não manda recarregar. */
    const val STALE = "Alguém alterou este registro; o perfil foi recarregado. Revise e salve de novo."

    /** O aviso do `412` quando a releitura falhou: o perfil na tela é o antigo. */
    const val STALE_NOT_RELOADED = "Alguém alterou este registro, e não foi possível recarregar o perfil."

    private val genders =
        mapOf(
            "FEMALE" to "Feminino",
            "MALE" to "Masculino",
            "OTHER" to "Outro",
            "NOT_INFORMED" to "Prefere não informar",
        )

    /** Os gêneros oferecidos, na ordem da tela; vazio é "sem gênero" (`null` no `PUT`). */
    val GENDERS: List<String> = listOf("") + genders.keys

    fun gender(value: String): String = genders[value] ?: NOT_FILLED

    /** O rótulo de uma escolha de gênero na edição; vazio é "Não preenchido". */
    fun genderChoice(value: String): String = if (value.isEmpty()) "Não preenchido" else gender(value)

    private val raceColors =
        mapOf(
            "WHITE" to "Branca",
            "BLACK" to "Preta",
            "BROWN" to "Parda",
            "YELLOW" to "Amarela",
            "INDIGENOUS" to "Indígena",
            "NOT_DECLARED" to "Não declarada",
        )

    /** As escolhas de raça/cor da FNRH, na ordem da tela; vazio é "Em branco" (`null` na gravação). */
    val RACE_COLORS: List<String> = listOf("") + raceColors.keys

    fun raceColor(value: String): String = if (value.isEmpty()) BLANK else raceColors[value] ?: NOT_FILLED

    /** As UFs do endereço, na ordem do contrato (`GuestAddressDto.State`), mostradas pela sigla. */
    val STATES: List<String> =
        "RO AC AM RR PA AP TO MA PI CE RN PB PE AL SE BA MG ES RJ SP PR SC RS MS MT GO DF".split(" ")

    private val purposes = mapOf("MARKETING" to "Marketing", "DIETARY_RESTRICTIONS" to "Restrições alimentares")

    private val sources =
        mapOf(
            "IN_PERSON" to "Presencial",
            "PAPER_FORM" to "Formulário em papel",
            "PHONE" to "Telefone",
            "EMAIL" to "E-mail",
            "WEBSITE" to "Site",
        )

    /** As finalidades e as origens do consentimento, na ordem da tela. */
    val PURPOSES: List<String> = purposes.keys.toList()
    val SOURCES: List<String> = sources.keys.toList()

    const val EXPORT_WARNING =
        "O arquivo traz todos os dados pessoais do hóspede guardados no sistema, inclusive os números dos " +
            "documentos e os dados sensíveis. Guarde-o só em local protegido e entregue-o apenas ao titular."
    const val ANONYMIZE_WARNING =
        "A anonimização não tem volta. Saem o nome, os contatos, o endereço, a data de nascimento, o gênero, os " +
            "documentos, os anexos, as preferências, as observações, as restrições alimentares, os dados sensíveis, " +
            "o vínculo com a empresa e a inclusão na lista de restrição. Ficam os consentimentos, a nacionalidade, " +
            "o país, a UF, o município e a marca VIP. Vale também para os perfis unificados a este."
    const val ANONYMIZE_WORD = "ANONIMIZAR"
    const val ANONYMIZED_OK = "Perfil anonimizado."
    const val ANONYMIZE_UNKNOWN = "Não foi possível confirmar a anonimização."
    const val RIGHTS_MERGED = "Faça o pedido no perfil atual."
    const val SAVE_ERROR = "Não foi possível salvar o arquivo."
    const val APPROVAL_PENDING = "Há outra aprovação em andamento. Conclua-a e tente de novo."
    private const val EXPORTED = "Dados exportados."
    private const val EXPORTED_ATTACHMENTS = " O conteúdo dos anexos não vai no arquivo: abra-os na aba Anexos."

    /** O aviso da exportação concluída; com anexos listados no pacote, lembra que o conteúdo deles não vai nele. */
    fun exported(hasAttachments: Boolean): String = if (hasAttachments) EXPORTED + EXPORTED_ATTACHMENTS else EXPORTED

    /** O aviso da lista de restrição, com ": <motivo>" quando o motivo é conhecido. */
    fun restricted(reason: String?): String = if (reason.isNullOrBlank()) RESTRICTED else "$RESTRICTED: $reason"

    /** "Hóspede na lista de restrição: <motivo>" do perfil, ou "—" fora da lista. */
    fun restrictionOf(guest: GuestResponse): String {
        val restriction = (guest.restriction as? Option.Some)?.value ?: return NOT_FILLED
        return restricted(restriction.reason)
    }

    fun purpose(value: String): String = purposes[value] ?: NOT_FILLED

    fun source(value: String): String = sources[value] ?: NOT_FILLED

    private val attachmentPurposes =
        mapOf(
            "guests.id-document-photo" to "Foto de documento",
            "guests.minor-authorization-photo" to "Foto de autorização de menor",
            "guests.document-pdf" to "Documento em PDF",
        )

    /** As finalidades de anexo oferecidas no envio, na ordem da tela. */
    val ATTACHMENT_PURPOSES: List<String> = attachmentPurposes.keys.toList()

    /** O rótulo da finalidade do anexo; a desconhecida aparece como "Outro (`VALOR`)". */
    fun attachmentPurpose(value: String): String = attachmentPurposes[value] ?: "Outro ($value)"

    private val attachmentShortNames =
        mapOf(
            "guests.id-document-photo" to "foto-documento",
            "guests.minor-authorization-photo" to "autorizacao-menor",
            "guests.document-pdf" to "documento",
        )

    private val attachmentExtensions =
        mapOf("image/png" to "png", "image/jpeg" to "jpg", "application/pdf" to "pdf")

    /**
     * O nome neutro do anexo salvo, sem nada do hóspede nem do arquivo original: `anexo-<finalidade curta>.<ext>`,
     * com a extensão pelo tipo do conteúdo (`bin` para o desconhecido) e só `anexo.<ext>` para a finalidade
     * desconhecida.
     */
    fun attachmentFileName(
        purpose: String,
        contentType: String?,
    ): String {
        val extension = attachmentExtensions[mediaType(contentType)] ?: "bin"
        return attachmentShortNames[purpose]?.let { "anexo-$it.$extension" } ?: "anexo.$extension"
    }

    /** O tipo do conteúdo sem parâmetros, em minúsculas. */
    fun mediaType(contentType: String?): String? =
        contentType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)

    /**
     * O tamanho legível: bytes abaixo de 1 KB ("1 byte" no singular), depois KB e MB com uma casa decimal; o que
     * arredondaria para "1024,0 KB" já aparece em MB.
     */
    fun size(bytes: Long): String {
        val locale = Locale.forLanguageTag("pt-BR")
        val kilobytes = bytes / KILOBYTE
        return when {
            bytes == 1L -> "1 byte"
            bytes < KILOBYTE -> "$bytes bytes"
            Math.round(kilobytes * DECIMAL) < KILOBYTE * DECIMAL -> String.format(locale, "%.1f KB", kilobytes)
            else -> String.format(locale, "%.1f MB", bytes / MEGABYTE)
        }
    }

    fun documentType(type: String): String = ReceptionText.document(type, "").trim()

    fun status(status: GuestResponse.Status): String =
        when (status) {
            GuestResponse.Status.ACTIVE -> "Ativo"
            GuestResponse.Status.MERGED -> "Unificado"
            GuestResponse.Status.ANONYMIZED -> "Anonimizado"
        }

    /** Os documentos do perfil, só com o número mascarado que o servidor manda. */
    fun documents(guest: GuestResponse): String =
        guest.documents.joinToString(", ") { ReceptionText.document(it.type.value, it.maskedNumber) }
}
