@file:Suppress("MatchingDeclarationName", "ktlint:standard:filename") // o plano nomeia o arquivo pelo estado

package com.zeny.desktop.app.reports

import com.zeny.desktop.core.facade.ExportRequest
import com.zeny.desktop.core.facade.MaintenanceReport
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.export.FileExport
import kotlinx.coroutines.CoroutineScope

/** O relatório de manutenção como a tela o mostra: por status, por categoria e as concluídas com os custos. */
data class MaintenanceView(
    val byStatus: List<String>,
    val byCategory: List<String>,
    val completed: String,
    val costs: List<String>,
    val empty: Boolean,
)

/** O estado do relatório de manutenção do período; ver [PeriodReportState]. */
fun maintenanceReportState(
    source: ReportsSource,
    scope: CoroutineScope,
    today: BusinessDate?,
    export: FileExport? = null,
): PeriodReportState<MaintenanceView> =
    PeriodReportState(
        scope = scope,
        today = today,
        export = export,
        kind =
            PeriodReportKind(
                filePrefix = ReportsText.MAINTENANCE_FILE_NAME,
                load = { from, to -> maintenanceView(source.maintenance(from, to)) },
                request = { from, to -> ExportRequest.Maintenance(from, to) },
            ),
        send = { request, format -> source.export(request, format).bytes },
    )

internal fun maintenanceView(report: MaintenanceReport): MaintenanceView {
    val done = report.completed
    return MaintenanceView(
        byStatus = report.byStatus.map { "${ReportsText.maintenanceStatus(it.status)}: ${it.orders}" },
        byCategory = report.byCategory.map { "${ReportsText.maintenanceCategory(it.category)}: ${it.orders}" },
        completed = "Concluídas: ${done.orders} · Tempo médio: ${ReportsText.average(done.averageHours, "h")}",
        costs =
            listOf(
                "Mão de obra: ${ReportsText.cost(done.laborCost)}",
                "Peças: ${ReportsText.cost(done.partsCost)}",
                "Terceiros: ${ReportsText.cost(done.thirdPartyCost)}",
                "Total: ${ReportsText.cost(done.totalCost)}",
            ),
        empty = report.byStatus.isEmpty() && report.byCategory.isEmpty() && done.orders == 0L,
    )
}
