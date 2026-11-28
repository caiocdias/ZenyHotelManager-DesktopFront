package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.RevenueGroup
import com.zeny.desktop.core.facade.TransactionCodeKind
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import de.quati.kotlin.util.Option

private val CODE_TEXTS = RegistryListTexts("codes", FinanceText.CODE_NEW, FinanceText.CODE_READ_ONLY)

/** A aba "Códigos": a lista com tipo, grupo e taxa e o formulário do código de lançamento. */
@Composable
fun TransactionCodesScreen(state: TransactionCodesState) {
    RegistryListScreen(
        state = state,
        texts = CODE_TEXTS,
        rowText = { "${it.code} · ${it.name}" },
        rowDetail = ::codeSummary,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = CODE_TEXTS.tag
            val enabled = !state.opening && !state.saving
            val errors = state.fieldErrors
            RegistryField(tag, "code", FinanceText.CODE_FIELD, state.code, errors["code"], enabled) {
                state.code = it.uppercase()
            }
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, errors["name"], enabled) { state.name = it }
            KindAndGroup(state, tag, enabled)
            ServiceChargeFields(state, tag, enabled)
            RegistryField(
                tag,
                "fiscalClassification",
                FinanceText.FISCAL_CLASSIFICATION,
                state.fiscalClassification,
                errors["fiscalClassification"],
                enabled,
            ) { state.fiscalClassification = it }
            RegistryFormActions(state, tag)
        }
    }
}

/** O tipo e o grupo de receita: escolhidos na criação; na alteração só se leem. */
@Composable
private fun KindAndGroup(
    state: TransactionCodesState,
    tag: String,
    enabled: Boolean,
) {
    val choosable = enabled && !state.editing
    Text(FinanceText.KIND)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TransactionCodeKind.entries.forEach {
            FilterChip(
                selected = state.kind == it,
                onClick = { state.chooseKind(it) },
                label = { Text(FinanceText.kind(it)) },
                enabled = choosable,
                modifier = Modifier.testTag("$tag-kind-${it.value}"),
            )
        }
    }
    Text(FinanceText.REVENUE_GROUP)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        RevenueGroup.entries.forEach {
            FilterChip(
                selected = state.revenueGroup == it,
                onClick = { state.chooseRevenueGroup(it) },
                label = { Text(FinanceText.revenueGroup(it)) },
                enabled = choosable,
                modifier = Modifier.testTag("$tag-group-${it.value}"),
            )
        }
    }
    if (state.editing) Text(FinanceText.KIND_READ_ONLY, modifier = Modifier.testTag("$tag-kind-read-only"))
}

/** A taxa de serviço: a marca só em cobrança (`CHARGE`) e a taxa própria só com a marca. */
@Composable
private fun ServiceChargeFields(
    state: TransactionCodesState,
    tag: String,
    enabled: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = state.serviceChargeApplies && state.canChooseServiceCharge,
            onCheckedChange = { state.serviceChargeApplies = it },
            enabled = enabled && state.canChooseServiceCharge,
            modifier = Modifier.testTag("$tag-serviceChargeApplies"),
        )
        Text(FinanceText.SERVICE_CHARGE_APPLIES)
    }
    if (!state.canChooseServiceCharge) {
        Text(FinanceText.SERVICE_CHARGE_ONLY_CHARGE, modifier = Modifier.testTag("$tag-service-only-charge"))
    }
    if (state.serviceChargeApplies && state.canChooseServiceCharge) {
        RegistryField(
            tag,
            "serviceChargeRate",
            FinanceText.SERVICE_CHARGE_RATE,
            state.serviceChargeRate,
            state.fieldErrors["serviceChargeRate"],
            enabled,
        ) { state.serviceChargeRate = it }
    }
}

/** "Cobrança · Alimentos e bebidas · com taxa de serviço (10%)"; o que o código tem de relevante para o lançamento. */
private fun codeSummary(code: TransactionCodeResponse): String {
    val parts = mutableListOf(FinanceText.kind(code.kind), FinanceText.revenueGroup(code.revenueGroup))
    if (code.serviceChargeApplies) {
        val rate = PolicyNumbers.showPercent((code.serviceChargeRate as? Option.Some)?.value)
        parts +=
            if (rate.isEmpty()) FinanceText.SERVICE_CHARGE_SHORT else "${FinanceText.SERVICE_CHARGE_SHORT} ($rate%)"
    }
    return parts.joinToString(" · ")
}
