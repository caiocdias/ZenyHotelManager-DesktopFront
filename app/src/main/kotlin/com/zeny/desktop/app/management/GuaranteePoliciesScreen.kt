package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.GuaranteeType
import com.zeny.desktop.sdk.model.GuaranteePolicyResponse
import de.quati.kotlin.util.Option

private val GUARANTEE_TEXTS =
    RegistryListTexts("guarantee", RateRegistryText.GUARANTEE_NEW, RateRegistryText.GUARANTEE_READ_ONLY)

/** A aba "Garantia": a lista com o tipo e o formulário da política. */
@Composable
fun GuaranteePoliciesScreen(state: GuaranteePoliciesState) {
    RegistryListScreen(
        state = state,
        texts = GUARANTEE_TEXTS,
        rowText = { it.name },
        rowDetail = ::guaranteeSummary,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = GUARANTEE_TEXTS.tag
            val enabled = !state.opening && !state.saving
            val errors = state.fieldErrors
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, errors["name"], enabled) { state.name = it }
            Text(RateRegistryText.GUARANTEE_TYPE)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (
                    GuaranteeType.entries.map { it.value } +
                        listOfNotNull(state.type.takeIf { state.unknownTypeLabel != null })
                ).forEach { value ->
                    FilterChip(
                        selected = state.type == value,
                        onClick = { GuaranteeType.fromSerialOrNull(value)?.let(state::chooseType) },
                        label = { Text(RateRegistryText.guaranteeLabel(value)) },
                        enabled = enabled && state.unknownTypeLabel == null,
                        modifier = Modifier.testTag("$tag-type-$value"),
                    )
                }
            }
            errors["type"]?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error-type"))
            }
            if (state.type == GuaranteeType.DEPOSIT.value) {
                RegistryField(
                    tag,
                    "depositPercent",
                    RateRegistryText.DEPOSIT_PERCENT,
                    state.depositPercent,
                    errors["depositPercent"],
                    enabled,
                ) { state.depositPercent = it }
                RegistryField(
                    tag,
                    "dueDaysBefore",
                    RateRegistryText.DUE_DAYS_BEFORE,
                    state.dueDaysBefore,
                    errors["dueDaysBefore"],
                    enabled,
                ) { state.dueDaysBefore = it }
            }
            RegistryFormActions(state, tag)
        }
    }
}

/** O tipo da política em pt-BR; no depósito, o percentual e o prazo ("Depósito: 30% até 7 dias antes"). */
private fun guaranteeSummary(policy: GuaranteePolicyResponse): String {
    val label = RateRegistryText.guaranteeLabel(policy.type)
    if (policy.type != GuaranteeType.DEPOSIT.value) return label
    val percent = PolicyNumbers.showPercent((policy.depositPercent as? Option.Some)?.value)
    val days = (policy.dueDaysBefore as? Option.Some)?.value
    return if (percent.isEmpty() || days == null) label else "$label: $percent% até $days dias antes"
}
