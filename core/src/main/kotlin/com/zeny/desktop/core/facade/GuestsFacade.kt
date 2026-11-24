package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.client.GuestsApi
import com.zeny.desktop.sdk.model.CreateGuestRequest
import com.zeny.desktop.sdk.model.GuestAddressDto
import com.zeny.desktop.sdk.model.GuestDocumentRequest
import com.zeny.desktop.sdk.model.GuestDocumentSearchRequest
import com.zeny.desktop.sdk.model.GuestPreferencesDto
import com.zeny.desktop.sdk.model.GuestProfileRequest
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

private const val DEFAULT_SEARCH_LIMIT = 50

/** Tipos de documento que dispensam o país emissor (o servidor os trata como brasileiros). */
private val TYPES_WITHOUT_ISSUING_COUNTRY = setOf("CPF", "RG", "CNH", "RNM")

/**
 * Dados mínimos para cadastrar um hóspede. É dado pessoal: o `toString` não mostra nada, e o número do documento só
 * vai no corpo da requisição.
 */
data class NewGuest(
    val fullName: String,
    val documentType: String,
    val documentNumber: String,
    val issuingCountry: String?,
    val nationality: String,
    val birthDate: BusinessDate,
) {
    override fun toString(): String = "NewGuest(***)"
}

/**
 * A leitura e a escrita do perfil de um hóspede: busca, perfil, edição dos dados e documentos. O documento vem sempre
 * mascarado pelo servidor. Um `id` que não é UUID lança `IllegalArgumentException` antes de ir à rede, sem o `id` na
 * mensagem.
 */
