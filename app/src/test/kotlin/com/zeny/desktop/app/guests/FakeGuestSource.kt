package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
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
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.ConsentResponse
import com.zeny.desktop.sdk.model.DuplicateCandidateResponse
import com.zeny.desktop.sdk.model.GuestAddressDto
import com.zeny.desktop.sdk.model.GuestAttachmentResponse
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestPreferencesDto
import com.zeny.desktop.sdk.model.GuestResponse
import com.zeny.desktop.sdk.model.GuestRestrictionResponse
import com.zeny.desktop.sdk.model.GuestWriteSummaryResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import java.time.ZoneId
import kotlin.uuid.Uuid

internal val HOTEL_ZONE: ZoneId = ZoneId.of("America/Sao_Paulo")

/** Um consentimento para os testes; concedido em 20/11/2026 10:00 no fuso do hotel. */
@Suppress("LongParameterList") // um parâmetro por campo que os testes variam
internal fun consent(
    guestId: Uuid,
    purpose: ConsentResponse.Purpose = ConsentResponse.Purpose.MARKETING,
    active: Boolean = true,
    revokedAt: String? = null,
    revokedSource: ConsentResponse.RevokedSource? = null,
    supersededAt: String? = null,
) = ConsentResponse(
    active = active,
    grantedAt = "2026-11-20T13:00:00Z",
    grantedSource = ConsentResponse.GrantedSource.IN_PERSON,
    guestId = guestId,
    id = Uuid.random(),
    purpose = purpose,
    revokedAt = Option.Some(revokedAt),
    revokedSource = Option.Some(revokedSource),
    supersededAt = Option.Some(supersededAt),
)

/** Um anexo para os testes; vinculado em 20/11/2026 10:00 no fuso do hotel. */
internal fun attachment(
    guestId: Uuid,
    purpose: String = "guests.id-document-photo",
    sizeBytes: Long = 1536,
    contentType: String = "image/png",
    fileId: Uuid = Uuid.random(),
) = GuestAttachmentResponse(
    attachedAt = "2026-11-20T13:00:00Z",
    contentType = contentType,
    fileId = fileId,
    guestId = guestId,
    purpose = purpose,
    sizeBytes = sizeBytes,
    uploadedAt = "2026-11-20T13:00:00Z",
)

/** Um envio de anexo como a porta o recebeu: a finalidade, a extensão, os bytes e o `clientFileId` da intenção. */
internal class UploadCall(
    val guestId: String,
    val purpose: String,
    val extension: String,
    val bytes: ByteArray,
    val clientFileId: String,
)

/** As escolhas de deficiência como a fachada as monta: as opções sem o `SIM`, depois os tipos. */
internal val DISABILITIES =
    listOf(
        FnrhChoice("NAO", "Não possui"),
        FnrhChoice("NAOINFORMAR", "Não informar"),
        FnrhChoice("FISICA", "Física"),
        FnrhChoice("VISUAL", "Visual"),
    )

internal val SAMPLE_ADDRESS =
    GuestAddressDto(
        city = "Florianópolis",
        district = "Centro",
        ibgeCityCode = "4205407",
        number = "100",
        postalCode = "88010000",
        state = GuestAddressDto.State.SC,
        street = "Rua das Flores",
    )

/** Um perfil de hóspede para os testes; só os campos que a área usa. */
@Suppress("LongParameterList") // um parâmetro por campo que os testes variam
internal fun guest(
    id: Uuid = Uuid.random(),
    fullName: String = "Maria Teste",
    gender: GuestResponse.Gender? = null,
    genderDescription: String? = null,
    vip: Boolean = false,
    residenceCountry: String? = "BR",
    address: GuestAddressDto? = null,
    status: GuestResponse.Status = GuestResponse.Status.ACTIVE,
    mergedInto: Uuid? = null,
    documents: List<Pair<GuestDocumentResponse.Type, String>> = emptyList(),
    hasSensitiveData: Boolean = false,
) = GuestResponse(
    address = Option.Some(address),
    createdAt = "2026-11-01T10:00:00Z",
    documents =
        documents.map { (type, masked) ->
            GuestDocumentResponse(
                createdAt = "2026-11-01T10:00:00Z",
                id = Uuid.random(),
                issuingCountry = "BR",
                maskedNumber = masked,
                type = type,
            )
        },
    fullName = fullName,
    gender = Option.Some(gender),
    genderDescription = Option.Some(genderDescription),
    hasSensitiveData = hasSensitiveData,
    id = id,
    mergedInto = Option.Some(mergedInto),
    preferences = GuestPreferencesDto(),
    residenceCountry = Option.Some(residenceCountry),
    status = status,
    updatedAt = "2026-11-01T10:00:00Z",
    vip = vip,
)

