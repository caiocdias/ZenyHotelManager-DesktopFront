package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.IssuedAgentToken
import com.zeny.desktop.core.facade.PrintAgent
import kotlinx.coroutines.CompletableDeferred
import java.time.ZoneId

internal const val PRINT_TOKEN = "zpa_Marcador-Token-7731"

internal fun printAgentId(n: Int) = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b${n.toString().padStart(2, '0')}"

internal fun printAgent(
    n: Int,
    name: String = "Agente $n",
    active: Boolean = true,
    lastSeenAt: String? = null,
) = PrintAgent(printAgentId(n), name, active, lastSeenAt, 1)

internal class FakePrintingSource(
    var agents: List<PrintAgent> =
        listOf(printAgent(1, "Recepção", lastSeenAt = "2026-11-10T15:00:00Z"), printAgent(2)),
    var zone: ZoneId? = ZoneId.of("America/Sao_Paulo"),
) : PrintingSource {
    val created = mutableListOf<String>()
    val rotated = mutableListOf<String>()
    val deactivated = mutableListOf<String>()
    var reads = 0
    var readFailure: Exception? = null
    var writeFailure: Exception? = null

    /** Com um portão, `createAgent` e `rotateToken` só respondem quando o teste o libera. */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun agents(): List<PrintAgent> {
        reads++
        readFailure?.let { throw it }
        return agents
    }

    override suspend fun createAgent(name: String): IssuedAgentToken {
        created += name
        gate?.await()
        writeFailure?.let { throw it }
        val agent = printAgent(created.size + 10, name)
        return IssuedAgentToken(agent, PRINT_TOKEN)
    }

    override suspend fun rotateToken(id: String): IssuedAgentToken {
        rotated += id
        gate?.await()
        writeFailure?.let { throw it }
        return IssuedAgentToken(agents.first { it.id == id }, PRINT_TOKEN)
    }

    override suspend fun deactivateAgent(id: String): PrintAgent {
        deactivated += id
        writeFailure?.let { throw it }
        val off = agents.first { it.id == id }.copy(active = false)
        agents = agents.map { if (it.id == id) off else it }
        return off
    }

    override suspend fun hotelZone(): ZoneId? = zone
}