@Suppress("TooManyFunctions") // uma função por operação de hóspede, mais os auxiliares de conversão
class GuestsFacade internal constructor(
    private val guests: GuestsApi,
    private val executor: ApiExecutor,
) {
    suspend fun guest(id: String): GuestResponse {
        val guestId = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id de hóspede inválido")
        return executor.execute { guests.getGuest(guestId, it.headers) }.value
    }

    /** Uma página da busca por nome (o nome aparado); o servidor recusa nome curto demais. */
    suspend fun searchByName(
        name: String,
        limit: Int,
    ): List<GuestResponse> {
        val trimmed = name.trim()
        return executor.execute { guests.listGuests(name = trimmed, limit = limit, block = it.headers) }.value.items
    }

    /** Busca por documento: o número vai só no corpo (`POST`), nunca na URL. */
    suspend fun searchByDocument(
        type: String,
        number: String,
        issuingCountry: String?,
    ): List<GuestResponse> {
        val request =
            GuestDocumentSearchRequest(
                issuingCountry = issuingCountry?.let { Option.Some(it) } ?: Option.Undefined,
                number = number,
                type = GuestDocumentSearchRequest.Type.fromSerialOrNull(type) ?: throw invalidDocumentType(),
            )
        return executor.execute { guests.searchGuestsByDocument(request, it.headers) }.value.items
    }

    /** Cadastro mínimo: nome, nacionalidade, nascimento e um documento; sem consentimentos nem dados sensíveis. */
    suspend fun create(input: NewGuest): GuestResponse {
        val country = input.issuingCountry?.takeIf { input.documentType !in TYPES_WITHOUT_ISSUING_COUNTRY }
        val request =
            CreateGuestRequest(
                documents =
                    Option.Some(
                        listOf(
                            GuestDocumentRequest(
                                issuingCountry = country?.let { Option.Some(it) } ?: Option.Undefined,
                                number = input.documentNumber,
                                type =
                                    GuestDocumentRequest.Type.fromSerialOrNull(input.documentType)
                                        ?: throw invalidDocumentType(),
                            ),
                        ),
                    ),
                profile =
                    GuestProfileRequest(
                        fullName = input.fullName,
                        vip = Option.Some(false),
                        nationality = Option.Some(input.nationality),
                        birthDate = Option.Some(input.birthDate.toApi()),
                    ),
            )
        return executor.execute { guests.createGuest(request, it.headers) }.value
    }

    /** O perfil com o `ETag` da resposta; sem `ETag`, o servidor quebrou o contrato: `IncompatibleResponse`. */
    suspend fun profile(id: String): GuestVersion {
        val guestId = guestUuid(id)
        return executor.execute { guests.getGuest(guestId, it.headers) }.toVersion()
    }

    /** Uma página da busca por nome (o nome aparado) a partir do `cursor`; o servidor recusa nome curto demais. */
    suspend fun searchPage(
        name: String,
        cursor: String?,
        limit: Int = DEFAULT_SEARCH_LIMIT,
    ): Page<GuestResponse> {
        val trimmed = name.trim()
        val page =
            executor
                .execute { guests.listGuests(name = trimmed, cursor = cursor, limit = limit, block = it.headers) }
                .value
        return Page(page.items, (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() })
    }

    /**
     * Troca o perfil inteiro (`PUT`) com o `ETag` lido no `If-Match`. O corpo leva os campos de `edit`, a empresa
     * (`companyId`) inclusive; "sem valor" vai como `null` explícito, nunca `""`, e o `vip` sempre vai (ADR 0014).
     * UF fora das 27 lança `IllegalArgumentException` e `companyId` que não é UUID lança [LocalValidationException],
     * os dois antes da rede.
     */
    suspend fun update(
        current: GuestVersion,
        edit: GuestProfileEdit,
    ): GuestVersion {
        val read = current.guest
        val gender =
            edit.gender?.let { GuestProfileRequest.Gender.fromSerialOrNull(it) ?: throw invalidGender() }
        val address = edit.address?.toDto()
        val company =
            edit.companyId?.let { Uuid.parseOrNull(it) ?: throw LocalValidationException("id de empresa inválido") }
        val request =
            GuestProfileRequest(
                address = Option.Some(address),
                birthDate = Option.Some(edit.birthDate?.toApi()),
                companyId = Option.Some(company),
                dietaryRestrictions = Option.Some(edit.dietaryRestrictions.blankToNull()),
                email = Option.Some(edit.email.blankToNull()),
                fullName = edit.fullName,
                gender = Option.Some(gender),
                genderDescription = Option.Some(edit.genderDescription.blankToNull()),
                nationality = Option.Some(edit.nationality.blankToNull()),
                notes = Option.Some(edit.notes.blankToNull()),
                phone = Option.Some(edit.phone.blankToNull()),
                preferences = Option.Some(edit.preferences.toDto()),
                residenceCountry = Option.Some(edit.residenceCountry.blankToNull()),
                socialName = Option.Some(edit.socialName.blankToNull()),
                vip = Option.Some(edit.vip),
            )
        return executor
            .execute { guests.updateGuest(read.id, current.etag, null, request, it.headers) }
            .toVersion()
    }

    /** Acrescenta um documento; o servidor sobe a versão e devolve o `ETag` novo. */
    suspend fun addDocument(
        guestId: String,
        input: GuestDocumentInput,
    ): GuestVersion {
        val id = guestUuid(guestId)
        val issuing = input.issuingCountry.takeIf { input.type !in TYPES_WITHOUT_ISSUING_COUNTRY }
        val country = issuing?.trim()?.takeIf { it.isNotEmpty() }
        val request =
            GuestDocumentRequest(
                issuingCountry = country?.let { Option.Some(it) } ?: Option.Undefined,
                number = input.number,
                type = GuestDocumentRequest.Type.fromSerialOrNull(input.type) ?: throw invalidDocumentType(),
            )
        return executor.execute { guests.addGuestDocument(id, null, request, it.headers) }.toVersion()
    }

    /** Retira um documento; o servidor sobe a versão e devolve o `ETag` novo. */
    suspend fun removeDocument(
        guestId: String,
        documentId: String,
    ): GuestVersion {
        val id = guestUuid(guestId)
        val document = documentUuid(documentId)
        return executor.execute { guests.removeGuestDocument(id, document, null, it.headers) }.toVersion()
    }

    /** O número completo do documento; só para a tela que o pediu, nunca para log ou cache. */
    suspend fun revealDocument(
        guestId: String,
        documentId: String,
    ): RevealedDocument {
        val id = guestUuid(guestId)
        val document = documentUuid(documentId)
        val response = executor.execute { guests.revealGuestDocument(id, document, it.headers) }.value
        return RevealedDocument(
            documentId = response.id.toString(),
            type = response.type.value,
            issuingCountry = response.issuingCountry,
            number = response.number,
        )
    }

    private fun guestUuid(id: String): Uuid =
        Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id de hóspede inválido")

    private fun documentUuid(id: String): Uuid =
        Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id de documento inválido")

    private fun String?.blankToNull(): String? = this?.takeIf { it.isNotBlank() }

    private fun ApiResponse<GuestResponse>.toVersion(): GuestVersion {
        val etag =
            etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return GuestVersion(value, etag)
    }

    private fun GuestAddressInput.toDto() =
        GuestAddressDto(
            city = city,
            complement = Option.Some(complement.blankToNull()),
            district = district,
            ibgeCityCode = ibgeCityCode,
            number = number,
            postalCode = postalCode,
            state = GuestAddressDto.State.fromSerialOrNull(state) ?: throw IllegalArgumentException("UF inválida"),
            street = street,
        )

    private fun GuestPreferencesInput.toDto() =
        GuestPreferencesDto(
            bed = Option.Some(bed.blankToNull()),
            floor = Option.Some(floor.blankToNull()),
            pillow = Option.Some(pillow.blankToNull()),
        )

    private fun invalidGender() = IllegalArgumentException("gênero inválido")

    private fun invalidDocumentType() = IllegalArgumentException("tipo de documento inválido")
}