/** Um par candidato a duplicado para os testes. */
internal fun candidate(
    first: GuestResponse,
    second: GuestResponse,
    reasons: List<DuplicateCandidateResponse.ReasonsItem> = listOf(DuplicateCandidateResponse.ReasonsItem.DOCUMENT),
    documentTypes: List<DuplicateCandidateResponse.DocumentTypesItem> =
        listOf(DuplicateCandidateResponse.DocumentTypesItem.CPF),
) = DuplicateCandidateResponse(documentTypes = documentTypes, first = first, reasons = reasons, second = second)

/** Uma mesclagem como a porta a recebeu: o sobrevivente lido (com o `ETag`), o absorvido e os campos escolhidos. */
internal class MergeCall(
    val survivor: GuestVersion,
    val mergedGuestId: String,
    val takeFromMerged: Set<String>,
)

/** A porta falsa: guarda as chamadas e responde do que o teste preparou. */
internal class FakeGuestSource : GuestSource {
    val nameCalls = mutableListOf<Pair<String, String?>>()
    val documentCalls = mutableListOf<Triple<String, String, String?>>()
    val profileCalls = mutableListOf<String>()
    val updateCalls = mutableListOf<Pair<GuestVersion, GuestProfileEdit>>()

    /** As páginas da busca por nome, pelo cursor pedido. */
    val namePages = mutableMapOf<String?, Page<GuestResponse>>()
    var byDocument: List<GuestResponse> = emptyList()
    var searchFailure: ApiError? = null

    /** Os perfis por id; cada leitura devolve o que estiver aqui na hora. */
    val profiles = mutableMapOf<String, GuestVersion>()
    var profileFailure: ApiError? = null

    /** As falhas do `update`, uma por chamada, na ordem; sem falha, a versão sobe o `ETag`. */
    val updateFailures = ArrayDeque<ApiError>()

    /** As empresas ativas pelo cursor pedido e as empresas por id (ativas ou não). */
    val companyPages = mutableMapOf<String?, Page<CompanyChoice>>()
    val companies = mutableMapOf<String, CompanyChoice>()
    val activeCompanyCalls = mutableListOf<Pair<String?, String?>>()
    val companyCalls = mutableListOf<String>()
    var companyFailure: ApiError? = null

    /** Os portões das leituras de empresa por id, na ordem: cada leitura espera o primeiro que houver. */
    val companyGates = ArrayDeque<CompletableDeferred<Unit>>()

    val addCalls = mutableListOf<Pair<String, GuestDocumentInput>>()
    val removeCalls = mutableListOf<Pair<String, String>>()
    val revealCalls = mutableListOf<Pair<String, String>>()

    /** Os números completos por id de documento, que só o "Revelar" devolve. */
    val numbers = mutableMapOf<String, String>()

    /** A falha da próxima escrita de documento (acrescentar ou retirar) e a da próxima revelação. */
    var documentFailure: ApiError? = null
    var revealFailure: ApiError? = null

    /** Com o portão, a revelação espera o teste soltá-lo. */
    var revealGate: CompletableDeferred<Unit>? = null

    /** Com o portão, acrescentar e retirar esperam o teste soltá-lo. */
    var writeGate: CompletableDeferred<Unit>? = null

    /** Os portões das leituras do perfil, na ordem: cada leitura espera o primeiro que houver. */
    val profileGates = ArrayDeque<CompletableDeferred<Unit>>()

    /** Os consentimentos por id de hóspede; conceder e revogar mudam esta lista e sobem o `ETag` do perfil. */
    val consentLists = mutableMapOf<String, MutableList<ConsentResponse>>()
    val consentCalls = mutableListOf<String>()
    var consentsFailure: ApiError? = null
    var consentsGate: CompletableDeferred<Unit>? = null
    val grantCalls = mutableListOf<Triple<String, String, String>>()
    val revokeCalls = mutableListOf<Triple<String, String, String>>()

    /** A falha da próxima escrita de consentimento (conceder ou revogar). */
    var consentFailure: ApiError? = null

