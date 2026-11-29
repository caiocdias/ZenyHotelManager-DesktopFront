package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.parseApiInstant
import com.zeny.desktop.sdk.client.FilesApi
import com.zeny.desktop.sdk.client.ReportingApi
import com.zeny.desktop.sdk.model.AttendantReportResponse
import com.zeny.desktop.sdk.model.CleaningTypeReportResponse
import com.zeny.desktop.sdk.model.DayPanelDayResponse
import com.zeny.desktop.sdk.model.DayPanelRoomsResponse
import com.zeny.desktop.sdk.model.VoluntaryInspectionsResponse
import de.quati.kotlin.util.Option
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.statement.HttpStatement
import io.ktor.http.ContentType
import java.math.BigDecimal
import java.time.Instant
import kotlin.uuid.Uuid

private const val MAX_EXPORT_BYTES = 20L * 1024 * 1024
private const val MIN_DAYS = 1
private const val MAX_DAYS = 30
private const val XLSX_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/** O formato de uma exportação. */
enum class ExportFormat(
    val extension: String,
) {
    CSV("csv"),
    XLSX("xlsx"),
}

/** O que exportar: os três relatórios e as pendências do fechamento. */
sealed interface ExportRequest {
    data class DayPanel(
        val days: Int,
    ) : ExportRequest

    data class Housekeeping(
        val from: BusinessDate,
        val to: BusinessDate,
    ) : ExportRequest

    data class Maintenance(
        val from: BusinessDate,
        val to: BusinessDate,
    ) : ExportRequest

    data object EndOfDayPending : ExportRequest
}

/** Uma exportação, só em memória, com os bytes exatos do servidor; os bytes ficam fora do `toString`. */
class ExportFile(
    val bytes: ByteArray,
    val format: ExportFormat,
) {
    override fun toString(): String = "ExportFile($format, ${bytes.size} bytes)"
}

data class DayPanel(
    val businessDate: BusinessDate,
    val days: List<DayPanelDay>,
    val rooms: DayPanelRooms,
)

data class DayPanelDay(
    val date: BusinessDate,
    val arrivals: Long,
    val departures: Long,
    val hosted: Long,
    val occupancyPercent: BigDecimal?,
)

data class DayPanelRooms(
    val active: Long,
    val occupied: Long,
    val vacant: Long,
    val clean: Long,
    val dirty: Long,
    val inspected: Long,
    val inspectionPending: Long,
    val outOfOrder: Long,
    val outOfService: Long,
)

data class HousekeepingReport(
    val from: BusinessDate,
    val to: BusinessDate,
    val attendants: List<AttendantLine>,
    val cleaningTypes: List<CleaningTypeLine>,
    val voluntary: VoluntaryInspections,
)

data class AttendantLine(
    val employeeId: String,
    val rooms: Long,
    val credits: Long,
)

data class CleaningTypeLine(
    val cleaningTypeId: String,
    val roomTypeId: String,
    val tasks: Long,
    val averageMinutes: Double?,
    val inspections: Long,
    val rejections: Long,
    val rejectionRatePercent: BigDecimal?,
)

data class VoluntaryInspections(
    val inspections: Long,
    val rejections: Long,
    val rejectionRatePercent: BigDecimal?,
)

data class MaintenanceReport(
    val from: BusinessDate,
    val to: BusinessDate,
    val byStatus: List<StatusCount>,
    val byCategory: List<CategoryCount>,
    val completed: CompletedOrders,
)

data class StatusCount(
    val status: String,
    val orders: Long,
)

data class CategoryCount(
    val category: String,
    val orders: Long,
)

data class CompletedOrders(
    val orders: Long,
    val averageHours: Double?,
    val laborCost: BigDecimal,
    val partsCost: BigDecimal,
    val thirdPartyCost: BigDecimal,
    val totalCost: BigDecimal,
)

data class ArchivedReport(
    val kind: String,
    val fileId: String,
    val createdAt: Instant,
)

