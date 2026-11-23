package com.zeny.desktop.app.guests

import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.GuestDocumentInput
import com.zeny.desktop.core.facade.GuestProfileEdit
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.RevealedDocument
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.ConsentResponse
import com.zeny.desktop.sdk.model.GuestResponse

/**
 * A porta da área Hóspedes: a busca, o perfil com o `ETag`, a edição da aba Dados, os documentos da aba Documentos e
 * os consentimentos da aba Consentimentos. Os testes usam um falso.
 */
interface GuestSource {
    /** Uma página da busca por nome a partir do [cursor] (nulo é a primeira). */
    suspend fun searchByName(
        name: String,
        cursor: String?,
    ): Page<GuestResponse>

    /** A busca por documento; o número vai só no corpo da requisição. */
    suspend fun searchByDocument(
        type: String,
        number: String,
        issuingCountry: String?,
    ): List<GuestResponse>

    suspend fun profile(id: String): GuestVersion

    /** Troca o perfil com o `ETag` de [current] no `If-Match`; devolve a versão nova. */
    suspend fun update(
        current: GuestVersion,
        edit: GuestProfileEdit,
    ): GuestVersion

    /** Acrescenta um documento; devolve a versão nova do perfil, com o `ETag` novo. */
    suspend fun addDocument(
        guestId: String,
        input: GuestDocumentInput,
    ): GuestVersion

    /** Retira um documento; devolve a versão nova do perfil, com o `ETag` novo. */
    suspend fun removeDocument(
        guestId: String,
        documentId: String,
    ): GuestVersion

    /** O número completo do documento; o servidor registra o acesso na trilha de auditoria. */
    suspend fun revealDocument(
        guestId: String,
        documentId: String,
    ): RevealedDocument

    /** Todos os consentimentos do hóspede, ativos, revogados e substituídos. */
    suspend fun consents(guestId: String): List<ConsentResponse>

    /** Concede [purpose] pela [source] (valores seriais); a resposta não traz `ETag`, mas a versão do perfil sobe. */
    suspend fun grantConsent(
        guestId: String,
        purpose: String,
        source: String,
    ): ConsentResponse

    /** Revoga o consentimento pela [source]; revogar `DIETARY_RESTRICTIONS` apaga a restrição alimentar. */
    suspend fun revokeConsent(
        guestId: String,
        consentId: String,
        source: String,
    ): ConsentResponse

    /** O dia operacional e o fuso do hotel, para mostrar os instantes dos consentimentos. */
    suspend fun businessDay(): BusinessDay
}