    /** Com o portão, conceder e revogar esperam o teste soltá-lo. */
    var consentGate: CompletableDeferred<Unit>? = null

    var zone: ZoneId? = HOTEL_ZONE

    /** Com o portão, o dia operacional (com o fuso) espera o teste soltá-lo. */
    var zoneGate: CompletableDeferred<Unit>? = null

    /** Os dados sensíveis gravados: só o pedido; a resposta, como no servidor, só traz `hasSensitiveData`. */
    val sensitiveCalls = mutableListOf<Pair<String, SensitiveDataInput>>()
    var sensitiveFailure: ApiError? = null

    /** Com o portão, a gravação dos dados sensíveis espera o teste soltá-lo. */
    var sensitiveGate: CompletableDeferred<Unit>? = null

    /** As escolhas de deficiência dos domínios da FNRH, e a falha da leitura delas. */
    var disabilities: List<FnrhChoice> = DISABILITIES
    var disabilitiesFailure: Exception? = null
    var disabilityCalls = 0

    /** Os anexos por id de hóspede; enviar acrescenta (o mesmo `clientFileId` não duplica) e retirar tira. */
    val attachmentLists = mutableMapOf<String, MutableList<GuestAttachmentResponse>>()
    val attachmentCalls = mutableListOf<String>()
    var attachmentsFailure: ApiError? = null
    val uploadCalls = mutableListOf<UploadCall>()
    val removeAttachmentCalls = mutableListOf<Pair<String, String>>()
    val downloadCalls = mutableListOf<String>()

    /** O conteúdo de cada anexo por id de arquivo, que só o download devolve. */
    val contents = mutableMapOf<String, AttachmentContent>()

    /** A falha do próximo envio e a da próxima retirada (uma vez cada). */
    var uploadFailure: ApiError? = null
    var removeAttachmentFailure: ApiError? = null

    /** Com o portão, enviar e retirar anexo esperam o teste soltá-lo. */
    var attachmentGate: CompletableDeferred<Unit>? = null

    /** A falha do próximo download (uma vez) e o portão que o faz esperar o teste. */
    var downloadFailure: ApiError? = null
    var downloadGate: CompletableDeferred<Unit>? = null

    /** As páginas dos candidatos a duplicado, pelo cursor pedido; a mesclagem tira delas os pares do absorvido. */
    val candidatePages = mutableMapOf<String?, Page<DuplicateCandidateResponse>>()
    val candidateCalls = mutableListOf<String?>()

    /** A falha da próxima leitura dos candidatos (uma vez). */
    var candidatesFailure: ApiError? = null

    /** Com o portão, a leitura dos candidatos espera o teste soltá-lo. */
    var candidatesGate: CompletableDeferred<Unit>? = null

    val mergeCalls = mutableListOf<MergeCall>()

    /** As falhas da mesclagem, uma por chamada, na ordem; sem falha, o absorvido fica `MERGED`. */
    val mergeFailures = ArrayDeque<ApiError>()

    /** Com o portão, a mesclagem espera o teste soltá-lo. */
    var mergeGate: CompletableDeferred<Unit>? = null

    /** Sem `guests.profiles.read`, o servidor responde só o resumo. */
    var mergeAnswersSummary = false

    /** As chamadas de restrição: `restrict` guarda o motivo; `lift` guarda `null`. */
    val restrictCalls = mutableListOf<Pair<String, String?>>()

    /** As falhas das escritas de restrição, uma por chamada, na ordem; sem falha, o perfil muda e o `ETag` sobe. */
    val restrictFailures = ArrayDeque<ApiError>()

    /** Com o portão, incluir e retirar da lista esperam o teste soltá-lo. */
    var restrictGate: CompletableDeferred<Unit>? = null

    /** Sem `guests.profiles.read`, o servidor responde só o resumo. */
    var restrictAnswersSummary = false

    /** Os ids pedidos à exportação (uma entrada por ação montada) e os tokens com que cada ação rodou. */
    val exportCalls = mutableListOf<String>()
    val exportTokens = mutableListOf<String?>()

    /** O pacote que a exportação devolve. */
    var exportPackage = GuestDataExport("{\"guestId\":\"x\"}".toByteArray(), hasAttachments = false)

    /** As falhas da exportação, uma por execução, na ordem. */
    val exportFailures = ArrayDeque<ApiError>()

    /** Com o portão, a execução da exportação espera o teste soltá-lo. */
    var exportGate: CompletableDeferred<Unit>? = null

