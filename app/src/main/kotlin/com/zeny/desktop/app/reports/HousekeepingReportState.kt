@file:Suppress("MatchingDeclarationName", "ktlint:standard:filename") // o plano nomeia o arquivo pelo estado

package com.zeny.desktop.app.reports

import com.zeny.desktop.core.facade.ExportRequest
import com.zeny.desktop.core.facade.HousekeepingReport
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.export.FileExport
import kotlinx.coroutines.CoroutineScope

/** O relatório de governança como a tela o mostra: as linhas por camareira, por tipo de limpeza e a voluntária. */
data class HousekeepingView(
    val attendants: List<String>,
    val cleaningTypes: List<String>,
    val voluntary: String,
    val empty: Boolean,
) {
    /** As linhas trazem nomes de colaboradores; ficam fora do `toString`. */
    override fun toString(): String = "HousekeepingView(attendants=${attendants.size}, empty=$empty)"
}

/** O estado do relatório de governança do período, com os nomes pelos [source]; ver [PeriodReportState]. */
fun housekeepingReportState(
    source: ReportsSource,
    scope: CoroutineScope,
    today: BusinessDate?,
    export: FileExport? = null,
): PeriodReportState<HousekeepingView> =
    PeriodReportState(
        scope = scope,
        today = today,
        export = export,
        kind =
            PeriodReportKind(
                filePrefix = ReportsText.HOUSEKEEPING_FILE_NAME,
                load = { from, to ->
                    val report = source.housekeeping(from, to)
                    housekeepingView(
                        report,
                        namesOrEmpty(source::employeeNames),
                        namesOrEmpty(source::cleaningTypeNames),
                        namesOrEmpty(source::roomTypeNames),
                    )
                },
                request = { from, to -> ExportRequest.Housekeeping(from, to) },
            ),
        send = { request, format -> source.export(request, format).bytes },
    )

internal fun housekeepingView(
    report: HousekeepingReport,
    employees: Map<String, String>,
    cleanings: Map<String, String>,
    roomTypes: Map<String, String>,
): HousekeepingView {
    val voluntary = report.voluntary
    return HousekeepingView(
        attendants =
            report.attendants.map {
                "${employees.nameOf(it.employeeId)} · UHs: ${it.rooms} · Créditos: ${it.credits}"
            },
        cleaningTypes =
            report.cleaningTypes.map {
                "${cleanings.nameOf(it.cleaningTypeId)} · ${roomTypes.nameOf(it.roomTypeId)} · " +
                    "Tarefas: ${it.tasks} · Tempo médio: ${ReportsText.average(it.averageMinutes, "min")} · " +
                    "Inspeções: ${it.inspections} · Reprovações: ${it.rejections} · " +
                    "Taxa de reprovação: ${ReportsText.percent(it.rejectionRatePercent)}"
            },
        voluntary =
            "Inspeções voluntárias: ${voluntary.inspections} · Reprovações: ${voluntary.rejections} · " +
                "Taxa de reprovação: ${ReportsText.percent(voluntary.rejectionRatePercent)}",
        empty =
            report.attendants.isEmpty() && report.cleaningTypes.isEmpty() &&
                voluntary.inspections == 0L && voluntary.rejections == 0L,
    )
}
