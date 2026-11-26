package com.zeny.desktop.app.guests

import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.AttachmentContent
import com.zeny.desktop.core.facade.AttachmentIntent
import com.zeny.desktop.core.facade.AttachmentUpload
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.core.facade.FnrhChoice
import com.zeny.desktop.core.facade.GuestDataExport
import com.zeny.desktop.core.facade.GuestDocumentInput
import com.zeny.desktop.core.facade.GuestProfileEdit
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.GuestWriteResult
import com.zeny.desktop.core.facade.RevealedDocument
import com.zeny.desktop.core.facade.SensitiveDataInput
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.ConsentResponse
import com.zeny.desktop.sdk.model.DuplicateCandidateResponse
import com.zeny.desktop.sdk.model.GuestAttachmentResponse
import com.zeny.desktop.sdk.model.GuestResponse

/**
 * A porta da área Hóspedes: a busca, o perfil com o `ETag`, a edição da aba Dados, os documentos da aba Documentos,
 * os dados sensíveis da aba Dados FNRH, os consentimentos da aba Consentimentos, os anexos da aba Anexos e os
 * candidatos a duplicado com a mesclagem do diálogo "Duplicados" e a lista de restrição. Os testes usam um falso.
 */
@Suppress("TooManyFunctions") // porta que espelha as operações de hóspede sobre o `core`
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

    /** Uma página das empresas ativas por nome, para escolher a empresa do hóspede (exige `guests.companies.read`). */
    suspend fun activeCompanies(
        name: String?,
        cursor: String?,
    ): Page<CompanyChoice>

    /** A empresa pelo id, ativa ou não, para mostrar o nome da vinculada (exige `guests.companies.read`). */
    suspend fun company(companyId: String): CompanyChoice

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

    /**
     * Grava raça/cor e deficiência; os dois vão sempre, e o vazio (`null`) apaga o gravado. Os valores nunca voltam:
     * a versão nova do perfil, com o `ETag` novo, só traz `hasSensitiveData`.
     */
    suspend fun recordSensitiveData(
        guestId: String,
        input: SensitiveDataInput,
    ): GuestVersion

    /** As escolhas de deficiência dos domínios da FNRH (exige `fnrh.domains.read`). */
    suspend fun disabilityChoices(): List<FnrhChoice>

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

    /** Os anexos do perfil; `purpose` e `contentType` são texto do servidor. */
    suspend fun attachments(guestId: String): List<GuestAttachmentResponse>

    /**
     * Envia o arquivo e o vincula ao perfil com o `clientFileId` da [intent]: a nova tentativa da mesma intenção não
     * duplica o anexo. Não muda a versão do perfil.
     */
    suspend fun uploadAttachment(
        guestId: String,
        input: AttachmentUpload,
        intent: AttachmentIntent,
    ): GuestAttachmentResponse

    /** Retira o anexo: o servidor apaga o arquivo do armazenamento. Não muda a versão do perfil. */
    suspend fun removeAttachment(
        guestId: String,
        fileId: String,
    )

    /** O conteúdo do anexo, pela URL assinada contra o servidor configurado; só em memória. */
    suspend fun downloadAttachment(fileId: String): AttachmentContent

    /** O dia operacional e o fuso do hotel, para mostrar os instantes dos consentimentos e dos anexos. */
    suspend fun businessDay(): BusinessDay

    /** Uma página dos pares candidatos a duplicado a partir do [cursor] (nulo é a primeira); documentos mascarados. */
    suspend fun duplicateCandidates(cursor: String?): Page<DuplicateCandidateResponse>

    /**
     * Absorve [mergedGuestId] no [survivor], com o `ETag` dele no `If-Match`; [takeFromMerged] são os campos (valores
     * seriais) que vêm do absorvido, `[]` sem escolha. Irreversível. Devolve o perfil inteiro ou o resumo, conforme a
     * permissão.
     */
    suspend fun mergeGuests(
        survivor: GuestVersion,
        mergedGuestId: String,
        takeFromMerged: Set<String>,
    ): GuestWriteResult

    /**
     * Inclui o hóspede na lista de restrição, ou troca o motivo, com o [reason] já aparado; exige
     * `guests.restrictions.manage`. Devolve o perfil inteiro ou o resumo, conforme a permissão.
     */
    suspend fun restrictGuest(
        guestId: String,
        reason: String,
    ): GuestWriteResult

    /** Retira o hóspede da lista de restrição; fora da lista, não muda nada. Devolve o perfil inteiro ou o resumo. */
    suspend fun liftGuestRestriction(guestId: String): GuestWriteResult

    /**
     * A exportação dos dados do titular (LGPD), como ação que pode pedir aprovação de superior: devolve os bytes que o
     * servidor mandou, só em memória. Não muda a versão do perfil.
     */
    fun exportGuestData(guestId: String): ApprovableAction<GuestDataExport>

    /**
     * A anonimização do perfil (LGPD, irreversível), como ação que pode pedir aprovação de superior: devolve a versão
     * nova, com `etag` vazio se o servidor não mandou `ETag`.
     */
    fun anonymizeGuest(guestId: String): ApprovableAction<GuestVersion>
}
