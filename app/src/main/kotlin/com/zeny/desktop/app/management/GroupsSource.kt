package com.zeny.desktop.app.management

import com.zeny.desktop.app.guests.GuestSource
import com.zeny.desktop.app.reception.ReceptionSource
import com.zeny.desktop.core.facade.BlockPickUpInput
import com.zeny.desktop.core.facade.OverbookingLimitInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoomBlockChangeInput
import com.zeny.desktop.core.facade.RoomBlockInput
import com.zeny.desktop.core.facade.RoomingListInput
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.BookingResponse
import com.zeny.desktop.sdk.model.InventoryRecountResponse
import com.zeny.desktop.sdk.model.InventoryResponse
import com.zeny.desktop.sdk.model.OverbookingLimitResponse
import com.zeny.desktop.sdk.model.RatePlanResponse
import com.zeny.desktop.sdk.model.RoomBlockResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import java.time.LocalDate

/** A permissão de ver os bloqueios de grupo (e a seção "Grupos"). */
internal const val RESERVATIONS_BLOCKS_READ = "reservations.blocks.read"

/** A permissão de ver o inventário por tipo de UH (e a aba "Inventário"). */
internal const val RESERVATIONS_AVAILABILITY_READ = "reservations.availability.read"

/** A permissão de criar e alterar os bloqueios de grupo. */
internal const val RESERVATIONS_BLOCKS_MANAGE = "reservations.blocks.manage"

/** A permissão de converter unidades do bloqueio em reservas (pick-up e rooming list). */
internal const val RESERVATIONS_BLOCKS_PICKUP = "reservations.blocks.pickup"

/** A permissão de definir o limite de overbooking e de recontar o inventário. */
internal const val RESERVATIONS_INVENTORY_MANAGE = "reservations.inventory.manage"

/**
 * O que a seção "Grupos" da "Gestão" usa do servidor: o inventário por tipo de UH (a consulta de um período, o limite
 * de overbooking e a recontagem) e os bloqueios de grupo, com o pick-up e a rooming list. [roomTypes] e [ratePlans]
 * trazem só os ativos, para as escolhas; [operationalDate] é a data operacional do hotel. Os erros vêm como
 * `ApiError`.
 */
@Suppress("TooManyFunctions") // o inventário e os bloqueios na mesma porta da seção
interface GroupsSource {
    /** Os tipos de UH ativos. */
    suspend fun roomTypes(): List<RoomTypeResponse>

    suspend fun inventory(
        roomTypeId: String,
        from: LocalDate,
        to: LocalDate,
    ): InventoryResponse

    suspend fun setOverbookingLimit(input: OverbookingLimitInput): OverbookingLimitResponse

    suspend fun recount(
        from: LocalDate?,
        to: LocalDate?,
    ): InventoryRecountResponse

    /** Uma página dos bloqueios, do mais novo ao mais antigo; [status] `ACTIVE` ou `RELEASED`, `null` traz todos. */
    suspend fun blocks(
        status: String?,
        cursor: String?,
        limit: Int,
    ): Page<RoomBlockResponse>

    suspend fun block(id: String): RegistryVersion<RoomBlockResponse>

    /** Cria o bloqueio; repetir com a mesma [intent] repete a `Idempotency-Key`. */
    suspend fun createBlock(
        input: RoomBlockInput,
        intent: Intent,
    ): RoomBlockResponse

    suspend fun changeBlock(
        id: String,
        input: RoomBlockChangeInput,
        etag: String,
    ): RegistryVersion<RoomBlockResponse>

    /** Converte uma reserva do bloqueio; repetir com a mesma [intent] repete a `Idempotency-Key`. */
    suspend fun pickUp(
        id: String,
        input: BlockPickUpInput,
        intent: Intent,
    ): BookingResponse

    /** Cria as reservas da rooming list (de 1 a 30) de uma vez, tudo ou nada. */
    suspend fun roomingList(
        id: String,
        input: RoomingListInput,
        intent: Intent,
    ): BookingResponse

    /** Os planos tarifários ativos, com os tipos de UH de cada um. */
    suspend fun ratePlans(): List<RatePlanResponse>

    /** A data operacional do hotel. */
    suspend fun operationalDate(): LocalDate

    /** A porta da busca de hóspede do titular; `null` sem ela a tela não oferece o titular hóspede. */
    fun holderGuestSource(): ReceptionSource? = null

    /** A porta da busca de empresa do titular; `null` sem ela a tela não oferece o titular empresa. */
    fun holderCompanySource(): GuestSource? = null
}
