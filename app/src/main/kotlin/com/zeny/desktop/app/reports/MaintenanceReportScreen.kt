package com.zeny.desktop.app.reports

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** O relatório de manutenção do período: por status, por categoria e as concluídas com os custos. */
@Composable
fun MaintenanceReportScreen(state: PeriodReportState<MaintenanceView>) {
    PeriodReportFrame(state, "reports-maintenance", { it.empty }) { view ->
        Text(ReportsText.BY_STATUS, style = MaterialTheme.typography.titleMedium)
        view.byStatus.forEachIndexed {
            i,
            line,
            ->
            Text(line, modifier = Modifier.testTag("reports-maintenance-status-$i"))
        }
        Text(ReportsText.BY_CATEGORY, style = MaterialTheme.typography.titleMedium)
        view.byCategory.forEachIndexed {
            i,
            line,
            ->
            Text(line, modifier = Modifier.testTag("reports-maintenance-category-$i"))
        }
        Text(ReportsText.COMPLETED_COSTS, style = MaterialTheme.typography.titleMedium)
        Text(view.completed, modifier = Modifier.testTag("reports-maintenance-completed"))
        view.costs.forEachIndexed { i, line -> Text(line, modifier = Modifier.testTag("reports-maintenance-cost-$i")) }
    }
}
