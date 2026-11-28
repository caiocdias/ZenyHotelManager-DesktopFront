package com.zeny.desktop.seed.housekeeping

import com.zeny.desktop.core.types.Money
import com.zeny.desktop.seed.config.SeededConfig
import com.zeny.desktop.seed.data.DemoData
import com.zeny.desktop.seed.data.SeedReport

private const val FOUND_DESCRIPTION = "Guarda-chuva preto (demonstração)"
private const val FOUND_STORAGE = "Recepção, armário 1"
private const val DAMAGE_DESCRIPTION = "Mancha no carpete (demonstração)"
private const val DAMAGE_COST = "150.00"
private const val NO_STAY = "sem hospedagem do seed; o dano da demonstração foi para uma UH vaga."
private const val NO_VACANT = "nenhuma UH vaga; os achados e danos da demonstração não foram criados."

/** O achado da demo numa UH, com a guarda; o `toString` não mostra os textos (LGPD). */
data class FoundItemSpec(
    val roomId: String,
    val description: String,
    val storagePlace: String,
) {
    override fun toString() = "FoundItemSpec(roomId=$roomId)"
}

/** O dano da demo numa UH, com o custo estimado; o `toString` não mostra o texto (LGPD). */
data class DamageSpec(
    val roomId: String,
    val description: String,
    val estimatedCost: Money,
) {
    override fun toString() = "DamageSpec(roomId=$roomId)"
}

/** O que o seed das ocorrências precisa do servidor; o adaptador fica sobre `seed.core.lostAndFound` e `damages`. */
interface OccurrenceGateway {
    /** As descrições de todos os achados, de todas as páginas e de qualquer status. */
    suspend fun foundDescriptions(): Set<String>

    /** As descrições de todos os danos, de todas as páginas e de qualquer status. */
    suspend fun damageDescriptions(): Set<String>

    suspend fun registerFound(item: FoundItemSpec)

    suspend fun registerDamage(damage: DamageSpec)
}

/**
 * Semeia, com a sessão do administrador e depois das reservas e das hospedagens, 1 achado numa UH vaga (sem reserva
 * do seed e fora de OOO) e 1 dano na UH de uma hospedagem do seed (para o servidor vincular a reserva). Sem
 * hospedagem, o dano vai para outra UH vaga, com aviso. O contrato não tem chave natural: a idempotência é pela
 * descrição, lida em todas as páginas antes de criar.
 */
class OccurrenceSeeder(
    private val gateway: OccurrenceGateway,
    private val report: SeedReport,
) {
    suspend fun seed(
        data: DemoData,
        config: SeededConfig,
    ) {
        val reserved = data.reservations.mapNotNull { it.roomNumber }.toSet()
        val vacant =
            data.rooms
                .filter { !it.outOfOrder && it.number !in reserved }
                .mapNotNull { config.roomIds[it.number] }
        val foundRoom = vacant.firstOrNull()
        if (foundRoom == null) {
            report.warn(NO_VACANT)
            return
        }
        val stay =
            data.reservations
                .filter { it.checkIn }
                .firstNotNullOfOrNull { config.roomIds[it.roomNumber] }
        val damageRoom = stay ?: (vacant.getOrNull(1) ?: foundRoom).also { report.warn(NO_STAY) }
        var created = 0
        var kept = 0
        if (FOUND_DESCRIPTION in gateway.foundDescriptions()) {
            kept++
        } else {
            gateway.registerFound(FoundItemSpec(foundRoom, FOUND_DESCRIPTION, FOUND_STORAGE))
            created++
        }
        if (DAMAGE_DESCRIPTION in gateway.damageDescriptions()) {
            kept++
        } else {
            gateway.registerDamage(DamageSpec(damageRoom, DAMAGE_DESCRIPTION, Money.parse(DAMAGE_COST)))
            created++
        }
        report.occurrences(created, kept)
    }
}
