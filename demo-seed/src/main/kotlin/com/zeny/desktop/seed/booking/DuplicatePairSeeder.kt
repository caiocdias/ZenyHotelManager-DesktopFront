package com.zeny.desktop.seed.booking

import com.zeny.desktop.seed.config.SeededConfig
import com.zeny.desktop.seed.data.DuplicatePairSpec
import com.zeny.desktop.seed.data.SeedItem
import com.zeny.desktop.seed.data.SeedReport

/**
 * Semeia o par de duplicados da demo. A reserva futura do absorvido (pelo `externalId`) marca o par como semeado:
 * achada, nada é criado e os 2 perfis contam como já existentes, porque depois que a demo mescla o par o absorvido
 * some das buscas e o passaporte passa ao sobrevivente, e procurar os perfis criaria outro absorvido. Sem ela, acha
 * ou cria o sobrevivente (pelo CPF) e o absorvido (pelo passaporte) e cria a reserva, o que também retoma uma
 * execução interrompida.
 */
class DuplicatePairSeeder(
    private val gateway: DuplicatePairGateway,
    private val report: SeedReport,
) {
    suspend fun seed(
        pair: DuplicatePairSpec,
        config: SeededConfig,
    ) {
        val reservation = pair.reservation
        if (gateway.findReservation(reservation.externalId) != null) {
            repeat(PROFILES) { report.kept(SeedItem.GUEST) }
            report.kept(SeedItem.RESERVATION)
            report.duplicatePair(created = false)
            return
        }
        findOrCreate({ gateway.guestId(pair.survivor.cpf) }) { gateway.createGuest(pair.survivor, null) }
        val absorbedId =
            findOrCreate({ gateway.guestIdByPassport(pair.absorbed.passport, pair.absorbed.country) }) {
                gateway.createPassportGuest(pair.absorbed)
            }
        val typeId = config.roomTypeIds.getValue(reservation.roomTypeCode.uppercase())
        gateway.createReservation(reservation, absorbedId, typeId, config.ratePlanId)
        report.created(SeedItem.RESERVATION)
        report.duplicatePair(created = true)
    }

    private suspend fun findOrCreate(
        find: suspend () -> String?,
        create: suspend () -> String,
    ): String {
        val existing = find()
        if (existing != null) {
            report.kept(SeedItem.GUEST)
            return existing
        }
        return create().also { report.created(SeedItem.GUEST) }
    }

    private companion object {
        const val PROFILES = 2
    }
}