/**
 * Os relatórios operacionais, o arquivo do fechamento e as exportações em CSV e XLSX. Cada leitura exige a permissão
 * dela (o servidor decide; `403` sobe como `ApiError.Problem`). Argumento fora do contrato local (dias fora de 1..30,
 * id que não é UUID) lança `IllegalArgumentException` antes da rede. Valor da resposta fora do contrato (data, instante
 * ou decimal) é `IncompatibleResponse`, sem o valor na mensagem. Percentuais e custos mantêm os decimais da resposta.
 */
class ReportsFacade internal constructor(
    private val reporting: ReportingApi,
    private val files: FilesApi,
    private val executor: ApiExecutor,
) {
    /** O painel dos próximos [days] dias (1 a 30), a partir da data operacional. */
    suspend fun dayPanel(days: Int): DayPanel {
        require(days in MIN_DAYS..MAX_DAYS) { "dias fora de 1 a 30" }
        val r = executor.execute { reporting.getDayPanel(days, it.headers) }.value
        return DayPanel(dateOf(r.businessDate), r.days.map(::dayOf), roomsOf(r.rooms))
    }

    /** O relatório de governança de [from] a [to], inclusive. */
    suspend fun housekeeping(
        from: BusinessDate,
        to: BusinessDate,
    ): HousekeepingReport {
        val r = executor.execute { reporting.getHousekeepingReport(from.toApi(), to.toApi(), it.headers) }.value
        return HousekeepingReport(
            from = dateOf(r.from),
            to = dateOf(r.to),
            attendants = r.attendants.map(::attendantOf),
            cleaningTypes = r.cleaningTypes.map(::cleaningTypeOf),
            voluntary = voluntaryOf(r.voluntaryInspections),
        )
    }

    /** O relatório de manutenção de [from] a [to], inclusive. */
    suspend fun maintenance(
        from: BusinessDate,
        to: BusinessDate,
    ): MaintenanceReport {
        val r = executor.execute { reporting.getMaintenanceReport(from.toApi(), to.toApi(), it.headers) }.value
        return MaintenanceReport(
            from = dateOf(r.from),
            to = dateOf(r.to),
            byStatus = r.byStatus.map { StatusCount(it.status, it.orders) },
            byCategory = r.byCategory.map { CategoryCount(it.category, it.orders) },
            completed =
                r.completed.let {
                    CompletedOrders(
                        orders = it.orders,
                        averageHours = it.averageHours.orNull(),
                        laborCost = decimalOf(it.laborCost, COST_TEXT),
                        partsCost = decimalOf(it.partsCost, COST_TEXT),
                        thirdPartyCost = decimalOf(it.thirdPartyCost, COST_TEXT),
                        totalCost = decimalOf(it.totalCost, COST_TEXT),
                    )
                },
        )
    }

    /** Os documentos arquivados do fechamento da data [date]; vazio quando não há arquivo. */
    suspend fun archive(date: BusinessDate): List<ArchivedReport> =
        executor.execute { reporting.getReportsArchive(date.toApi(), it.headers) }.value.reports.map {
            ArchivedReport(it.kind, it.fileId.toString(), instantOf(it.createdAt))
        }

    /**
     * O PDF arquivado [fileId], pelo download assinado (que pede o conteúdo só ao servidor configurado, sem seguir a
     * URL) e com a mesma validação dos outros PDFs (tipo, assinatura, tamanho de até 20 MB).
     */
    suspend fun archivedPdf(fileId: String): PdfDocument {
        val id = Uuid.parseOrNull(fileId) ?: throw IllegalArgumentException("id de arquivo inválido")
        return pdfOf(downloadSigned(files, executor, id, MAX_PDF_BYTES))
    }

    /**
     * A exportação [request] no [format], com os bytes do servidor. Só o tipo do formato (`text/csv` ou XLSX), corpo
     * não vazio e até 20 MB são aceitos; senão `IncompatibleResponse`, sem os bytes na causa.
     */
    suspend fun export(
        request: ExportRequest,
        format: ExportFormat,
    ): ExportFile {
        if (request is ExportRequest.DayPanel) require(request.days in MIN_DAYS..MAX_DAYS) { "dias fora de 1 a 30" }
        val type = if (format == ExportFormat.CSV) ContentType.Text.CSV else ContentType.parse(XLSX_TYPE)
        val response = executor.executeBytes(MAX_EXPORT_BYTES) { call(request, format, type, it.headers) }
        if (response.bytes.isEmpty() || !mediaTypeMatches(response.contentType, type)) {
            throw unreadable("exportação incompatível")
        }
        return ExportFile(response.bytes, format)
    }

    private suspend fun call(
        request: ExportRequest,
        format: ExportFormat,
        type: ContentType,
        block: HttpRequestBuilder.() -> Unit,
    ): HttpStatement {
        val csv = format == ExportFormat.CSV
        return when (request) {
            is ExportRequest.DayPanel -> {
                val days = request.days
                if (csv) {
                    reporting.prepareGetDayPanelCsv(days, type, block)
                } else {
                    reporting.prepareGetDayPanelXlsx(days, type, block)
                }
            }

            is ExportRequest.Housekeeping -> {
                val (from, to) = request.from.toApi() to request.to.toApi()
                if (csv) {
                    reporting.prepareGetHousekeepingReportCsv(from, to, type, block)
                } else {
                    reporting.prepareGetHousekeepingReportXlsx(from, to, type, block)
                }
            }

            is ExportRequest.Maintenance -> {
                val (from, to) = request.from.toApi() to request.to.toApi()
                if (csv) {
                    reporting.prepareGetMaintenanceReportCsv(from, to, type, block)
                } else {
                    reporting.prepareGetMaintenanceReportXlsx(from, to, type, block)
                }
            }

            ExportRequest.EndOfDayPending -> {
                if (csv) {
                    reporting.prepareGetEndOfDayPendingCsv(type, block)
                } else {
                    reporting.prepareGetEndOfDayPendingXlsx(type, block)
                }
            }
        }
    }
}

