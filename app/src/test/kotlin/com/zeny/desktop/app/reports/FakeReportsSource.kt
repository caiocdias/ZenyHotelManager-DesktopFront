package com.zeny.desktop.app.reports

import com.zeny.desktop.core.facade.ArchivedReport
import com.zeny.desktop.core.facade.DayPanel
import com.zeny.desktop.core.facade.DayPanelDay
import com.zeny.desktop.core.facade.DayPanelRooms
import com.zeny.desktop.core.facade.ExportFile
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.core.facade.ExportRequest
import com.zeny.desktop.core.facade.PdfDocument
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

    override suspend fun hotelZone(): ZoneId? = zone
}

internal fun archivedDayReport(kind: String = "DAY_REPORT") =
    ArchivedReport(kind, FILE_ID, Instant.parse("2026-11-27T06:30:00Z"))
