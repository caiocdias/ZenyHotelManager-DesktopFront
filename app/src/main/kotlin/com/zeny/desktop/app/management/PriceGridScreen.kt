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

private const val TAG = "prices"
private val DAY_FORMAT = DateTimeFormatter.ofPattern("EEE dd/MM", Locale.forLanguageTag("pt-BR"))
private val MONTH_FORMAT = DateTimeFormatter.ofPattern("MMMM 'de' yyyy", Locale.forLanguageTag("pt-BR"))

/**
 * A aba "Preços": o plano, o tipo de UH e o mês; a grade das datas em BRL (com as datas sem preço, as sem preço pela
 * derivação e as faixas que não valem marcadas); e, com `rates.prices.manage` num plano que não é derivado, o botão
 * dos preços em massa. Plano derivado mostra o aviso e nenhuma ação de gravação.
 */
@Composable
fun PriceGridScreen(state: PriceGridState) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.plans.isEmpty() && state.message == null) Text(RateRegistryText.PRICES_NO_PLANS)
        PlanChoice(state)
        RoomTypeChoice(state)
        MonthNavigation(state)
        state.notice?.let { Text(it, modifier = Modifier.testTag("$TAG-notice")) }
        if (state.canWrite) {
            Button(onClick = state::openBulk, modifier = Modifier.testTag("$TAG-bulk-open")) {
                Text(RateRegistryText.BULK_OPEN)
            }
        } else if (!state.canManagePrices) {
            Text(RateRegistryText.PRICES_READ_ONLY, modifier = Modifier.testTag("$TAG-read-only"))
        }
        state.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-message"))
        }
        LazyColumn(Modifier.testTag("$TAG-grid"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(state.days, key = { it.date.toString() }) { DayRow(it) }
        }
    }
    state.bulk?.let { PriceBulkDialog(it, onClose = state::closeBulk) }
}

@Composable
private fun PlanChoice(state: PriceGridState) {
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
}

@Composable
private fun RoomTypeChoice(state: PriceGridState) {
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
}

@Composable
private fun MonthNavigation(state: PriceGridState) {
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
private fun DayRow(day: PriceDay) {
    Row(Modifier.fillMaxWidth().testTag("$TAG-day-${day.date}"), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(day.date.format(DAY_FORMAT), Modifier.padding(end = 4.dp))
        Column {
            if (day.noPrice) {
                Text(RateRegistryText.NO_PRICE, color = MaterialTheme.colorScheme.error)
            } else {
                Text(valuesLine(day))
                if (day.unpricedByDerivation.isNotEmpty()) {
                    Text(
                        "${RateRegistryText.UNPRICED_BY_DERIVATION}: ${day.unpricedByDerivation.joinToString(", ")}",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (day.obsolete.isNotEmpty()) {
                Text(
                    "${RateRegistryText.OBSOLETE_BANDS} (${RateRegistryText.OBSOLETE_NOT_VALID}): " +
                        day.obsolete.joinToString("; "),
                )
            }
        }
    }
}

private fun valuesLine(day: PriceDay): String =
    listOfNotNull(
        day.oneAdult?.let { "${RateRegistryText.ONE_ADULT}: $it" },
        day.twoAdults?.let { "${RateRegistryText.TWO_ADULTS}: $it" },
        day.extraAdult?.let { "${RateRegistryText.EXTRA_ADULT}: $it" },
    ).plus(day.children.map { "${it.label}: ${it.amount}" }).joinToString(" · ")
