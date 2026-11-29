package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.IssuedAgentToken
import com.zeny.desktop.core.facade.PrintAgent
import com.zeny.desktop.core.facade.PrintJob
import com.zeny.desktop.core.facade.PrintJobPage
import com.zeny.desktop.core.facade.PrintJobStatus
import com.zeny.desktop.core.facade.Printer
import com.zeny.desktop.core.facade.PrinterKind
import com.zeny.desktop.core.facade.RegistryVersion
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

internal fun printerId(n: Int) = "0199d6b8-2a2e-7a3b-8c4d-5e6f7a8b9c${n.toString().padStart(2, '0')}"

internal fun printerOf(
    n: Int,
    name: String = "Impressora $n",
    kind: String = "THERMAL_ESCPOS",
    address: String = "tcp://10.0.0.$n:9100",
    agentId: String = printAgentId(1),
) = Printer(printerId(n), name, kind, address, agentId, true)

internal fun printJob(
    n: Int,
    printerId: String = printerId(1),
    documentType: String = "frontdesk.registration-card",
    status: String = "PRINTED",
    failureCode: String? = null,
) = PrintJob(
    "0199d6b8-3b2e-7a3b-8c4d-5e6f7a8b9d${n.toString().padStart(2, '0')}",
    printerId,
    documentType,
    status,
    1,
    "2026-11-10T15:00:00Z",
    null,
    null,
    failureCode,
)

internal class FakePrintingSource(
    var agents: List<PrintAgent> =
        listOf(printAgent(1, "Recepção", lastSeenAt = "2026-11-10T15:00:00Z"), printAgent(2)),
    var zone: ZoneId? = ZoneId.of("America/Sao_Paulo"),
    var printers: List<Printer> = listOf(printerOf(1), printerOf(2, kind = "A4_PDF", agentId = printAgentId(2))),
    var jobPages: Map<String?, PrintJobPage> = mapOf(null to PrintJobPage(listOf(printJob(1)), null)),
) : PrintingSource {
    /** O `ETag` atual das impressoras; o `PUT` com outro devolve `412`. */
    var printerEtag = "\"p1\""
    val createdPrinters = mutableListOf<List<Any>>()
    val updatedPrinters = mutableListOf<List<String>>()
    val deactivatedPrinters = mutableListOf<String>()
    val jobCalls = mutableListOf<Triple<PrintJobStatus?, String?, String?>>()
    var printerReads = 0
    var printersFailure: Exception? = null
    var printerWriteFailure: Exception? = null
    var jobsFailure: Exception? = null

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

    override suspend fun printers(): List<Printer> {
        printerReads++
        printersFailure?.let { throw it }
        return printers
    }

    override suspend fun printer(id: String): RegistryVersion<Printer> =
        RegistryVersion(printers.first { it.id == id }, printerEtag)

    override suspend fun createPrinter(
        name: String,
        kind: PrinterKind,
        address: String,
        agentId: String,
    ): Printer {
        createdPrinters += listOf(name, kind, address, agentId)
        printerWriteFailure?.let { throw it }
        val created = printerOf(printers.size + 10, name, kind.name, address, agentId)
        printers = printers + created
        return created
    }

    override suspend fun updatePrinter(
        id: String,
        name: String,
        address: String,
        agentId: String,
        ifMatch: String,
    ): RegistryVersion<Printer> {
        updatedPrinters += listOf(id, name, address, agentId, ifMatch)
        printerWriteFailure?.let { throw it }
        if (ifMatch != printerEtag) throw ApiError.PreconditionFailed(null)
        val changed = printers.first { it.id == id }.copy(name = name, address = address, agentId = agentId)
        printers = printers.map { if (it.id == id) changed else it }
        printerEtag = "\"p2\""
        return RegistryVersion(changed, printerEtag)
    }

    override suspend fun deactivatePrinter(id: String): Printer {
        deactivatedPrinters += id
        printerWriteFailure?.let { throw it }
        val off = printers.first { it.id == id }.copy(active = false)
        printers = printers.map { if (it.id == id) off else it }
        return off
    }

    override suspend fun jobs(
        status: PrintJobStatus?,
        printerId: String?,
        cursor: String?,
    ): PrintJobPage {
        jobCalls += Triple(status, printerId, cursor)
        jobsFailure?.let { throw it }
        return jobPages.getValue(cursor)
    }
}
