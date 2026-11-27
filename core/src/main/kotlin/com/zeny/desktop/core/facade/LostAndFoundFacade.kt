package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.parseApiInstant
import com.zeny.desktop.sdk.client.HousekeepingApi
import com.zeny.desktop.sdk.model.LostAndFoundDisposalRequest
import com.zeny.desktop.sdk.model.LostAndFoundItemRequest
import com.zeny.desktop.sdk.model.LostAndFoundItemResponse
import com.zeny.desktop.sdk.model.LostAndFoundReturnRequest
import com.zeny.desktop.sdk.model.LostAndFoundStoragePlaceRequest
import de.quati.kotlin.util.Option
import java.time.Instant
import kotlin.uuid.Uuid

/** Os limites dos textos no contrato. */
private const val MAX_DESCRIPTION = 500
private const val MAX_STORAGE_PLACE = 100
private const val MAX_RETURNED_TO = 200
private const val MAX_REASON = 500

/** A versão no `ETag` forte do servidor: `"7"`. */
private val ITEM_VERSION_TAG = Regex("^\"(\\d{1,19})\"$")

/**
 * Um item de achados e perdidos: numa UH ([roomId]) ou numa área comum ([areaId]), um dos dois. [status] e [source]
 * são enums extensíveis do contrato, como o servidor os manda; [expired] é "guardado e vencido". [returnedTo] só vem
 * para quem gere os achados. [version] é a do `ETag`: nula nas linhas da lista, a do `ETag` na leitura por id e nas
 * ações. Os textos livres (descrição, guarda, a quem, motivo) ficam fora do `toString`.
 */
data class LostAndFoundItem(
    val id: String,
    val roomId: String?,
    val areaId: String?,
    val description: String,
    val storagePlace: String?,
    val status: String,
    val source: String,
    val expired: Boolean,
    val foundAt: Instant,
    val returnedTo: String?,
    val disposalReason: String?,
    val resolvedAt: Instant?,
    val version: Long?,
) {
    override fun toString(): String =
        "LostAndFoundItem(id=$id, status=$status, source=$source, expired=$expired, version=$version)"
}

/** O registro de um item achado: a UH ([roomId]) ou a área ([areaId]), exatamente um; os textos fora do `toString`. */
data class LostAndFoundRequest(
    val roomId: String?,
    val areaId: String?,
    val description: String,
    val storagePlace: String?,
) {
    override fun toString(): String = "LostAndFoundRequest(roomId=$roomId, areaId=$areaId)"
}

/**
 * Os achados e perdidos: a lista e a leitura por id (`housekeeping.lostfound.manage`, ou
 * `housekeeping.occurrences.report` com `OWN`, só os próprios), o registro (`housekeeping.occurrences.report`) e as
 * ações de quem gere (guarda, devolução, descarte e doação), com o `If-Match` da versão. Nenhuma escrita tem
 * `Idempotency-Key` (o contrato não a declara). Os textos vão aparados; o obrigatório vazio, o acima do limite, os
 * dois locais ou nenhum e o id do pedido que não é UUID lançam [LocalValidationException] antes da rede, sem o valor
 * na mensagem. `412` sobe como `ApiError.PreconditionFailed`; o `428`, como o `Problem`. Instantes fora do contrato, o
 * `ETag` sem versão e o id do item que não é UUID (vem do servidor) são `IncompatibleResponse`.
 */