    /** Sem token, a exportação responde `APPROVAL_REQUIRED`; com ele, conclui. */
    var exportNeedsApproval = false

    /** Os ids pedidos à anonimização (uma entrada por ação montada) e os tokens com que cada ação rodou. */
    val anonymizeCalls = mutableListOf<String>()
    val anonymizeTokens = mutableListOf<String?>()

    /** As falhas da anonimização, uma por execução, na ordem. */
    val anonymizeFailures = ArrayDeque<Throwable>()

    /** Com o portão, a execução da anonimização espera o teste soltá-lo. */
    var anonymizeGate: CompletableDeferred<Unit>? = null

    /** Sem token, a anonimização responde `APPROVAL_REQUIRED`; com ele, conclui. */
    var anonymizeNeedsApproval = false

    /** O servidor que não manda `ETag` na anonimização: o `etag` da versão devolvida vem vazio. */
    var anonymizeWithoutEtag = false

    private val uploadedByClientId = mutableMapOf<String, GuestAttachmentResponse>()

    override suspend fun searchByName(
        name: String,
        cursor: String?,
    ): Page<GuestResponse> {
        nameCalls += name to cursor
        searchFailure?.let { throw it }
        return namePages[cursor] ?: Page(emptyList(), null)
    }

    override suspend fun searchByDocument(
        type: String,
        number: String,
        issuingCountry: String?,
    ): List<GuestResponse> {
        documentCalls += Triple(type, number, issuingCountry)
        searchFailure?.let { throw it }
        return byDocument
    }

    override suspend fun activeCompanies(
        name: String?,
        cursor: String?,
    ): Page<CompanyChoice> {
        activeCompanyCalls += name to cursor
        companyFailure?.let { throw it }
        return companyPages[cursor] ?: Page(emptyList(), null)
    }

    override suspend fun company(companyId: String): CompanyChoice {
        companyCalls += companyId
        companyGates.removeFirstOrNull()?.await()
        companyFailure?.let { throw it }
        return companies[companyId] ?: throw ApiError.Problem(404, "COMPANY_NOT_FOUND", null, emptyList())
    }

    override suspend fun profile(id: String): GuestVersion {
        profileCalls += id
        profileGates.removeFirstOrNull()?.await()
        profileFailure?.let { throw it }
        return profiles[id] ?: throw ApiError.Problem(404, "GUEST_NOT_FOUND", null, emptyList())
    }

    override suspend fun update(
        current: GuestVersion,
        edit: GuestProfileEdit,
    ): GuestVersion {
        updateCalls += current to edit
        updateFailures.removeFirstOrNull()?.let { throw it }
        val next = (current.etag.trim('"').toIntOrNull() ?: 0) + 1
        val saved =
            current.guest.copy(
                fullName = edit.fullName,
                vip = edit.vip,
                gender = Option.Some(edit.gender?.let { GuestResponse.Gender.fromSerial(it) }),
                genderDescription = Option.Some(edit.genderDescription),
                residenceCountry = Option.Some(edit.residenceCountry),
            )
        return GuestVersion(saved, "\"$next\"").also { profiles[saved.id.toString()] = it }
    }

    override suspend fun addDocument(
        guestId: String,
        input: GuestDocumentInput,
    ): GuestVersion {
        addCalls += guestId to input
        writeGate?.await()
        documentFailure?.let {
            documentFailure = null
            throw it
        }
        val added =
            GuestDocumentResponse(
                createdAt = "2026-11-02T10:00:00Z",
                id = Uuid.random(),
                issuingCountry = input.issuingCountry ?: "BR",
                maskedNumber = "***${input.number.takeLast(2)}",
                type = GuestDocumentResponse.Type.fromSerial(input.type),
            )
        return bump(guestId) { it.copy(documents = it.documents + added) }
    }

    override suspend fun removeDocument(
        guestId: String,
        documentId: String,
    ): GuestVersion {
        removeCalls += guestId to documentId
        writeGate?.await()
        documentFailure?.let {
            documentFailure = null
            throw it
        }
        return bump(guestId) { guest ->
            guest.copy(documents = guest.documents.filter { it.id.toString() != documentId })
        }
    }

    override suspend fun revealDocument(
        guestId: String,
        documentId: String,
    ): RevealedDocument {
        revealCalls += guestId to documentId
        revealGate?.await()
        revealFailure?.let { throw it }
        val document =
            profiles
                .getValue(guestId)
                .guest.documents
                .first { it.id.toString() == documentId }
        return RevealedDocument(documentId, document.type.value, document.issuingCountry, numbers.getValue(documentId))
    }

