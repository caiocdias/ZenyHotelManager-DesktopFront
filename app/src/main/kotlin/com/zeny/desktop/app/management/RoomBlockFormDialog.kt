package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.guests.GuestCompanyPicker
import com.zeny.desktop.app.reception.GuestPickerPanel
import com.zeny.desktop.app.reception.GuestPickerState

private const val TAG = "block-form"
private const val GUESTS_READ = "guests.profiles.read"
private const val GUESTS_MANAGE = "guests.profiles.manage"
private const val COMPANIES_READ = "guests.companies.read"
private val BODY_MAX = 520.dp

private enum class HolderKind { GUEST, COMPANY }

/**
 * O diálogo do bloqueio: novo ou alteração. O titular vem das buscas que já existem (a de hóspede da recepção e a de
 * empresa dos hóspedes); a tarifa é digitada em reais. Recusas aparecem no campo ou no aviso, com o diálogo aberto.
 */
@Composable
fun RoomBlockFormDialog(
    state: RoomBlockFormState,
    pickers: HolderPickers,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.busy) onClose() },
        title = { Text(if (state.isEdit) GroupsText.FORM_EDIT_TITLE else GroupsText.FORM_NEW_TITLE) },
        text = {
            Column(
                Modifier.heightIn(max = BODY_MAX).verticalScroll(rememberScrollState()).testTag("$TAG-body"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Fields(state)
                if (!state.isEdit) Holder(state, pickers)
                Lines(state)
                state.notice?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-notice"))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = state::submit,
                enabled = !state.busy && !state.closeOnly,
                modifier = Modifier.testTag("$TAG-save"),
            ) {
                Text(GroupsText.SAVE)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onClose, enabled = !state.busy, modifier = Modifier.testTag("$TAG-cancel")) {
                Text(GroupsText.CANCEL)
            }
        },
    )
}

@Composable
private fun Fields(state: RoomBlockFormState) {
    val enabled = state.editable
    RegistryField(TAG, "name", GroupsText.BLOCK_NAME, state.name, state.errors["name"], enabled) { state.name = it }
    if (state.isEdit) Text(GroupsText.FORM_EDIT_HINT)
    if (!state.isEdit) {
        Text(GroupsText.RATE_PLAN, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            state.plans.forEach { plan ->
                FilterChip(
                    selected = state.planId == plan.id.toString(),
                    onClick = { state.choosePlan(plan.id.toString()) },
                    label = { Text(plan.name) },
                    enabled = enabled,
                    modifier = Modifier.testTag("$TAG-plan-${plan.id}"),
                )
            }
        }
        state.errors["ratePlanId"]?.let { ErrorText(it, "$TAG-error-ratePlanId") }
    }
    RegistryField(TAG, "cutoff", GroupsText.CUTOFF, state.cutoffText, state.errors["cutoffDate"], enabled) {
        state.cutoffText = it
    }
}

@Composable
private fun Holder(
    state: RoomBlockFormState,
    pickers: HolderPickers,
) {
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf<HolderKind?>(null) }
    val guestSource = remember(pickers) { pickers.source.holderGuestSource() }
    val companySource =
        remember(pickers) { pickers.source.holderCompanySource()?.takeIf { COMPANIES_READ in pickers.permissions } }
    val guestPicker =
        remember(state, guestSource) {
            guestSource?.let {
                GuestPickerState(
                    it,
                    scope,
                    canSearch = GUESTS_READ in pickers.permissions,
                    canCreate = GUESTS_MANAGE in pickers.permissions,
                    isLocked = { !state.editable },
                ) { pick -> state.chooseGuest(pick.id, pick.summary.name) }
            }
        }
    val companyPicker = remember(state, companySource) { companySource?.let { GuestCompanyPicker(it, scope) } }
    Text(GroupsText.HOLDER, style = MaterialTheme.typography.labelLarge)
    Text(state.holderLabel ?: GroupsText.HOLDER_REQUIRED, modifier = Modifier.testTag("$TAG-holder"))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (guestPicker != null) {
            OutlinedButton(onClick = { kind = HolderKind.GUEST }, modifier = Modifier.testTag("$TAG-holder-guest")) {
                Text(GroupsText.HOLDER_PICK_GUEST)
            }
        }
        if (companyPicker != null) {
            OutlinedButton(
                onClick = {
                    kind = HolderKind.COMPANY
                    companyPicker.search()
                },
                modifier = Modifier.testTag("$TAG-holder-company"),
            ) { Text(GroupsText.HOLDER_PICK_COMPANY) }
        }
    }
    state.errors["holder"]?.let { ErrorText(it, "$TAG-error-holder") }
    if (state.editable) {
        when {
            kind == HolderKind.GUEST && guestPicker != null -> GuestPickerPanel(guestPicker)
            kind == HolderKind.COMPANY && companyPicker != null -> CompanyChoices(state, companyPicker)
        }
    }
}

