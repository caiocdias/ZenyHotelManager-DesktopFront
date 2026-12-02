package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.PurgeSimulation
import java.time.ZoneId

internal fun purgeSimulation(
    mode: String = "SIMULATE",
    asOf: String = "2026-12-02T13:15:30.123456Z",
    counts: List<Int> = listOf(11, 22, 33, 44, 55, 66),
) = PurgeSimulation(
    asOf = asOf,
    configuredMode = mode,
    retentionDays = 30,
    fnrhHoldCapDays = 45,
    notDue = counts[0],
    wouldPurge = counts[1],
    wouldPurgePastCap = counts[2],
    heldInHouse = counts[3],
    heldFnrhBlocking = counts[4],
    heldFnrhCapped = counts[5],
)

internal class FakePurgeSimulationSource(
    var simulation: PurgeSimulation = purgeSimulation(),
    var zone: ZoneId? = ZoneId.of("America/Sao_Paulo"),
    var failure: Exception? = null,
) : PurgeSimulationSource {
    var reads = 0

    /** Quando não nulo, a leitura espera por ele (para simular uma leitura em curso). */
    var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    override suspend fun simulation(): PurgeSimulation {
        reads++
        gate?.await()
        failure?.let { throw it }
        return simulation
    }

    override suspend fun hotelZone(): ZoneId? = zone
}
