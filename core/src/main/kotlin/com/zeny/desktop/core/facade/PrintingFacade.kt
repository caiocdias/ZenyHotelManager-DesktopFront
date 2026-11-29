package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.BillingApi
import com.zeny.desktop.sdk.client.FrontdeskApi
import com.zeny.desktop.sdk.client.PrintingApi
import com.zeny.desktop.sdk.client.ReservationsApi
import com.zeny.desktop.sdk.model.ListPrintJobsParamStatus
import com.zeny.desktop.sdk.model.PrintAgentRequest
import com.zeny.desktop.sdk.model.PrintAgentResponse
import com.zeny.desktop.sdk.model.PrintAgentTokenResponse
import com.zeny.desktop.sdk.model.PrintDocumentRequest
import com.zeny.desktop.sdk.model.PrintFolioStatementParamAudience
import com.zeny.desktop.sdk.model.PrintJobResponse
import com.zeny.desktop.sdk.model.PrinterChangeRequest
import com.zeny.desktop.sdk.model.PrinterRequest
import com.zeny.desktop.sdk.model.PrinterResponse
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

private const val JOBS_PAGE_SIZE = 50
private const val NAME_MAX = 100
private const val ADDRESS_MAX = 255

/** O tipo da impressora; vai sempre explícito na criação (ADR 0014) e não muda depois. */
enum class PrinterKind(
    internal val wire: PrinterRequest.Kind,
) {
    THERMAL_ESCPOS(PrinterRequest.Kind.THERMAL_ESCPOS),
    A4_PDF(PrinterRequest.Kind.A4_PDF),
}

/** As situações de um trabalho de impressão, para o filtro da fila. */
enum class PrintJobStatus(
    internal val wire: ListPrintJobsParamStatus,
) {
    PENDING(ListPrintJobsParamStatus.PENDING),
    SENT(ListPrintJobsParamStatus.SENT),
    PRINTED(ListPrintJobsParamStatus.PRINTED),
    FAILED(ListPrintJobsParamStatus.FAILED),
}

/** Um agente de impressão; [lastSeenAt] nulo é "nunca conectado". */
data class PrintAgent(
    val id: String,
    val name: String,
    val active: Boolean,
    val lastSeenAt: String?,
    val version: Long,
)

/** O agente recém-criado ou com o token trocado, com o token que o servidor mostra uma única vez. */
class IssuedAgentToken(
    val agent: PrintAgent,
    val token: String,
) {
    /** Nunca mostra o token. */
    override fun toString(): String = "IssuedAgentToken(agent=${agent.id})"
}

/** Uma impressora; [kind] é o texto do contrato (um valor novo do servidor não quebra o cliente). */
data class Printer(
    val id: String,
    val name: String,
    val kind: String,
    val address: String,
    val agentId: String,
    val active: Boolean,
)

/** Um trabalho da fila; [status] e [documentType] são o texto do contrato. */
data class PrintJob(
    val id: String,
    val printerId: String,
    val documentType: String,
    val status: String,
    val attempts: Int,
    val createdAt: String,
    val sentAt: String?,
    val finishedAt: String?,
    val failureCode: String?,
)

/** Uma página da fila; [nextCursor] nulo é a última. */
data class PrintJobPage(
    val items: List<PrintJob>,
    val nextCursor: String?,
)

/**
 * A impressão: agentes (`printing.agents.manage`), impressoras e fila (`printing.jobs.read`; escrever impressoras
 * pede `printing.agents.manage`) e o envio dos três documentos do hotel, cada um com a `Idempotency-Key` da [Intent].
 * Entradas inválidas lançam [LocalValidationException] antes da rede.
 */
