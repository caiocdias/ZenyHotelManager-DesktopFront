package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.CommonArea
import com.zeny.desktop.core.facade.LostAndFoundItem
import com.zeny.desktop.core.facade.LostAndFoundRequest
import com.zeny.desktop.core.http.Page

/**
 * O que as ocorrências da Governança usam do servidor: os achados e perdidos (a lista e o item por id com
 * `housekeeping.lostfound.manage`, ou `housekeeping.occurrences.report` com `OWN`, só os próprios; o registro com
 * `housekeeping.occurrences.report`; a guarda, a devolução, o descarte e a doação com `housekeeping.lostfound.manage`,
 * todas com o `If-Match` da [LostAndFoundItem.version]), as opções de local (os números das UHs com
 * `rooms.status.read` e as áreas comuns com `rooms.registry.read`, como a E09) e o dia do hotel (o fuso dos
 * instantes). Os erros vêm como `ApiError`; nenhuma escrita é repetida (o contrato não tem `Idempotency-Key`).
 */
@Suppress("TooManyFunctions") // uma operação por leitura e escrita da porta
interface OccurrencesSource {
    /** Uma página dos achados, na ordem do servidor; [expired] só quando escolhido. As linhas vêm sem versão. */
    suspend fun items(
        expired: Boolean?,
        cursor: String?,
        limit: Int,
    ): Page<LostAndFoundItem>

    /** O achado [id] com a versão do `ETag`. */
    suspend fun item(id: String): LostAndFoundItem

    /** Registra o achado e devolve o criado, com a versão. */
    suspend fun register(input: LostAndFoundRequest): LostAndFoundItem

    suspend fun changeStoragePlace(
        id: String,
        version: Long,
        storagePlace: String,
    ): LostAndFoundItem

    suspend fun returnItem(
        id: String,
        version: Long,
        returnedTo: String,
    ): LostAndFoundItem

    suspend fun discard(
        id: String,
        version: Long,
        reason: String,
    ): LostAndFoundItem

    suspend fun donate(
        id: String,
        version: Long,
        reason: String,
    ): LostAndFoundItem

    /** Id da UH → número. */
    suspend fun roomNumbers(): Map<String, String>

    /** Todas as áreas comuns, ativas e inativas. */
    suspend fun areas(): List<CommonArea>

    suspend fun businessDay(): BusinessDay
}