@Composable
private fun CompanyChoices(
    state: RoomBlockFormState,
    picker: GuestCompanyPicker,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = picker.query,
            onValueChange = { picker.query = it },
            label = { Text(GroupsText.COMPANY_SEARCH_LABEL) },
            singleLine = true,
            modifier = Modifier.testTag("$TAG-company-query"),
        )
        OutlinedButton(onClick = picker::search, modifier = Modifier.testTag("$TAG-company-search")) {
            Text(GroupsText.COMPANY_SEARCH)
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        picker.rows.forEachIndexed { index, company ->
            FilterChip(
                selected = state.holderCompanyId == company.id,
                onClick = { state.chooseCompany(company.id, company.name) },
                label = { Text(company.name) },
                modifier = Modifier.testTag("$TAG-company-$index"),
            )
        }
    }
    if (picker.loaded && picker.rows.isEmpty()) Text(GroupsText.COMPANY_NONE)
    picker.error?.let { ErrorText(it, "$TAG-company-error") }
    if (picker.hasMore) {
        OutlinedButton(onClick = picker::loadMore, enabled = !picker.loading) { Text(GroupsText.LOAD_MORE) }
    }
}

@Composable
private fun Lines(state: RoomBlockFormState) {
    val enabled = state.editable
    Text(GroupsText.UNITS, style = MaterialTheme.typography.labelLarge)
    state.errors["lines"]?.let { ErrorText(it, "$TAG-error-lines") }
    state.lines.forEachIndexed { index, line ->
        val key = "line.$index"
        Column(Modifier.fillMaxWidth().testTag("$TAG-line-$index"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.offeredTypes.forEach { type ->
                    FilterChip(
                        selected = line.typeId == type.id.toString(),
                        onClick = { line.typeId = type.id.toString() },
                        label = { Text(type.name) },
                        enabled = enabled,
                        modifier = Modifier.testTag("$TAG-$index-type-${type.id}"),
                    )
                }
            }
            state.errors["$key.roomTypeId"]?.let { ErrorText(it, "$TAG-$index-error-roomTypeId") }
            val tag = "$TAG-$index"
            RegistryField(tag, "from", GroupsText.FROM, line.fromText, state.errors["$key.from"], enabled) {
                line.fromText = it
            }
            RegistryField(tag, "to", GroupsText.TO, line.toText, state.errors["$key.to"], enabled) { line.toText = it }
            RegistryField(
                tag,
                "quantity",
                GroupsText.QUANTITY,
                line.quantityText,
                state.errors["$key.quantity"],
                enabled,
            ) {
                line.quantityText = it
            }
            RegistryField(tag, "rate", GroupsText.RATE, line.rateText, state.errors["$key.rate"], enabled) {
                line.rateText = it
            }
            OutlinedButton(
                onClick = { state.removeLine(index) },
                enabled = enabled,
                modifier = Modifier.testTag("$TAG-$index-remove"),
            ) { Text(GroupsText.REMOVE_LINE) }
        }
    }
    OutlinedButton(onClick = state::addLine, enabled = enabled, modifier = Modifier.testTag("$TAG-add-line")) {
        Text(GroupsText.ADD_LINE)
    }
}

@Composable
private fun ErrorText(
    text: String,
    tag: String,
) {
    Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(tag))
}
