package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val TAG = "restrictions"
private val DAY_FORMAT = DateTimeFormatter.ofPattern("EEE dd/MM", Locale.forLanguageTag("pt-BR"))
private val MONTH_FORMAT = DateTimeFormatter.ofPattern("MMMM 'de' yyyy", Locale.forLanguageTag("pt-BR"))

/**
 * A aba "Restrições": o plano, o tipo de UH e o mês; as datas com restrição gravada (a geral do plano, a do tipo e a
 * efetiva, com o herdado do plano marcado); e, com `rates.restrictions.manage`, o botão das restrições em massa.
 */
@Composable
fun RestrictionGridScreen(state: RestrictionGridState) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.plans.isEmpty() && state.message == null) Text(RestrictionText.NO_PLANS)
        Text(RateRegistryText.PRICES_PLAN, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            state.plans.forEach { plan ->
                FilterChip(
                    selected = state.planId == plan.id.toString(),
                    onClick = { state.choosePlan(plan.id.toString()) },
                    label = { Text("${plan.code} · ${plan.name}") },
                    modifier = Modifier.testTag("$TAG-plan-${plan.id}"),
                )
            }
        }
        Text(RateRegistryText.PRICES_ROOM_TYPE, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            state.roomTypes.forEach { type ->
                FilterChip(
                    selected = state.roomTypeId == type.id.toString(),
                    onClick = { state.chooseRoomType(type.id.toString()) },
                    label = { Text(type.name) },
                    modifier = Modifier.testTag("$TAG-type-${type.id}"),
                )
            }
        }
        MonthNavigation(state)
        if (state.canManage) {
            Button(onClick = state::openBulk, modifier = Modifier.testTag("$TAG-bulk-open")) {
                Text(RestrictionText.OPEN)
            }
        } else {
            Text(RestrictionText.READ_ONLY, modifier = Modifier.testTag("$TAG-read-only"))
        }
        state.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-message"))
        }
        if (state.empty) {
            Text(RestrictionText.NO_RESTRICTIONS, modifier = Modifier.testTag("$TAG-empty"))
        }
        LazyColumn(Modifier.testTag("$TAG-grid"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(state.days, key = { it.date.toString() }) { DayRow(it) }
        }
    }
    state.bulk?.let { RestrictionBulkDialog(it, onClose = state::closeBulk) }
}

@Composable
private fun MonthNavigation(state: RestrictionGridState) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = state::previousMonth, modifier = Modifier.testTag("$TAG-previous")) {
            Text(RateRegistryText.PRICES_PREVIOUS_MONTH)
        }
        Text(
            state.month.atDay(1).format(MONTH_FORMAT),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.testTag("$TAG-month"),
        )
        OutlinedButton(onClick = state::nextMonth, modifier = Modifier.testTag("$TAG-next")) {
            Text(RateRegistryText.PRICES_NEXT_MONTH)
        }
    }
}

@Composable
private fun DayRow(day: RestrictionDay) {
    Row(Modifier.fillMaxWidth().testTag("$TAG-day-${day.date}"), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(day.date.format(DAY_FORMAT), Modifier.padding(end = 4.dp))
        Column {
            Text("${RestrictionText.GENERAL_COLUMN}: ${joined(day.general)}")
            Text("${RestrictionText.TYPE_COLUMN}: ${joined(day.specific)}")
            Text("${RestrictionText.EFFECTIVE_COLUMN}: ${joined(day.effective)}")
        }
    }
}

private fun joined(cells: List<RestrictionCell>): String =
    cells
        .joinToString("; ") { if (it.inherited) "${it.text} ${RestrictionText.INHERITED}" else it.text }
        .ifEmpty { "—" }
