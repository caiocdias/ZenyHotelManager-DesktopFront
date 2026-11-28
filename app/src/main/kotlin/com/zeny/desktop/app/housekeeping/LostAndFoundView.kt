package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.facade.LostAndFoundItem
import java.time.ZoneId

private const val MAX_STORAGE_PLACE = 100
private const val MAX_RETURNED_TO = 200
private const val MAX_REASON = 500

/** O filtro da lista: o `expired` enviado (nulo: todos). */
enum class LostAndFoundFilter(
    val label: String,
    val expired: Boolean?,
) {
    ALL("Todos", null),
    EXPIRED("Vencidos", true),
    IN_TIME("No prazo", false),
}

/** As ações de quem gere os achados, cada uma com o limite do texto que leva. */
enum class LostAndFoundAction(
    val label: String,
    internal val max: Int,
) {
    STORAGE("Definir guarda", MAX_STORAGE_PLACE),
    RETURN("Devolver", MAX_RETURNED_TO),
    DISCARD("Descartar", MAX_REASON),
    DONATE("Doar", MAX_REASON),
}

/** Uma linha da lista: local, situação, "Prazo de guarda vencido" ([expired], nulo fora dele) e quando foi achado. */
data class LostFoundLine(
    val id: String,
    val location: String,
    val status: String,
    val expired: String?,
    val foundAt: String,
    val source: String,
) {
    override fun toString(): String = "LostFoundLine(id=$id, status=$status)"
}

/** O achado aberto: o local ([title]), as linhas do detalhe e a descrição. Só o id no `toString`. */
data class LostFoundDetailView(
    val id: String,
    val title: String,
    val lines: List<String>,
    val description: String,
) {
    override fun toString(): String = "LostFoundDetailView(id=$id, lines=${lines.size})"
}

/**
 * Os rótulos da aba "Achados": o local pelo número da UH ([roomNumbers], com `rooms.status.read`) ou pelo nome da área
 * ([areaNames], com `rooms.registry.read`; sem eles, "UH"/"Área"), os instantes no fuso do hotel ([zone]; sem ele,
 * "—") e o "a quem" só para quem gere ([manages]). Os textos livres só no detalhe.
 */
internal class LostAndFoundLabels(
    private val manages: Boolean,
) {
    var roomNumbers: Map<String, String>? = null
    var areaNames: Map<String, String>? = null
    var zone: ZoneId? = null

    fun lineOf(item: LostAndFoundItem) =
        LostFoundLine(
            id = item.id,
            location = locationOf(item),
            status = OccurrenceText.lostFoundStatus(item.status),
            expired = OccurrenceText.EXPIRED.takeIf { item.expired },
            foundAt = "Achado em ${HousekeepingText.instant(item.foundAt, zone)}",
            source = OccurrenceText.source(item.source),
        )

    fun detailOf(item: LostAndFoundItem): LostFoundDetailView {
        val lines =
            listOfNotNull(
                "Situação: ${OccurrenceText.lostFoundStatus(item.status)}",
                OccurrenceText.EXPIRED.takeIf { item.expired },
                "Origem: ${OccurrenceText.source(item.source)}",
                "Achado em ${HousekeepingText.instant(item.foundAt, zone)}",
                item.storagePlace?.let { "${OccurrenceText.STORAGE_PLACE}: $it" },
                item.returnedTo?.takeIf { manages }?.let { "${OccurrenceText.RETURNED_TO}: $it" },
                item.disposalReason?.let { "${OccurrenceText.REASON}: $it" },
                item.resolvedAt?.let { "Resolvido em ${HousekeepingText.instant(it, zone)}" },
            )
        return LostFoundDetailView(item.id, locationOf(item), lines, item.description)
    }

    private fun locationOf(item: LostAndFoundItem): String =
        item.roomId?.let { HousekeepingText.room(roomNumbers?.get(it)) }
            ?: item.areaId?.let { areaNames?.get(it) }
            ?: HousekeepingText.AREA
}

/** A recusa do campo antes da rede: o texto vazio ou acima do limite da [action]. */
internal fun fieldErrorOf(
    action: LostAndFoundAction,
    text: String,
): String? {
    val (missing, tooLong) =
        when (action) {
            LostAndFoundAction.STORAGE -> OccurrenceText.NEEDS_STORAGE_PLACE to OccurrenceText.STORAGE_PLACE_TOO_LONG
            LostAndFoundAction.RETURN -> OccurrenceText.NEEDS_RETURNED_TO to OccurrenceText.RETURNED_TO_TOO_LONG
            else -> OccurrenceText.NEEDS_REASON to OccurrenceText.REASON_TOO_LONG
        }
    return when {
        text.isEmpty() -> missing
        text.length > action.max -> tooLong
        else -> null
    }
}