@Suppress("TooManyFunctions") // uma função por operação da API de impressão
class PrintingFacade internal constructor(
    private val printing: PrintingApi,
    private val frontdesk: FrontdeskApi,
    private val reservations: ReservationsApi,
    private val billing: BillingApi,
    private val executor: ApiExecutor,
) {
    suspend fun agents(): List<PrintAgent> =
        executor.execute { printing.listPrintAgents(it.headers) }.value.map { it.toDomain() }

    suspend fun agent(id: String): PrintAgent {
        val uuid = uuidOf(id)
        return executor.execute { printing.getPrintAgent(uuid, it.headers) }.value.toDomain()
    }

    /** Sem `Idempotency-Key` (o contrato): repetir cria outro agente. O token só vem nesta resposta. */
    suspend fun createAgent(name: String): IssuedAgentToken {
        val request = PrintAgentRequest(validName(name))
        val response = executor.execute { printing.createPrintAgent(request, it.headers) }.value
        return IssuedAgentToken(
            PrintAgent(response.id.toString(), response.name, response.active, response.lastSeen(), response.version),
            response.token,
        )
    }

    /** O token atual deixa de valer na hora; o novo só vem nesta resposta. */
    suspend fun rotateToken(id: String): IssuedAgentToken {
        val uuid = uuidOf(id)
        val response = executor.execute { printing.rotatePrintAgentToken(uuid, it.headers) }.value
        return IssuedAgentToken(
            PrintAgent(response.id.toString(), response.name, response.active, response.lastSeen(), response.version),
            response.token,
        )
    }

    suspend fun deactivateAgent(id: String): PrintAgent {
        val uuid = uuidOf(id)
        return executor.execute { printing.deactivatePrintAgent(uuid, it.headers) }.value.toDomain()
    }

    suspend fun printers(): List<Printer> =
        executor.execute { printing.listPrinters(it.headers) }.value.map { it.toDomain() }

    /** A impressora com o `ETag` que o `PUT` devolve no `If-Match`. */
    suspend fun printer(id: String): RegistryVersion<Printer> {
        val uuid = uuidOf(id)
        return versionOf(executor.execute { printing.getPrinter(uuid, it.headers) })
    }

    suspend fun createPrinter(
        name: String,
        kind: PrinterKind,
        address: String,
        agentId: String,
    ): Printer {
        val request = PrinterRequest(validAddress(address), uuidOf(agentId), kind.wire, validName(name))
        return executor.execute { printing.createPrinter(request, it.headers) }.value.toDomain()
    }

    /** O `PUT` com o `ETag` do `GET`; o `kind` não vai (não muda depois da criação). `412`: a impressora mudou. */
    suspend fun updatePrinter(
        id: String,
        name: String,
        address: String,
        agentId: String,
        ifMatch: String,
    ): RegistryVersion<Printer> {
        val uuid = uuidOf(id)
        if (ifMatch.isBlank()) throw LocalValidationException("versão da impressora sem ETag")
        val request = PrinterChangeRequest(validAddress(address), uuidOf(agentId), validName(name))
        return versionOf(executor.execute { printing.updatePrinter(uuid, ifMatch, request, it.headers) })
    }

    suspend fun deactivatePrinter(id: String): Printer {
        val uuid = uuidOf(id)
        return executor.execute { printing.deactivatePrinter(uuid, it.headers) }.value.toDomain()
    }

    suspend fun jobs(
        status: PrintJobStatus?,
        printerId: String?,
        cursor: String?,
        limit: Int = JOBS_PAGE_SIZE,
    ): PrintJobPage {
        val printer = printerId?.let(::uuidOf)
        val page =
            executor.execute { printing.listPrintJobs(status?.wire, printer, cursor, limit, it.headers) }.value
        val next = (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }
        return PrintJobPage(page.items.map { it.toDomain() }, next)
    }

    /** Enfileira a ficha de registro da reserva; devolve o `printJobId`. */
    suspend fun printRegistrationCard(
        reservationId: String,
        printerId: String,
        intent: Intent,
    ): String {
        val id = uuidOf(reservationId)
        val request = PrintDocumentRequest(uuidOf(printerId))
        return executor
            .execute(intent) { frontdesk.printRegistrationCard(id, it.requireIdempotencyKey(), request, it.headers) }
            .value.printJobId
            .toString()
    }

    /** Enfileira a confirmação da reserva; devolve o `printJobId`. */
    suspend fun printConfirmation(
        reservationId: String,
        printerId: String,
        intent: Intent,
    ): String {
        val id = uuidOf(reservationId)
        val request = PrintDocumentRequest(uuidOf(printerId))
        return executor
            .execute(intent) {
                reservations.printReservationConfirmation(id, it.requireIdempotencyKey(), request, it.headers)
            }.value.printJobId
            .toString()
    }

    /** Enfileira o extrato da conta com a [audience] do PDF aberto; devolve o `printJobId`. */
    suspend fun printStatement(
        folioId: String,
        audience: StatementAudience,
        printerId: String,
        intent: Intent,
    ): String {
        val id = uuidOf(folioId)
        val request = PrintDocumentRequest(uuidOf(printerId))
        val wire =
            when (audience) {
                StatementAudience.GUEST -> PrintFolioStatementParamAudience.GUEST
                StatementAudience.INTERNAL -> PrintFolioStatementParamAudience.INTERNAL
            }
        return executor
            .execute(intent) { billing.printFolioStatement(id, wire, it.requireIdempotencyKey(), request, it.headers) }
            .value.printJobId
            .toString()
    }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw LocalValidationException("id inválido")

    private fun validName(name: String): String {
        if (name.isBlank() || name.length > NAME_MAX || name.any { it.isISOControl() }) {
            throw LocalValidationException("nome inválido")
        }
        return name
    }

    private fun validAddress(address: String): String {
        val invalidChar = address.any { it.isISOControl() || it.isWhitespace() }
        if (address.isEmpty() || address.length > ADDRESS_MAX || invalidChar) {
            throw LocalValidationException("endereço inválido")
        }
        return address
    }

    private fun versionOf(response: ApiResponse<PrinterResponse>): RegistryVersion<Printer> {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return RegistryVersion(response.value.toDomain(), etag)
    }
}

private fun optionOf(value: Option<String?>): String? = (value as? Option.Some)?.value?.takeIf { it.isNotBlank() }

private fun PrintAgentResponse.toDomain() = PrintAgent(id.toString(), name, active, optionOf(lastSeenAt), version)

private fun PrintAgentTokenResponse.lastSeen(): String? = optionOf(lastSeenAt)

private fun PrinterResponse.toDomain() = Printer(id.toString(), name, kind, address, agentId.toString(), active)

private fun PrintJobResponse.toDomain() =
    PrintJob(
        id.toString(),
        printerId.toString(),
        documentType,
        status,
        attempts,
        createdAt,
        optionOf(sentAt),
        optionOf(finishedAt),
        optionOf(failureCode),
    )