    override suspend fun consents(guestId: String): List<ConsentResponse> {
        consentCalls += guestId
        consentsGate?.await()
        consentsFailure?.let { throw it }
        return consentLists[guestId].orEmpty().toList()
    }

    override suspend fun grantConsent(
        guestId: String,
        purpose: String,
        source: String,
    ): ConsentResponse {
        grantCalls += Triple(guestId, purpose, source)
        consentWrite()
        val granted =
            consent(Uuid.parse(guestId), ConsentResponse.Purpose.fromSerial(purpose)).copy(
                grantedSource = ConsentResponse.GrantedSource.fromSerial(source),
            )
        consentLists.getOrPut(guestId) { mutableListOf() } += granted
        bump(guestId) { it }
        return granted
    }

    override suspend fun revokeConsent(
        guestId: String,
        consentId: String,
        source: String,
    ): ConsentResponse {
        revokeCalls += Triple(guestId, consentId, source)
        consentWrite()
        val list = consentLists.getValue(guestId)
        val index = list.indexOfFirst { it.id.toString() == consentId }
        val revoked =
            list[index].copy(
                active = false,
                revokedAt = Option.Some("2026-11-21T12:00:00Z"),
                revokedSource = Option.Some(ConsentResponse.RevokedSource.fromSerial(source)),
            )
        list[index] = revoked
        val dietary = revoked.purpose == ConsentResponse.Purpose.DIETARY_RESTRICTIONS
        bump(guestId) { if (dietary) it.copy(dietaryRestrictions = Option.Some(null)) else it }
        return revoked
    }

    override suspend fun recordSensitiveData(
        guestId: String,
        input: SensitiveDataInput,
    ): GuestVersion {
        sensitiveCalls += guestId to input
        sensitiveGate?.await()
        sensitiveFailure?.let {
            sensitiveFailure = null
            throw it
        }
        return bump(guestId) { it.copy(hasSensitiveData = input.raceColor != null || input.disability != null) }
    }

    override suspend fun disabilityChoices(): List<FnrhChoice> {
        disabilityCalls++
        disabilitiesFailure?.let { throw it }
        return disabilities
    }

    override suspend fun businessDay(): BusinessDay {
        zoneGate?.await()
        return BusinessDay(BusinessDate.parse("2026-11-23"), zone)
    }

    override suspend fun attachments(guestId: String): List<GuestAttachmentResponse> {
        attachmentCalls += guestId
        attachmentsFailure?.let { throw it }
        return attachmentLists[guestId].orEmpty().toList()
    }

    override suspend fun uploadAttachment(
        guestId: String,
        input: AttachmentUpload,
        intent: AttachmentIntent,
    ): GuestAttachmentResponse {
        uploadCalls += UploadCall(guestId, input.purpose, input.extension, input.bytes, intent.clientFileId)
        attachmentGate?.await()
        uploadFailure?.let {
            uploadFailure = null
            throw it
        }
        val list = attachmentLists.getOrPut(guestId) { mutableListOf() }
        val existing = uploadedByClientId[intent.clientFileId]
        if (existing != null) return existing
        val added = attachment(Uuid.parse(guestId), input.purpose, input.bytes.size.toLong())
        uploadedByClientId[intent.clientFileId] = added
        list += added
        return added
    }

    override suspend fun removeAttachment(
        guestId: String,
        fileId: String,
    ) {
        removeAttachmentCalls += guestId to fileId
        attachmentGate?.await()
        removeAttachmentFailure?.let {
            removeAttachmentFailure = null
            throw it
        }
        attachmentLists[guestId]?.removeAll { it.fileId.toString() == fileId }
    }

    override suspend fun downloadAttachment(fileId: String): AttachmentContent {
        downloadCalls += fileId
        downloadGate?.await()
        downloadFailure?.let {
            downloadFailure = null
            throw it
        }
        return contents[fileId] ?: throw ApiError.Problem(404, "FILE_NOT_FOUND", null, emptyList())
    }

    override suspend fun duplicateCandidates(cursor: String?): Page<DuplicateCandidateResponse> {
        candidateCalls += cursor
        candidatesGate?.await()
        candidatesFailure?.let {
            candidatesFailure = null
            throw it
        }
        return candidatePages[cursor] ?: Page(emptyList(), null)
    }

