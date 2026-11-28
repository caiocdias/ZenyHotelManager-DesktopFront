package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.sdk.model.CashPointResponse

private val CASH_POINT_TEXTS =
    RegistryListTexts("cashpoints", FinanceText.CASH_POINT_NEW, FinanceText.CASH_POINT_READ_ONLY)

/** A aba "Caixas": a lista com o fechamento cego e o formulário do ponto de caixa. */
@Composable
fun CashPointsScreen(state: CashPointsState) {
    RegistryListScreen(
        state = state,
        texts = CASH_POINT_TEXTS,
        rowText = { it.name },
        rowDetail = ::blindCloseSummary,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = CASH_POINT_TEXTS.tag
            val enabled = !state.opening && !state.saving
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, state.fieldErrors["name"], enabled) {
                state.name = it
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = state.blindClose,
                    onCheckedChange = { state.blindClose = it },
                    enabled = enabled,
                    modifier = Modifier.testTag("$tag-blindClose"),
                )
                Text(FinanceText.BLIND_CLOSE)
            }
            RegistryFormActions(state, tag)
        }
    }
}

private fun blindCloseSummary(cashPoint: CashPointResponse): String =
    if (cashPoint.blindClose) FinanceText.BLIND_CLOSE_ON else FinanceText.BLIND_CLOSE_OFF
