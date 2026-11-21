package com.zeny.desktop.app.guests

import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.sdk.model.GuestResponse

/** Os textos da área Hóspedes. O gênero, o tipo de documento e a situação são enums fechados do contrato. */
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
        "O endereço gravado é brasileiro: com outro país de residência, o servidor recusa a alteração."
    const val UNAVAILABLE = "Hóspedes indisponível nesta conexão."
    const val MERGED = "Este perfil foi unificado a outro e não pode ser alterado."
    const val ANONYMIZED = "Os dados deste hóspede foram anonimizados; o perfil não pode ser alterado."
    const val SAVED = "Perfil salvo."
    const val REVEAL_AUDITED = "Este acesso fica registrado na trilha de auditoria"
    const val FINISH_EDIT_FIRST = "Conclua ou cancele a edição dos Dados."
    const val NOT_FILLED = "—"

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