    override suspend fun mergeGuests(
        survivor: GuestVersion,
        mergedGuestId: String,
        takeFromMerged: Set<String>,
    ): GuestWriteResult {
        mergeCalls += MergeCall(survivor, mergedGuestId, takeFromMerged)
        mergeGate?.await()
        mergeFailures.removeFirstOrNull()?.let { throw it }
        val survivorId = survivor.guest.id.toString()
        profiles[mergedGuestId]?.let {
            profiles[mergedGuestId] =
                it.copy(
                    guest =
                        it.guest.copy(
                            status = GuestResponse.Status.MERGED,
                            mergedInto = Option.Some(survivor.guest.id),
                        ),
                )
        }
        for ((cursor, page) in candidatePages.toMap()) {
            val left =
                page.items.filter {
                    it.first.id.toString() != mergedGuestId && it.second.id.toString() != mergedGuestId
                }
            candidatePages[cursor] = Page(left, page.nextCursor)
        }
        val saved = if (survivorId in profiles) bump(survivorId) { it } else survivor
        return if (mergeAnswersSummary) {
            GuestWriteResult.Summary(GuestWriteSummaryResponse(survivor.guest.id, false), saved.etag)
        } else {
            GuestWriteResult.Full(saved)
        }
    }

    override suspend fun restrictGuest(
        guestId: String,
        reason: String,
    ): GuestWriteResult {
        restrictCalls += guestId to reason
        return restrictionWrite(guestId, GuestRestrictionResponse(reason, Option.Some(null), "2026-11-21T13:00:00Z"))
    }

    override suspend fun liftGuestRestriction(guestId: String): GuestWriteResult {
        restrictCalls += guestId to null
        return restrictionWrite(guestId, null)
    }

    private suspend fun restrictionWrite(
        guestId: String,
        restriction: GuestRestrictionResponse?,
    ): GuestWriteResult {
        restrictGate?.await()
        restrictFailures.removeFirstOrNull()?.let { throw it }
        val saved = bump(guestId) { it.copy(restriction = Option.Some(restriction)) }
        return if (restrictAnswersSummary) {
            GuestWriteResult.Summary(GuestWriteSummaryResponse(Uuid.parse(guestId), restriction != null), saved.etag)
        } else {
            GuestWriteResult.Full(saved)
        }
    }

    private suspend fun consentWrite() {
        consentGate?.await()
        consentFailure?.let {
            consentFailure = null
            throw it
        }
    }

    override fun exportGuestData(guestId: String): ApprovableAction<GuestDataExport> {
        exportCalls += guestId
        return ApprovableAction { token ->
            exportTokens += token
            exportGate?.await()
            if (exportNeedsApproval && token == null) {
                throw ApiError.ApprovalRequired("GUEST_EXPORT", "guests.data.export", "guest:$guestId", null, null)
            }
            exportFailures.removeFirstOrNull()?.let { throw it }
            ApiResponse(exportPackage, null, 200)
        }
    }

    override fun anonymizeGuest(guestId: String): ApprovableAction<GuestVersion> {
        anonymizeCalls += guestId
        return ApprovableAction { token ->
            anonymizeTokens += token
            anonymizeGate?.await()
            if (anonymizeNeedsApproval && token == null) {
                throw ApiError.ApprovalRequired(
                    "GUEST_ANONYMIZE",
                    "guests.data.anonymize",
                    "guest:$guestId",
                    null,
                    null,
                )
            }
            anonymizeFailures.removeFirstOrNull()?.let { throw it }
            val saved =
                bump(guestId) {
                    it.copy(fullName = "", status = GuestResponse.Status.ANONYMIZED, documents = emptyList())
                }
            attachmentLists[guestId]?.clear()
            val shown = if (anonymizeWithoutEtag) saved.copy(etag = "") else saved
            ApiResponse(shown, saved.etag.takeIf { shown.etag.isNotEmpty() }, 200)
        }
    }

    /** A versão guardada de [guestId], mudada por [change] e com o `ETag` seguinte. */
    private fun bump(
        guestId: String,
        change: (GuestResponse) -> GuestResponse,
    ): GuestVersion {
        val current = profiles.getValue(guestId)
        val next = (current.etag.trim('"').toIntOrNull() ?: 0) + 1
        return GuestVersion(change(current.guest), "\"$next\"").also { profiles[guestId] = it }
    }
}
