package com.zeny.desktop.app.reports

import com.zeny.desktop.core.facade.ArchivedReport
import com.zeny.desktop.core.facade.DayPanel
import com.zeny.desktop.core.facade.ExportFile
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.core.facade.ExportRequest
import com.zeny.desktop.core.facade.HousekeepingReport
import com.zeny.desktop.core.facade.MaintenanceReport
import com.zeny.desktop.core.facade.PdfDocument
import com.zeny.desktop.core.types.BusinessDate
import java.time.ZoneId

/**
 * O que a área "Relatórios" usa do servidor: o painel do dia (`reporting.dashboard.read`), o arquivo do fechamento e o
 * PDF dele (`reporting.archive.read`), as exportações em CSV e XLSX e o fuso do hotel (nulo quando o servidor não manda
 * um válido). Os erros vêm como `ApiError`.
 */
interface ReportsSource {
    /** O painel dos próximos [days] dias (1 a 30), a partir da data operacional. */
    suspend fun dayPanel(days: Int): DayPanel

    /** Os documentos arquivados do fechamento da [date]; vazio sem arquivo. */
    suspend fun archive(date: BusinessDate): List<ArchivedReport>

    /** O PDF arquivado [fileId], baixado só do servidor configurado. */
    suspend fun archivedPdf(fileId: String): PdfDocument

    /** A exportação [request] no [format], com os bytes do servidor. */
    suspend fun export(
        request: ExportRequest,
        format: ExportFormat,
    ): ExportFile

    /** O relatório de governança de [from] a [to], inclusive (`reporting.housekeeping.read`). */
    suspend fun housekeeping(
        from: BusinessDate,
        to: BusinessDate,
    ): HousekeepingReport

    /** O relatório de manutenção de [from] a [to], inclusive (`reporting.maintenance.read`). */
    suspend fun maintenance(
        from: BusinessDate,
        to: BusinessDate,
    ): MaintenanceReport

    /** Os nomes dos tipos de limpeza por id; a leitura recusada lança, e quem chama cai em "Não identificado". */
    suspend fun cleaningTypeNames(): Map<String, String>

    /** Os nomes dos tipos de UH por id. */
    suspend fun roomTypeNames(): Map<String, String>

    /** Os nomes dos colaboradores por id. */
    suspend fun employeeNames(): Map<String, String>

    suspend fun hotelZone(): ZoneId?
}
