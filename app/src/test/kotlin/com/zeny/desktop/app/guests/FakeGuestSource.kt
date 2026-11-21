package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestProfileEdit
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.GuestAddressDto
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestPreferencesDto
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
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
}
