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
 * serial do enum (`FEMALE`, `MALE`, `OTHER`, `NOT_INFORMED`) ou `null`. É dado pessoal: o `toString` não mostra nada.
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
) {
    override fun toString(): String = "GuestProfileEdit(***)"
}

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