private fun dayOf(it: DayPanelDayResponse) =
    DayPanelDay(dateOf(it.date), it.arrivals, it.departures, it.hosted, percentOrNull(it.occupancy.orNull()))

private fun roomsOf(it: DayPanelRoomsResponse) =
    DayPanelRooms(
        it.active,
        it.occupied,
        it.vacant,
        it.clean,
        it.dirty,
        it.inspected,
        it.inspectionPending,
        it.outOfOrder,
        it.outOfService,
    )

private fun attendantOf(it: AttendantReportResponse) = AttendantLine(it.employeeId.toString(), it.rooms, it.credits)

private fun cleaningTypeOf(it: CleaningTypeReportResponse) =
    CleaningTypeLine(
        it.cleaningTypeId.toString(),
        it.roomTypeId.toString(),
        it.tasks,
        it.averageMinutes.orNull(),
        it.inspections,
        it.rejections,
        percentOrNull(it.rejectionRate.orNull()),
    )

private fun voluntaryOf(it: VoluntaryInspectionsResponse) =
    VoluntaryInspections(it.inspections, it.rejections, percentOrNull(it.rejectionRate.orNull()))

private fun <T> Option<T?>.orNull(): T? = (this as? Option.Some)?.value

/** Percentual do contrato (`occupancy`, `rejectionRate`): até 3 dígitos inteiros e 4 casas. */
private val PERCENT_TEXT = Regex("""^-?\d{1,3}(\.\d{1,4})?$""")

/** Custo do contrato: inteiros e até 2 casas. */
private val COST_TEXT = Regex("""^-?\d+(\.\d{1,2})?$""")

private fun percentOrNull(text: String?): BigDecimal? = text?.let { decimalOf(it, PERCENT_TEXT) }

private fun decimalOf(
    text: String,
    pattern: Regex,
): BigDecimal {
    if (!pattern.matches(text)) throw unreadable("decimal ilegível")
    return text.toBigDecimal()
}

private fun dateOf(text: String): BusinessDate =
    try {
        BusinessDate.parse(text)
    } catch (_: IllegalArgumentException) {
        throw unreadable("data ilegível")
    }

private fun instantOf(text: String): Instant =
    try {
        parseApiInstant(text)
    } catch (_: IllegalArgumentException) {
        throw unreadable("instante ilegível")
    }

private fun unreadable(what: String) =
    ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException(what)))
