package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

private val PLAN_TEXTS =
    RegistryListTexts("plans", RateRegistryText.PLAN_NEW, RateRegistryText.PLANS_READ_ONLY)

/** A aba "Planos": a lista com código, categoria, regime e canais e o formulário do plano. */
@Composable
fun RatePlansScreen(state: RatePlansState) {
    RegistryListScreen(
        state = state,
        texts = PLAN_TEXTS,
        rowText = { it.name },
        rowDetail = { plan ->
            listOf(
                plan.code,
                RateRegistryText.categoryLabel(plan.category.value),
                RateRegistryText.mealPlanLabel(plan.mealPlan),
                plan.channels.joinToString(", ", transform = RateRegistryText::channelLabel),
            ).plus(listOfNotNull(state.ruleOf(plan))).joinToString(" · ")
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = PLAN_TEXTS.tag
            val enabled = !state.opening && !state.saving && state.canManage
            val errors = state.fieldErrors
            val editing = state.selected != null
            RegistryField(tag, "code", RoomRegistryText.CODE, state.code, errors["code"], enabled) { state.code = it }
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, errors["name"], enabled) { state.name = it }
            RegistryField(
                tag,
                "description",
                RateRegistryText.PLAN_DESCRIPTION,
                state.description,
                errors["description"],
                enabled,
            ) { state.description = it }
            PlanCategory(state, editing, enabled)
            PlanChoices(state, enabled)
            PlanPolicies(state, enabled)
            PlanPackages(state, enabled)
            PlanDerivation(state, editing)
            RegistryFormActions(state, tag)
        }
    }
    state.derivation?.let { RatePlanDerivationDialog(it, state::closeDerivation) }
}

@Composable
private fun PlanPackages(
    state: RatePlansState,
    enabled: Boolean,
) {
    val tag = PLAN_TEXTS.tag
    Text(RateRegistryText.PLAN_PACKAGES, style = MaterialTheme.typography.labelLarge)
    Warning(tag, "packages", state)
    FieldError(tag, "packageIds", state.fieldErrors["packageIds"])
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.packageChoices.forEach { item ->
            val id = item.id.toString()
            FilterChip(
                selected = id in state.selectedPackages,
                onClick = { state.togglePackage(id) },
                label = { Text(inactiveMarked(item.name, item.active)) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-package-$id"),
            )
        }
    }
}

@Composable
private fun PlanDerivation(
    state: RatePlansState,
    editing: Boolean,
) {
    val selected = state.selected
    if (!editing || selected == null || !state.canDerive) return
    Text(RateRegistryText.DERIVATION, style = MaterialTheme.typography.labelLarge)
    Text(
        state.ruleOf(selected.value) ?: RateRegistryText.NO_DERIVATION,
        modifier = Modifier.testTag("${PLAN_TEXTS.tag}-derivation-rule"),
    )
    OutlinedButton(
        onClick = state::openDerivation,
        enabled = !state.opening && !state.saving && !state.staleOffered,
        modifier = Modifier.testTag("${PLAN_TEXTS.tag}-derivation-open"),
    ) { Text(RateRegistryText.DERIVATION_DEFINE) }
}

@Composable
private fun PlanCategory(
    state: RatePlansState,
    editing: Boolean,
    enabled: Boolean,
) {
    val tag = PLAN_TEXTS.tag
    Text(RateRegistryText.PLAN_CATEGORY, style = MaterialTheme.typography.labelLarge)
    if (editing) {
        Text(RateRegistryText.categoryLabel(state.category), modifier = Modifier.testTag("$tag-category"))
        Text(RateRegistryText.PLAN_CATEGORY_FIXED, style = MaterialTheme.typography.bodySmall)
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PLAN_CATEGORIES.forEach { value ->
                FilterChip(
                    selected = state.category == value,
                    onClick = { state.category = value },
                    label = { Text(RateRegistryText.categoryLabel(value)) },
                    enabled = enabled,
                    modifier = Modifier.testTag("$tag-category-$value"),
                )
            }
        }
    }
}

