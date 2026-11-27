@file:Suppress("MatchingDeclarationName", "TooManyFunctions") // um rótulo por enum que a área mostra

package com.zeny.desktop.app.rooms

import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.FoundOccupancy
import com.zeny.desktop.core.facade.HousekeepingTransition
import com.zeny.desktop.core.facade.RoomServiceFlag
import com.zeny.desktop.design.feedback.StatusTone
import com.zeny.desktop.sdk.model.OutOfOrderOverlayResponse
import com.zeny.desktop.sdk.model.OutOfOrderResponse
import com.zeny.desktop.sdk.model.RoomDiscrepancyResponse
import com.zeny.desktop.sdk.model.RoomStatusChangeResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse.HousekeepingStatus
import com.zeny.desktop.sdk.model.RoomStatusResponse.Occupancy
import com.zeny.desktop.sdk.model.RoomStatusResponse.ServiceFlag
import de.quati.kotlin.util.Option

/** Situação de uma UH como o mapa a mostra; a ordem dos valores é a ordem da legenda. */
enum class RoomDisplayStatus(
    val label: String,
    val tone: StatusTone,
) {
    OUT_OF_ORDER("Fora de ordem", StatusTone.DANGER),
    OUT_OF_SERVICE("Fora de serviço", StatusTone.NEUTRAL),
    OCCUPIED("Ocupada", StatusTone.INFO),
    DIRTY("Suja", StatusTone.WARNING),
    CLEAN_PENDING_INSPECTION("Limpa, aguardando inspeção", StatusTone.NEUTRAL),
    CLEAN("Limpa", StatusTone.SUCCESS),
    INSPECTED("Inspecionada", StatusTone.SUCCESS),
}

private fun overlayKind(status: RoomStatusResponse): OutOfOrderOverlayResponse.Kind? =
    (status.outOfOrder as? Option.Some)?.value?.kind

/** Governança da UH, ignorando ocupação e bloqueio. */
fun housekeepingStatus(status: RoomStatusResponse): RoomDisplayStatus =
    when (status.housekeepingStatus) {
        HousekeepingStatus.DIRTY -> {
            RoomDisplayStatus.DIRTY
        }

        HousekeepingStatus.CLEAN -> {
            if (status.inspectionPending) RoomDisplayStatus.CLEAN_PENDING_INSPECTION else RoomDisplayStatus.CLEAN
        }

        HousekeepingStatus.INSPECTED -> {
            RoomDisplayStatus.INSPECTED
        }
    }

/** Precedência: bloqueio em vigor, depois ocupada, depois governança. */
fun displayStatus(status: RoomStatusResponse): RoomDisplayStatus =
    when (overlayKind(status)) {
        OutOfOrderOverlayResponse.Kind.OUT_OF_ORDER -> {
            RoomDisplayStatus.OUT_OF_ORDER
        }

        OutOfOrderOverlayResponse.Kind.OUT_OF_SERVICE -> {
            RoomDisplayStatus.OUT_OF_SERVICE
        }

        null -> {
            when (status.occupancy) {
                Occupancy.OCCUPIED -> RoomDisplayStatus.OCCUPIED
                Occupancy.VACANT -> housekeepingStatus(status)
            }
        }
    }

/** Rótulo principal do ladrilho; a UH ocupada leva a governança junto. */
fun tileLabel(status: RoomStatusResponse): String {
    val main = displayStatus(status)
    return if (main == RoomDisplayStatus.OCCUPIED) "${main.label} · ${housekeepingStatus(status).label}" else main.label
}

fun occupancyLabel(occupancy: Occupancy): String =
    when (occupancy) {
        Occupancy.VACANT -> "Vaga"
        Occupancy.OCCUPIED -> "Ocupada"
    }

fun serviceFlagLabel(flag: ServiceFlag): String =
    when (flag) {
        ServiceFlag.NONE -> "Nenhuma"
        ServiceFlag.DO_NOT_DISTURB -> "Não perturbe"
        ServiceFlag.MAKE_UP_ROOM -> "Arrumar o quarto"
    }

/** A sinalização que o painel oferece, com os rótulos da que o status traz. */
fun serviceFlagLabel(flag: RoomServiceFlag): String =
    when (flag) {
        RoomServiceFlag.NONE -> "Nenhuma"
        RoomServiceFlag.DO_NOT_DISTURB -> "Não perturbe"
        RoomServiceFlag.MAKE_UP_ROOM -> "Arrumar o quarto"
    }

fun transitionLabel(transition: HousekeepingTransition): String =
    when (transition) {
        HousekeepingTransition.MARK_DIRTY -> "Marcar suja"
        HousekeepingTransition.MARK_CLEAN -> "Marcar limpa"
        HousekeepingTransition.MARK_INSPECTED -> "Marcar inspecionada"
        HousekeepingTransition.REJECT_INSPECTION -> "Reprovar inspeção"
    }

fun foundOccupancyLabel(occupancy: FoundOccupancy): String =
    when (occupancy) {
        FoundOccupancy.VACANT -> "Vaga"
        FoundOccupancy.OCCUPIED -> "Ocupada"
    }

