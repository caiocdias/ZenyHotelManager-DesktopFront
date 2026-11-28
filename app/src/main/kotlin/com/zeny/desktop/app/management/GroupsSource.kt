package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.OverbookingLimitInput
import com.zeny.desktop.sdk.model.InventoryRecountResponse
import com.zeny.desktop.sdk.model.InventoryResponse
import com.zeny.desktop.sdk.model.OverbookingLimitResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import java.time.LocalDate

/** A permissão de ver os bloqueios de grupo (e a seção "Grupos"). */
internal const val RESERVATIONS_BLOCKS_READ = "reservations.blocks.read"

/** A permissão de ver o inventário por tipo de UH (e a aba "Inventário"). */
internal const val RESERVATIONS_AVAILABILITY_READ = "reservations.availability.read"

/** A permissão de definir o limite de overbooking e de recontar o inventário. */
internal const val RESERVATIONS_INVENTORY_MANAGE = "reservations.inventory.manage"

/**
 * O que a seção "Grupos" da "Gestão" usa do servidor. Por ora, o inventário por tipo de UH: a consulta de um período,
 * o limite de overbooking e a recontagem; [roomTypes] traz só os tipos ativos, para as escolhas. Os erros vêm como
 * `ApiError`.
 */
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
}
