package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestDocumentInput
import com.zeny.desktop.core.facade.GuestProfileEdit
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.RevealedDocument
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.GuestAddressDto
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestPreferencesDto
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlin.uuid.Uuid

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
    hasSensitiveData = false,
    id = id,
    mergedInto = Option.Some(mergedInto),
    preferences = GuestPreferencesDto(),
    residenceCountry = Option.Some(residenceCountry),
    status = status,
    updatedAt = "2026-11-01T10:00:00Z",
    vip = vip,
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

    override suspend fun profile(id: String): GuestVersion {
        profileCalls += id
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
