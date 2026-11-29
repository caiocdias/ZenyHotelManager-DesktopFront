package com.zeny.desktop.app.reports

import com.zeny.desktop.core.facade.ArchivedReport
import com.zeny.desktop.core.facade.AttendantLine
import com.zeny.desktop.core.facade.CleaningTypeLine
import com.zeny.desktop.core.facade.CompletedOrders
import com.zeny.desktop.core.facade.DayPanel
import com.zeny.desktop.core.facade.DayPanelDay
import com.zeny.desktop.core.facade.DayPanelRooms
import com.zeny.desktop.core.facade.ExportFile
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.core.facade.ExportRequest
import com.zeny.desktop.core.facade.HousekeepingReport
import com.zeny.desktop.core.facade.MaintenanceReport
import com.zeny.desktop.core.facade.PdfDocument
import com.zeny.desktop.core.facade.VoluntaryInspections
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal const val DASHBOARD_READ = "reporting.dashboard.read"
internal const val ARCHIVE_READ = "reporting.archive.read"
internal const val FILE_ID = "0190f000-0000-7000-8000-0000000000aa"

internal fun date(
    month: Int,
    day: Int,
) = BusinessDate(LocalDate.of(2026, month, day))

internal fun rooms() = DayPanelRooms(40, 25, 15, 20, 5, 8, 4, 2, 1)

internal fun panelDay(
    day: Int,
    occupancy: String? = "12.5",
) = DayPanelDay(date(11, day), 3, 2, 25, occupancy?.let(::BigDecimal))

internal fun panelOf(vararg days: DayPanelDay) = DayPanel(date(11, 28), days.toList(), rooms())

/** Uma porta falsa: cada leitura devolve o que está em [panel] e [archived], ou espera o [gate] quando há um. */
internal class FakeReportsSource : ReportsSource {
    var panel: () -> DayPanel = { panelOf(panelDay(28), panelDay(29, occupancy = null)) }
    var archived: (BusinessDate) -> List<ArchivedReport> = { emptyList() }
    var pdf: ByteArray = byteArrayOf(0x25, 0x50, 0x44, 0x46)
    var exportBytes: ByteArray = byteArrayOf(1, 2, 3)
    var failure: Throwable? = null
    var zone: ZoneId? = ZoneId.of("America/Sao_Paulo")
    var panelGates = ArrayDeque<CompletableDeferred<Unit>>()
    var archiveGates = ArrayDeque<CompletableDeferred<Unit>>()

    var housekeeping: () -> HousekeepingReport = { housekeepingReportOf() }
    var maintenance: () -> MaintenanceReport = { maintenanceReportOf() }
    var periodGates = ArrayDeque<CompletableDeferred<Unit>>()
    var lookupFailure: Throwable? = null
    var cleaningNames = mapOf(CLEANING_ID to "Faxina completa")
    var roomTypeNames = mapOf(ROOM_TYPE_ID to "Suíte")
    var employeeNames = mapOf(EMPLOYEE_ID to "Maria Souza")

    val periodRequests = mutableListOf<Pair<BusinessDate, BusinessDate>>()
    val panelRequests = mutableListOf<Int>()
    val archiveRequests = mutableListOf<BusinessDate>()
    val downloads = mutableListOf<String>()
    val exports = mutableListOf<Pair<ExportRequest, ExportFormat>>()

    override suspend fun dayPanel(days: Int): DayPanel {
        panelRequests += days
        panelGates.removeFirstOrNull()?.await()
        failure?.let { throw it }
        return panel()
    }

    override suspend fun archive(date: BusinessDate): List<ArchivedReport> {
        archiveRequests += date
        archiveGates.removeFirstOrNull()?.await()
        failure?.let { throw it }
        return archived(date)
    }

    override suspend fun archivedPdf(fileId: String): PdfDocument {
        downloads += fileId
        return PdfDocument(pdf, "nome-do-servidor.pdf")
    }

    override suspend fun export(
        request: ExportRequest,
        format: ExportFormat,
    ): ExportFile {
        exports += request to format
        return ExportFile(exportBytes, format)
    }

    override suspend fun housekeeping(
        from: BusinessDate,
        to: BusinessDate,
    ): HousekeepingReport {
        periodRequests += from to to
        periodGates.removeFirstOrNull()?.await()
        failure?.let { throw it }
        return housekeeping()
    }

    override suspend fun maintenance(
        from: BusinessDate,
        to: BusinessDate,
    ): MaintenanceReport {
        periodRequests += from to to
        periodGates.removeFirstOrNull()?.await()
        failure?.let { throw it }
        return maintenance()
    }

    override suspend fun cleaningTypeNames(): Map<String, String> = lookupFailure?.let { throw it } ?: cleaningNames

    override suspend fun roomTypeNames(): Map<String, String> = lookupFailure?.let { throw it } ?: roomTypeNames

    override suspend fun employeeNames(): Map<String, String> = lookupFailure?.let { throw it } ?: employeeNames

    override suspend fun hotelZone(): ZoneId? = zone
}

internal fun archivedDayReport(kind: String = "DAY_REPORT") =
    ArchivedReport(kind, FILE_ID, Instant.parse("2026-11-27T06:30:00Z"))

internal const val HOUSEKEEPING_READ = "reporting.housekeeping.read"
internal const val MAINTENANCE_READ = "reporting.maintenance.read"
internal const val EMPLOYEE_ID = "0190f000-0000-7000-8000-0000000000e1"
internal const val CLEANING_ID = "0190f000-0000-7000-8000-0000000000c1"
internal const val ROOM_TYPE_ID = "0190f000-0000-7000-8000-0000000000d1"

internal fun housekeepingReportOf(
    from: BusinessDate = date(11, 1),
    to: BusinessDate = date(11, 28),
    attendants: List<AttendantLine> = listOf(AttendantLine(EMPLOYEE_ID, 12, 15)),
    cleaningTypes: List<CleaningTypeLine> =
        listOf(CleaningTypeLine(CLEANING_ID, ROOM_TYPE_ID, 10, 32.5, 8, 2, BigDecimal("25.0"))),
    voluntary: VoluntaryInspections = VoluntaryInspections(3, 1, null),
) = HousekeepingReport(from, to, attendants, cleaningTypes, voluntary)

internal fun maintenanceReportOf(
    byStatus: List<com.zeny.desktop.core.facade.StatusCount> =
        listOf(
            com.zeny.desktop.core.facade
                .StatusCount("OPEN", 4),
            com.zeny.desktop.core.facade
                .StatusCount("DONE", 2),
        ),
    byCategory: List<com.zeny.desktop.core.facade.CategoryCount> =
        listOf(
            com.zeny.desktop.core.facade
                .CategoryCount("PLUMBING", 5),
        ),
    completed: CompletedOrders =
        CompletedOrders(2, 3.5, BigDecimal("100.50"), BigDecimal("20"), BigDecimal("0"), BigDecimal("1234.56")),
) = MaintenanceReport(date(11, 1), date(11, 28), byStatus, byCategory, completed)