class LostAndFoundFacade internal constructor(
    private val housekeeping: HousekeepingApi,
    private val executor: ApiExecutor,
) {
    /**
     * Uma página dos itens, do achado mais recente, na ordem do servidor; [expired] vai só quando escolhido (`true`:
     * os vencidos; `false`: os no prazo). As linhas vêm com [LostAndFoundItem.version] nula.
     */
    suspend fun items(
        expired: Boolean?,
        cursor: String?,
        limit: Int,
    ): Page<LostAndFoundItem> {
        val page =
            executor
                .execute {
                    housekeeping.listLostAndFoundItems(
                        expired = expired,
                        cursor = cursor,
                        limit = limit,
                        block = it.headers,
                    )
                }.value
        return Page(page.items.map { itemOf(it, null) }, page.nextCursor.orNull()?.takeIf { it.isNotBlank() })
    }

    /** O item [id] com a versão do `ETag`; inexistente (ou de outro usuário com `OWN`): `404`. */
    suspend fun item(id: String): LostAndFoundItem {
        val uuid = itemIdOf(id)
        return versioned(executor.execute { housekeeping.getLostAndFoundItem(uuid, it.headers) })
    }

    /** Registra o item (`201`, `STORED`, origem `MANUAL`); a guarda vazia fica ausente. */
    suspend fun register(input: LostAndFoundRequest): LostAndFoundItem {
        if ((input.roomId == null) == (input.areaId == null)) {
            throw LocalValidationException("escolha a UH ou a área, só uma")
        }
        val body =
            LostAndFoundItemRequest(
                roomId = input.roomId?.let { Option.Some(requestIdOf(it, "UH")) } ?: Option.Undefined,
                areaId = input.areaId?.let { Option.Some(requestIdOf(it, "área")) } ?: Option.Undefined,
                description = required(input.description, MAX_DESCRIPTION, "a descrição"),
                storagePlace = optional(input.storagePlace, MAX_STORAGE_PLACE, "o local de guarda"),
            )
        return versioned(executor.execute { housekeeping.registerLostAndFoundItem(body, it.headers) })
    }

    /** Define o local de guarda (o item fica `STORED`). */
    suspend fun changeStoragePlace(
        id: String,
        version: Long,
        storagePlace: String,
    ): LostAndFoundItem {
        val uuid = itemIdOf(id)
        val body = LostAndFoundStoragePlaceRequest(required(storagePlace, MAX_STORAGE_PLACE, "o local de guarda"))
        return versioned(
            executor.execute { housekeeping.changeLostAndFoundStoragePlace(uuid, tagOf(version), body, it.headers) },
        )
    }

    /** Devolve o item a [returnedTo] (`RETURNED`), a qualquer tempo. */
    suspend fun returnItem(
        id: String,
        version: Long,
        returnedTo: String,
    ): LostAndFoundItem {
        val uuid = itemIdOf(id)
        val body = LostAndFoundReturnRequest(required(returnedTo, MAX_RETURNED_TO, "a quem foi devolvido"))
        return versioned(
            executor.execute { housekeeping.returnLostAndFoundItem(uuid, tagOf(version), body, it.headers) },
        )
    }

    /** Descarta o item vencido (`DISCARDED`); antes do prazo, `409 HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED`. */
    suspend fun discard(
        id: String,
        version: Long,
        reason: String,
    ): LostAndFoundItem {
        val uuid = itemIdOf(id)
        val body = LostAndFoundDisposalRequest(required(reason, MAX_REASON, "o motivo"))
        return versioned(
            executor.execute { housekeeping.discardLostAndFoundItem(uuid, tagOf(version), body, it.headers) },
        )
    }

    /** Doa o item vencido (`DONATED`); antes do prazo, `409 HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED`. */
    suspend fun donate(
        id: String,
        version: Long,
        reason: String,
    ): LostAndFoundItem {
        val uuid = itemIdOf(id)
        val body = LostAndFoundDisposalRequest(required(reason, MAX_REASON, "o motivo"))
        return versioned(
            executor.execute { housekeeping.donateLostAndFoundItem(uuid, tagOf(version), body, it.headers) },
        )
    }

    private fun versioned(response: ApiResponse<LostAndFoundItemResponse>): LostAndFoundItem {
        val version =
            response.etag
                ?.let { ITEM_VERSION_TAG.matchEntire(it.trim()) }
                ?.groupValues
                ?.get(1)
                ?.toLongOrNull()
                ?: throw itemUnreadable("sem a versão no ETag")
        return itemOf(response.value, version)
    }
}

private fun itemOf(
    it: LostAndFoundItemResponse,
    version: Long?,
) = LostAndFoundItem(
    id = it.id.toString(),
    roomId = it.roomId.orNull()?.toString(),
    areaId = it.areaId.orNull()?.toString(),
    description = it.description,
    storagePlace = it.storagePlace.orNull(),
    status = it.status,
    source = it.source,
    expired = it.expired,
    foundAt = itemInstantOf(it.foundAt),
    returnedTo = it.returnedTo.orNull(),
    disposalReason = it.disposalReason.orNull(),
    resolvedAt = it.resolvedAt.orNull()?.let(::itemInstantOf),
    version = version,
)

/** O texto obrigatório aparado: vazio ou acima de [max] é recusa local, sem o valor na mensagem. */
private fun required(
    text: String,
    max: Int,
    what: String,
): String {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) throw LocalValidationException("informe $what")
    if (trimmed.length > max) throw LocalValidationException("$what passa de $max caracteres")
    return trimmed
}

/** O texto opcional aparado: vazio fica ausente; acima de [max] é recusa local, sem o valor na mensagem. */
private fun optional(
    text: String?,
    max: Int,
    what: String,
): Option<String?> {
    val trimmed = text?.trim()?.takeIf { it.isNotEmpty() } ?: return Option.Undefined
    if (trimmed.length > max) throw LocalValidationException("$what passa de $max caracteres")
    return Option.Some(trimmed)
}

private fun tagOf(version: Long): String = "\"$version\""

private fun itemInstantOf(text: String): Instant =
    try {
        parseApiInstant(text)
    } catch (_: IllegalArgumentException) {
        throw itemUnreadable("instante ilegível")
    }

/** O id do item vem do servidor (a lista): fora de UUID, a resposta é incompatível. */
private fun itemIdOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw itemUnreadable("id de achado inválido")

/** Um id do pedido (vem da tela): fora de UUID é recusa local, sem o valor na mensagem. */
private fun requestIdOf(
    id: String,
    what: String,
): Uuid = Uuid.parseOrNull(id) ?: throw LocalValidationException("id de $what inválido")

/** Fora do contrato, sem o valor na mensagem. */
private fun itemUnreadable(what: String) =
    ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException(what)))

private fun <T> Option<T?>.orNull(): T? = (this as? Option.Some)?.value
