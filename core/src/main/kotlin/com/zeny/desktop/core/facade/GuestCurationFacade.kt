package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.OneOfBranch
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.http.decodeOneOf
import com.zeny.desktop.sdk.client.GuestsApi
import com.zeny.desktop.sdk.model.DuplicateCandidateResponse
import com.zeny.desktop.sdk.model.GuestResponse
import com.zeny.desktop.sdk.model.GuestWriteSummaryResponse
import com.zeny.desktop.sdk.model.MergeGuestRequest
import com.zeny.desktop.sdk.model.RestrictGuestRequest
import de.quati.kotlin.util.Option
import kotlinx.serialization.json.JsonElement
import kotlin.uuid.Uuid

private const val MAX_REASON_LENGTH = 500

/**
 * O resultado de uma escrita que responde o perfil inteiro ou o resumo, conforme a permissão de quem chama
 * (ADR 0010). Nos dois casos, [etag] é a versão nova. O `toString` não mostra dado do hóspede.
 */
sealed interface GuestWriteResult {
    val etag: String

    /** Com `guests.profiles.read`: o perfil inteiro, com o `ETag`. */
    data class Full(
        val version: GuestVersion,
    ) : GuestWriteResult {
        override val etag: String get() = version.etag

        override fun toString(): String = "GuestWriteResult.Full(***)"
    }

    /** Sem `guests.profiles.read`: só o id e se o hóspede está na lista de restrição. */
    data class Summary(
        val summary: GuestWriteSummaryResponse,
        override val etag: String,
    ) : GuestWriteResult {
        override fun toString(): String = "GuestWriteResult.Summary(***)"
    }
}

/**
 * A curadoria do cadastro: candidatos a duplicado, mesclagem e a lista de restrição. As três escritas devolvem um
 * [GuestWriteResult]; sem `ETag`, ou com um corpo que não é um dos dois ramos, `IncompatibleResponse`. Um `id` que
 * não é UUID, um campo fora do enum e um motivo em branco ou com mais de 500 caracteres lançam
 * [LocalValidationException] (uma `IllegalArgumentException`) antes de ir à rede, sem o valor na mensagem. As
 * escritas não declaram `Idempotency-Key` nem aprovação: vão por `executeWithoutKey`.
 */
class GuestCurationFacade internal constructor(
    private val guests: GuestsApi,
    private val executor: ApiExecutor,
) {
    /** Uma página dos pares candidatos a duplicado a partir do `cursor`; com [guestId], só os pares desse perfil. */
    suspend fun duplicateCandidates(
        cursor: String?,
        guestId: String? = null,
    ): Page<DuplicateCandidateResponse> {
        val id = guestId?.let { guestUuid(it) }
        val page =
            executor
                .execute { guests.listGuestDuplicateCandidates(guestId = id, cursor = cursor, block = it.headers) }
                .value
        return Page(page.items, (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() })
    }

    /**
     * Absorve [mergedGuestId] no [survivor], com o `ETag` lido dele no `If-Match`. O [takeFromMerged] (valores seriais
     * do enum do contrato) vai sempre explícito, `[]` sem escolha (ADR 0014). Irreversível; sem `Idempotency-Key`. Um
     * [survivor] sem `ETag` lança antes da rede (nunca `If-Match` vazio).
     */
    suspend fun merge(
        survivor: GuestVersion,
        mergedGuestId: String,
        takeFromMerged: Set<String>,
    ): GuestWriteResult {
        refuseUnless(survivor.etag.isNotBlank()) { "o sobrevivente não tem ETag" }
        val merged = guestUuid(mergedGuestId)
        refuseUnless(merged != survivor.guest.id) { "o perfil não pode ser unificado com ele mesmo" }
        val fields =
            takeFromMerged.map {
                MergeGuestRequest.TakeFromMergedItem.fromSerialOrNull(it)
                    ?: throw LocalValidationException("campo da mesclagem inválido")
            }
        val request = MergeGuestRequest(mergedGuestId = merged, takeFromMerged = Option.Some(fields))
        return executor
            .executeWithoutKey(null) { guests.mergeGuests(survivor.guest.id, survivor.etag, request, it.headers) }
            .toWriteResult()
    }

    /** Inclui o hóspede na lista de restrição (ou troca o motivo), com o motivo aparado. */
    suspend fun restrict(
        guestId: String,
        reason: String,
    ): GuestWriteResult {
        val id = guestUuid(guestId)
        val trimmed = reason.trim()
        refuseUnless(trimmed.isNotEmpty()) { "motivo da restrição em branco" }
        refuseUnless(trimmed.length <= MAX_REASON_LENGTH) { "motivo da restrição longo demais" }
        return executor
            .executeWithoutKey(null) { guests.restrictGuest(id, RestrictGuestRequest(trimmed), it.headers) }
            .toWriteResult()
    }

    /** Retira o hóspede da lista de restrição; fora da lista, não muda nada. */
    suspend fun liftRestriction(guestId: String): GuestWriteResult {
        val id = guestUuid(guestId)
        return executor.executeWithoutKey(null) { guests.liftGuestRestriction(id, it.headers) }.toWriteResult()
    }

    private fun guestUuid(id: String): Uuid =
        Uuid.parseOrNull(id) ?: throw LocalValidationException("id de hóspede inválido")

    private inline fun refuseUnless(
        valid: Boolean,
        message: () -> String,
    ) {
        if (!valid) throw LocalValidationException(message())
    }

    private fun ApiResponse<JsonElement>.toWriteResult(): GuestWriteResult {
        val version =
            etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return decodeOneOf(
            value,
            OneOfBranch("fullName", GuestResponse.serializer()) { GuestWriteResult.Full(GuestVersion(it, version)) },
            OneOfBranch("restricted", GuestWriteSummaryResponse.serializer()) { GuestWriteResult.Summary(it, version) },
        )
    }
}
