package com.zeny.desktop.core.facade

import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.sdk.client.GuestsApi

/** Os valores conhecidos de [PurgeSimulation.configuredMode]; o servidor pode mandar outros. */
object PurgeModes {
    const val OFF = "OFF"
    const val SIMULATE = "SIMULATE"
    const val PURGE = "PURGE"
}

/**
 * O que o expurgo dos dados sensíveis da FNRH faria agora. [asOf] é o instante de corte, no texto ISO-8601 que o
 * servidor mandou; [configuredMode] é o valor cru, inclusive um que esta versão não conhece.
 */
data class PurgeSimulation(
    val asOf: String,
    val configuredMode: String,
    val retentionDays: Long,
    val fnrhHoldCapDays: Long,
    val notDue: Int,
    val wouldPurge: Int,
    val wouldPurgePastCap: Int,
    val heldInHouse: Int,
    val heldFnrhBlocking: Int,
    val heldFnrhCapped: Int,
)

/** A simulação do expurgo (`guests.purge.simulate`): só conta, e cada leitura fica na trilha de auditoria. */
class GuestPurgeFacade internal constructor(
    private val guests: GuestsApi,
    private val executor: ApiExecutor,
) {
    suspend fun simulation(): PurgeSimulation {
        val response = executor.execute { guests.simulateGuestSensitiveDataPurge(it.headers) }.value
        return PurgeSimulation(
            asOf = response.asOf,
            configuredMode = response.configuredMode,
            retentionDays = response.retentionDays,
            fnrhHoldCapDays = response.fnrhHoldCapDays,
            notDue = response.notDue,
            wouldPurge = response.wouldPurge,
            wouldPurgePastCap = response.wouldPurgePastCap,
            heldInHouse = response.heldInHouse,
            heldFnrhBlocking = response.heldFnrhBlocking,
            heldFnrhCapped = response.heldFnrhCapped,
        )
    }
}
