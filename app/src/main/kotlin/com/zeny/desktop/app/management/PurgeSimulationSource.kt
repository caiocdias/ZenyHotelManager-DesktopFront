package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.PurgeSimulation
import java.time.ZoneId

/** A permissão de simular o expurgo dos dados sensíveis (e de ver a seção "Expurgo de dados sensíveis"). */
internal const val GUESTS_PURGE_SIMULATE = "guests.purge.simulate"

/**
 * O que a seção "Expurgo de dados sensíveis" da "Gestão" usa do servidor: a simulação, que só conta e grava uma
 * entrada na trilha a cada leitura, e o fuso do hotel. Os erros vêm como `ApiError`.
 */
interface PurgeSimulationSource {
    suspend fun simulation(): PurgeSimulation

    suspend fun hotelZone(): ZoneId?
}
