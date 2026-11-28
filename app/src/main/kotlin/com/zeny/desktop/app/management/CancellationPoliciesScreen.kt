package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.CancellationPenaltyType
import com.zeny.desktop.sdk.model.CancellationPolicyResponse
import de.quati.kotlin.util.Option

private val CANCELLATION_TEXTS =
    RegistryListTexts("cancellation", RateRegistryText.CANCELLATION_NEW, RateRegistryText.CANCELLATION_READ_ONLY)

/** A aba "Cancelamento": a lista com o prazo e a multa e o formulário da política. */
@Composable
fun CancellationPoliciesScreen(state: CancellationPoliciesState) {
    RegistryListScreen(
        state = state,
        texts = CANCELLATION_TEXTS,
        rowText = { it.name },
        rowDetail = ::penaltySummary,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = CANCELLATION_TEXTS.tag
            val enabled = !state.opening && !state.saving
            val errors = state.fieldErrors
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, errors["name"], enabled) { state.name = it }
            RegistryField(
                tag,
                "deadlineHours",
                RateRegistryText.DEADLINE_HOURS,
                state.deadlineHours,
                errors["deadlineHours"],
                enabled,
            ) { state.deadlineHours = it }
            Text(RateRegistryText.PENALTY_TYPE)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CancellationPenaltyType.entries.forEach {
                    FilterChip(
                        selected = state.penaltyType == it,
                        onClick = { state.choosePenaltyType(it) },
                        label = { Text(RateRegistryText.penaltyLabel(it.value)) },
                        enabled = enabled,
                        modifier = Modifier.testTag("$tag-penalty-${it.value}"),
                    )
                }
            }
            PenaltyValueField(state, tag, enabled)
            RegistryFormActions(state, tag)
        }
    }
}

/** O campo do valor do tipo de multa escolhido; os outros tipos não têm campo na tela. */
@Composable
private fun PenaltyValueField(
    state: CancellationPoliciesState,
    tag: String,
    enabled: Boolean,
) {
    val errors = state.fieldErrors
    when (state.penaltyType) {
        CancellationPenaltyType.PERCENT_OF_STAY -> {
            RegistryField(
                tag,
                "penaltyPercent",
                RateRegistryText.PENALTY_PERCENT,
                state.penaltyPercent,
                errors["penaltyPercent"],
                enabled,
            ) { state.penaltyPercent = it }
        }

        CancellationPenaltyType.NIGHTS -> {
            RegistryField(
                tag,
                "penaltyNights",
                RateRegistryText.PENALTY_NIGHTS,
                state.penaltyNights,
                errors["penaltyNights"],
                enabled,
            ) { state.penaltyNights = it }
        }

        CancellationPenaltyType.FIXED_AMOUNT -> {
            RegistryField(
                tag,
                "penaltyAmount",
                RateRegistryText.PENALTY_AMOUNT,
                state.penaltyAmount,
                errors["penaltyAmount"],
                enabled,
            ) { state.penaltyAmount = it }
        }
    }
}

/** O prazo e a multa da política em pt-BR ("Prazo: 48 h · Multa: Diárias: 2"). */
private fun penaltySummary(policy: CancellationPolicyResponse): String {
    val value =
        when (policy.penaltyType) {
            CancellationPolicyResponse.PenaltyType.PERCENT_OF_STAY -> {
                "${PolicyNumbers.showPercent(policy.penaltyPercent.valueOrNull())}%"
            }

            CancellationPolicyResponse.PenaltyType.NIGHTS -> {
                policy.penaltyNights
                    .valueOrNull()
                    ?.toString()
                    .orEmpty()
            }

            CancellationPolicyResponse.PenaltyType.FIXED_AMOUNT -> {
                "R$ ${PolicyNumbers.showAmount(policy.penaltyAmount.valueOrNull())}"
            }
        }
    return "Prazo: ${policy.deadlineHours} h · Multa: ${RateRegistryText.penaltyLabel(
        policy.penaltyType.value,
    )}: $value"
}

private fun <T> Option<T?>.valueOrNull(): T? = (this as? Option.Some)?.value