@Composable
private fun PlanChoices(
    state: RatePlansState,
    enabled: Boolean,
) {
    val tag = PLAN_TEXTS.tag
    val errors = state.fieldErrors
    Text(RateRegistryText.PLAN_CHANNELS, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (PLAN_CHANNEL_VALUES + state.channels.filter { it !in PLAN_CHANNEL_VALUES }).forEach { value ->
            FilterChip(
                selected = value in state.channels,
                onClick = { state.toggleChannel(value) },
                label = { Text(RateRegistryText.channelLabel(value)) },
                enabled = enabled && !state.fieldsLocked,
                modifier = Modifier.testTag("$tag-channel-$value"),
            )
        }
    }
    FieldError(tag, "channels", errors["channels"])
    Text(RateRegistryText.PLAN_MEAL_PLAN, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (PLAN_MEAL_PLAN_VALUES + listOfNotNull(state.mealPlan.takeIf { it !in PLAN_MEAL_PLAN_VALUES })).forEach {
            FilterChip(
                selected = state.mealPlan == it,
                onClick = { state.chooseMealPlan(it) },
                label = { Text(RateRegistryText.mealPlanLabel(it)) },
                enabled = enabled && !state.fieldsLocked,
                modifier = Modifier.testTag("$tag-meal-$it"),
            )
        }
    }
    FieldError(tag, "mealPlan", errors["mealPlan"])
    Text(RateRegistryText.PLAN_ROOM_TYPES, style = MaterialTheme.typography.labelLarge)
    Warning(tag, "roomTypes", state)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.roomTypeChoices.forEach { type ->
            val id = type.id.toString()
            FilterChip(
                selected = id in state.selectedRoomTypes,
                onClick = { state.toggleRoomType(id) },
                label = { Text(inactiveMarked(type.name, type.active)) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-roomType-$id"),
            )
        }
    }
    FieldError(tag, "roomTypeIds", errors["roomTypeIds"])
}

@Composable
private fun PlanPolicies(
    state: RatePlansState,
    enabled: Boolean,
) {
    val tag = PLAN_TEXTS.tag
    val errors = state.fieldErrors
    Text(RateRegistryText.PLAN_CANCELLATION_POLICY, style = MaterialTheme.typography.labelLarge)
    Warning(tag, "cancellation", state)
    if (state.cancellationMissing) Text(RateRegistryText.NO_CANCELLATION_POLICY)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.cancellationChoices.forEach { policy ->
            val id = policy.id.toString()
            FilterChip(
                selected = state.cancellationPolicyId == id,
                onClick = { state.chooseCancellationPolicy(id) },
                label = { Text(inactiveMarked(policy.name, policy.active)) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-cancellation-$id"),
            )
        }
    }
    FieldError(tag, "cancellationPolicyId", errors["cancellationPolicyId"])
    Text(RateRegistryText.PLAN_GUARANTEE_POLICY, style = MaterialTheme.typography.labelLarge)
    Warning(tag, "guarantee", state)
    if (state.guaranteeMissing) Text(RateRegistryText.NO_GUARANTEE_POLICY)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.guaranteeChoices.forEach { policy ->
            val id = policy.id.toString()
            FilterChip(
                selected = state.guaranteePolicyId == id,
                onClick = { state.chooseGuaranteePolicy(id) },
                label = { Text(inactiveMarked(policy.name, policy.active)) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-guarantee-$id"),
            )
        }
    }
    FieldError(tag, "guaranteePolicyId", errors["guaranteePolicyId"])
}

private fun inactiveMarked(
    name: String,
    active: Boolean,
): String = if (active) name else "$name ${RateRegistryText.INACTIVE_MARK}"

@Composable
private fun FieldError(
    tag: String,
    field: String,
    message: String?,
) {
    if (message != null) {
        Text(
            message,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("$tag-error-$field"),
        )
    }
}

@Composable
private fun Warning(
    tag: String,
    key: String,
    state: RatePlansState,
) {
    state.choiceWarnings[key]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-warning-$key"))
    }
}
