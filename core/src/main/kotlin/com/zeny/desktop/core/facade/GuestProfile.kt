package com.zeny.desktop.core.facade

import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.GuestResponse

/** O perfil com o `ETag` da resposta, que a edição devolve no `If-Match`. O `toString` não mostra o perfil. */
data class GuestVersion(
    val guest: GuestResponse,
    val etag: String,
) {
    override fun toString(): String = "GuestVersion(***)"
}

/**
 * Os campos que a aba Dados edita. Texto em branco vira "sem valor" (`null` explícito no `PUT`). `gender` é o valor
 * serial do enum (`FEMALE`, `MALE`, `OTHER`, `NOT_INFORMED`) ou `null`. O [address], as [preferences] e as
 * [dietaryRestrictions] e o [companyId] (`null` = sem empresa) não têm valor padrão: nenhum chamador apaga por
 * omissão (ADR 0014). É dado pessoal: o
 * `toString` não mostra nada.
 */
data class GuestProfileEdit(
    val fullName: String,
    val socialName: String?,
    val email: String?,
    val phone: String?,
    val birthDate: BusinessDate?,
    val nationality: String?,
    val residenceCountry: String?,
    val gender: String?,
    val genderDescription: String?,
    val notes: String?,
    val vip: Boolean,
    val address: GuestAddressInput?,
    val preferences: GuestPreferencesInput,
    val dietaryRestrictions: String?,
    val companyId: String?,
) {
    override fun toString(): String = "GuestProfileEdit(***)"
}

/** O endereço em texto; [state] é a UF serial (`SP`…) e [complement] em branco vira `null`. `toString` sem o dado. */
data class GuestAddressInput(
    val street: String,
    val number: String,
    val complement: String?,
    val district: String,
    val city: String,
    val ibgeCityCode: String,
    val state: String,
    val postalCode: String,
) {
    override fun toString(): String = "GuestAddressInput(***)"
}

/** As preferências em texto; em branco vira `null`. O `toString` não mostra nada. */
data class GuestPreferencesInput(
    val bed: String?,
    val floor: String?,
    val pillow: String?,
) {
    override fun toString(): String = "GuestPreferencesInput(***)"
}

/**
 * Raça/cor (valor serial do enum, ou `null`) e o código de deficiência da FNRH (ou `null`); vazio vira `null`, que o
 * servidor grava como "apagar". O `toString` não mostra nada.
 */
data class SensitiveDataInput(
    val raceColor: String?,
    val disability: String?,
) {
    override fun toString(): String = "SensitiveDataInput(***)"
}

/** Uma escolha de domínio da FNRH: o código que o servidor entende e o rótulo para a tela. */
data class FnrhChoice(
    val code: String,
    val label: String,
)

/** Um documento a acrescentar ao perfil; o `toString` não mostra o número. */
data class GuestDocumentInput(
    val type: String,
    val number: String,
    val issuingCountry: String?,
) {
    override fun toString(): String = "GuestDocumentInput(type=$type)"
}

/** O número completo de um documento, revelado a pedido; o `toString` não mostra o número. */
class RevealedDocument(
    val documentId: String,
    val type: String,
    val issuingCountry: String,
    val number: String,
) {
    override fun toString(): String = "RevealedDocument(documentId=$documentId, type=$type)"
}
