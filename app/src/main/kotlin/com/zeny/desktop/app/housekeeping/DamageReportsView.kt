package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.app.folio.FolioText
import com.zeny.desktop.core.facade.DamageReport
import com.zeny.desktop.core.types.Money
import java.time.ZoneId

internal const val DAMAGE_REPORTED = "REPORTED"
internal const val DAMAGE_REVIEWED = "REVIEWED"

/** As situações em que o dano ainda se revisa ou se dispensa. */
private val OPEN_STATUSES = setOf(DAMAGE_REPORTED, DAMAGE_REVIEWED)

/** As ações de quem gere os danos. */
enum class DamageAction(
    val label: String,
) {
    REVIEW("Revisar"),
    CHARGE("Cobrar"),
    WAIVE("Dispensar"),
}

/** Uma linha da lista: local, situação, quando ocorreu e a origem; sem textos livres. */
data class DamageLine(
    val id: String,
    val location: String,
    val status: String,
    val occurredAt: String,
    val source: String,
) {
    override fun toString(): String = "DamageLine(id=$id, status=$status)"
}

/** O dano aberto: o local ([title]), as linhas do detalhe e a descrição. Só o id no `toString`. */
data class DamageDetailView(
    val id: String,
    val title: String,
    val lines: List<String>,
    val description: String,
) {
    override fun toString(): String = "DamageDetailView(id=$id, lines=${lines.size})"
}

/** As ações que a situação e o vínculo do [damage] permitem: "Cobrar" só revisado e com reserva vinculada. */
internal fun actionsOf(damage: DamageReport): List<DamageAction> =
    when {
        damage.status !in OPEN_STATUSES -> emptyList()
        damage.status == DAMAGE_REVIEWED && damage.reservationId != null -> DamageAction.entries.toList()
        else -> listOf(DamageAction.REVIEW, DamageAction.WAIVE)
    }

/**
 * Os rótulos da aba "Danos": o local pelo número da UH ([roomNumbers]) ou pelo nome da área ([areaNames]; sem eles,
 * "UH"/"Área"), os instantes no fuso do hotel ([zone]), o dinheiro no formato da M4, o código de lançamento pelo
 * rótulo ([codeLabels]) e, só para quem gere ([manages]), a reserva vinculada ("Reserva <código>" pelos
 * [reservationCodes]; sem o código, "Reserva vinculada"; sem vínculo, "Sem reserva") e a conta ([folioLabels]). Os
 * textos livres só no detalhe.
 */
internal class DamageLabels(
    private val manages: Boolean,
) {
    var roomNumbers: Map<String, String>? = null
    var areaNames: Map<String, String>? = null
    var zone: ZoneId? = null
    val codeLabels = mutableMapOf<String, String>()
    val reservationCodes = mutableMapOf<String, String>()
    val folioLabels = mutableMapOf<String, String>()

    fun lineOf(damage: DamageReport) =
        DamageLine(
            id = damage.id,
            location = locationOf(damage),
            status = OccurrenceText.damageStatus(damage.status),
            occurredAt = occurredAt(damage),
            source = OccurrenceText.source(damage.source),
        )

    fun detailOf(damage: DamageReport): DamageDetailView {
        val lines =
            listOfNotNull(
                "Situação: ${OccurrenceText.damageStatus(damage.status)}",
                "Origem: ${OccurrenceText.source(damage.source)}",
                occurredAt(damage),
                damage.estimatedCost?.let { "${OccurrenceText.ESTIMATED_COST}: ${moneyText(it)}" },
                damage.finalAmount?.let { "${OccurrenceText.FINAL_AMOUNT}: ${moneyText(it)}" },
                codeLine(damage.transactionCodeId),
            ) + managerLines(damage) + listOfNotNull(damage.waiverReason?.let { "${OccurrenceText.REASON}: $it" })
        return DamageDetailView(damage.id, locationOf(damage), lines, damage.description)
    }

    /** "Código de lançamento: <código — nome>", só com o rótulo conhecido (nunca o id). */
    fun codeLine(codeId: String?): String? =
        codeId?.let(codeLabels::get)?.let { "${OccurrenceText.TRANSACTION_CODE}: $it" }

    /** "Conta: <rótulo da M4>"; a conta fora das lidas (o roteamento desviou, ou encerrou) fica "Conta da reserva". */
    fun folioLine(folioId: String): String =
        "${OccurrenceText.FOLIO}: ${folioLabels[folioId] ?: OccurrenceText.CHARGED_FOLIO_UNKNOWN}"

    private fun managerLines(damage: DamageReport): List<String> {
        if (!manages) return emptyList()
        val reservation =
            damage.reservationId?.let { id ->
                reservationCodes[id]?.let(OccurrenceText::reservation) ?: OccurrenceText.LINKED_RESERVATION
            } ?: OccurrenceText.NO_RESERVATION
        return listOfNotNull(
            reservation,
            OccurrenceText.ONLY_WAIVE.takeIf { damage.reservationId == null && damage.status in OPEN_STATUSES },
            damage.folioId?.let(::folioLine),
            OccurrenceText.POSTED.takeIf { damage.postingId != null },
        )
    }

    private fun occurredAt(damage: DamageReport) = "Ocorrido em ${HousekeepingText.instant(damage.occurredAt, zone)}"

    private fun locationOf(damage: DamageReport): String =
        damage.roomId?.let { HousekeepingText.room(roomNumbers?.get(it)) }
            ?: damage.areaId?.let { areaNames?.get(it) }
            ?: HousekeepingText.AREA
}

/** O dinheiro do servidor no formato da M4 (`R$ 1.234,56`). */
internal fun moneyText(value: Money): String = FolioText.money(value.toApi())