fun outOfOrderKindLabel(kind: OutOfOrderOverlayResponse.Kind): String =
    when (kind) {
        OutOfOrderOverlayResponse.Kind.OUT_OF_ORDER -> "Fora de ordem"
        OutOfOrderOverlayResponse.Kind.OUT_OF_SERVICE -> "Fora de serviço"
    }

/** O tipo do bloqueio no filtro e no formulário, com os rótulos da sobreposição. */
fun outOfOrderKindLabel(kind: BlockKind): String =
    when (kind) {
        BlockKind.OUT_OF_ORDER -> "Fora de ordem"
        BlockKind.OUT_OF_SERVICE -> "Fora de serviço"
    }

/** O tipo do período lido na lista de bloqueios. */
fun outOfOrderKindLabel(kind: OutOfOrderResponse.Kind): String =
    when (kind) {
        OutOfOrderResponse.Kind.OUT_OF_ORDER -> "Fora de ordem"
        OutOfOrderResponse.Kind.OUT_OF_SERVICE -> "Fora de serviço"
    }

/** A situação de governança em que a UH volta quando o período lido é liberado. */
fun returnStatusLabel(status: OutOfOrderResponse.ReturnStatus): String =
    when (status) {
        OutOfOrderResponse.ReturnStatus.DIRTY -> RoomDisplayStatus.DIRTY.label
        OutOfOrderResponse.ReturnStatus.CLEAN -> RoomDisplayStatus.CLEAN.label
        OutOfOrderResponse.ReturnStatus.INSPECTED -> RoomDisplayStatus.INSPECTED.label
    }

fun historyFieldLabel(field: RoomStatusChangeResponse.Field): String =
    when (field) {
        RoomStatusChangeResponse.Field.OCCUPANCY -> "Ocupação"
        RoomStatusChangeResponse.Field.GUEST_COUNT -> "Número de hóspedes"
        RoomStatusChangeResponse.Field.HOUSEKEEPING_STATUS -> "Situação da governança"
        RoomStatusChangeResponse.Field.INSPECTION_PENDING -> "Inspeção pendente"
        RoomStatusChangeResponse.Field.SERVICE_FLAG -> "Sinalização"
    }

fun historySourceLabel(source: RoomStatusChangeResponse.Source): String =
    when (source) {
        RoomStatusChangeResponse.Source.MANUAL -> "Manual"
        RoomStatusChangeResponse.Source.TASK -> "Tarefa"
        RoomStatusChangeResponse.Source.CHECK_IN -> "Check-in"
        RoomStatusChangeResponse.Source.CHECK_OUT -> "Check-out"
        RoomStatusChangeResponse.Source.END_OF_DAY -> "Fechamento do dia"
    }

/**
 * Um valor de `from`/`to` do histórico, que o contrato traz como texto livre (o nome do status, o número ou
 * `true`/`false`): nulo é "—"; o texto que a tela não reconhece para o [field] aparece como "Outro (VALOR)".
 */
fun historyValueLabel(
    field: RoomStatusChangeResponse.Field,
    value: String?,
): String {
    if (value == null) return "—"
    val known =
        when (field) {
            RoomStatusChangeResponse.Field.OCCUPANCY -> OCCUPANCY_LABELS[value]
            RoomStatusChangeResponse.Field.GUEST_COUNT -> value.takeIf { DIGITS.matches(it) }?.toIntOrNull()?.toString()
            RoomStatusChangeResponse.Field.HOUSEKEEPING_STATUS -> HOUSEKEEPING_LABELS[value]
            RoomStatusChangeResponse.Field.INSPECTION_PENDING -> YES_NO[value]
            RoomStatusChangeResponse.Field.SERVICE_FLAG -> SERVICE_FLAG_LABELS[value]
        }
    return known ?: "Outro ($value)"
}

fun discrepancyKindLabel(kind: RoomDiscrepancyResponse.Kind): String =
    when (kind) {
        RoomDiscrepancyResponse.Kind.OCCUPIED_BUT_FOUND_VACANT -> "Ocupada na recepção, vaga na governança"
        RoomDiscrepancyResponse.Kind.VACANT_BUT_FOUND_OCCUPIED -> "Vaga na recepção, ocupada na governança"
        RoomDiscrepancyResponse.Kind.GUEST_COUNT_MISMATCH -> "Número de hóspedes diferente"
    }

private val DIGITS = Regex("\\d+")

private val HOUSEKEEPING_LABELS =
    mapOf(
        HousekeepingStatus.DIRTY.name to RoomDisplayStatus.DIRTY.label,
        HousekeepingStatus.CLEAN.name to RoomDisplayStatus.CLEAN.label,
        HousekeepingStatus.INSPECTED.name to RoomDisplayStatus.INSPECTED.label,
    )

private val OCCUPANCY_LABELS = Occupancy.entries.associate { it.name to occupancyLabel(it) }

private val SERVICE_FLAG_LABELS = ServiceFlag.entries.associate { it.name to serviceFlagLabel(it) }

private val YES_NO = mapOf("true" to "Sim", "false" to "Não")
