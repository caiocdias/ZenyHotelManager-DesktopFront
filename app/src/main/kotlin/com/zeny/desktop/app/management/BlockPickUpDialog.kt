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
import com.zeny.desktop.app.reception.GuestPickerPanel
import com.zeny.desktop.app.reception.GuestPickerState
import com.zeny.desktop.app.reservations.BookingText

private const val TAG = "pick-up"
private const val GUESTS_READ = "guests.profiles.read"
private const val GUESTS_MANAGE = "guests.profiles.manage"
private const val HOLDER_TARGET = -1
private val BODY_MAX = 520.dp

/**
 * O diálogo do pick-up (uma reserva) ou da rooming list (de 1 a 30): a origem, o titular da reserva agrupadora, e por
 * reserva o tipo de UH do bloqueio, as datas, a ocupação, os pedidos e o hóspede opcional (a mesma busca do titular do
 * bloqueio). Recusas aparecem no campo ou no aviso, com o diálogo aberto; depois do `201` mostra o código da reserva.
 */
@Composable
fun BlockPickUpDialog(
    state: BlockPickUpState,
    pickers: HolderPickers,
    onClose: () -> Unit,
) {
    val code = state.bookingCode
    AlertDialog(
        onDismissRequest = { if (!state.busy) onClose() },
        title = { Text(if (state.isList) GroupsText.ROOMING_TITLE else GroupsText.PICK_UP_TITLE) },
        text = {
            Column(
                Modifier.heightIn(max = BODY_MAX).verticalScroll(rememberScrollState()).testTag("$TAG-body"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (code != null) {
                    Text(GroupsText.bookingCreated(code), modifier = Modifier.testTag("$TAG-code"))
                } else {
                    Form(state, pickers)
                }
                state.notice?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$TAG-notice"))
                }
            }
        },
        confirmButton = {
            if (code == null) {
                Button(
                    onClick = state::submit,
                    enabled = !state.busy && !state.closeOnly,
                    modifier = Modifier.testTag("$TAG-save"),
                ) {
                    Text(if (state.isList) GroupsText.CREATE_LIST else GroupsText.CONVERT)
                }
            } else {
                Button(onClick = onClose, modifier = Modifier.testTag("$TAG-close")) { Text(GroupsText.CLOSE) }
            }
        },
        dismissButton = {
            if (code == null) {
                OutlinedButton(onClick = onClose, enabled = !state.busy, modifier = Modifier.testTag("$TAG-cancel")) {
                    Text(GroupsText.CANCEL)
                }
            }
        },
    )
}

@Composable
private fun Form(
    state: BlockPickUpState,
    pickers: HolderPickers,
) {
    val scope = rememberCoroutineScope()
    var target by remember(state) { mutableStateOf<Int?>(null) }
    val guestSource = remember(pickers) { pickers.source.holderGuestSource() }
    val picker =
        remember(state, guestSource) {
            guestSource?.let {
                GuestPickerState(
                    it,
                    scope,
                    canSearch = GUESTS_READ in pickers.permissions,
                    canCreate = GUESTS_MANAGE in pickers.permissions,
                    isLocked = { !state.editable },
                ) { pick ->
                    val chosen = target
                    if (chosen == HOLDER_TARGET) {
                        state.chooseHolder(pick.id, pick.summary.name)
                    } else if (chosen != null) {
                        state.chooseGuest(chosen, pick.id, pick.summary.name)
                    }
                    target = null
                }
            }
        }
    Text(GroupsText.ORIGIN, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BookingText.ORIGINS.forEach {
            FilterChip(
                selected = state.origin == it,
                onClick = { state.chooseOrigin(it) },
                label = { Text(BookingText.origin(it)) },
                enabled = state.editable,
                modifier = Modifier.testTag("$TAG-origin-$it"),
            )
        }
    }
    HolderSection(state, picker != null) { target = HOLDER_TARGET }
    state.rows.forEachIndexed { index, row ->
        RowFields(state, index, row, GuestPicking(picker != null, target != null)) { target = index }
    }
    if (state.isList) {
        OutlinedButton(
            onClick = state::addRow,
            enabled = state.editable,
            modifier = Modifier.testTag("$TAG-add-row"),
        ) { Text(GroupsText.ADD_ROW) }
    }
    if (picker != null && target != null && state.editable) GuestPickerPanel(picker)
}

@Composable
private fun HolderSection(
    state: BlockPickUpState,
    canPick: Boolean,
    onPick: () -> Unit,
) {
    Text(GroupsText.PICK_UP_HOLDER, style = MaterialTheme.typography.labelLarge)
    val hint = if (state.holderRequired) GroupsText.HOLDER_REQUIRED_FOR_COMPANY else GroupsText.PICK_UP_HOLDER_HINT
    Text(state.holderLabel ?: hint, modifier = Modifier.testTag("$TAG-holder"))
    state.errors["holder"]?.let { ErrorText(it, "$TAG-error-holder") }
    if (canPick) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                onClick = onPick,
                enabled = state.editable,
                modifier = Modifier.testTag("$TAG-holder-choose"),
            ) { Text(GroupsText.PICK_UP_CHOOSE_HOLDER) }
            if (state.holderGuestId != null) {
                OutlinedButton(onClick = state::clearHolder, enabled = state.editable) { Text(GroupsText.HOLDER_CLEAR) }
            }
        }
    }
}

/** Se há busca de hóspede ([available]) e se está aberta ([open]); aberta, remover reserva desloca o índice. */
private class GuestPicking(
    val available: Boolean,
    val open: Boolean,
)

@Composable
private fun RowFields(
    state: BlockPickUpState,
    index: Int,
    row: PickUpRow,
    picking: GuestPicking,
    onPickGuest: () -> Unit,
) {
    val enabled = state.editable
    val key = "row.$index"
    val tag = "$TAG-$index"
    Column(Modifier.fillMaxWidth().testTag("$TAG-row-$index"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${GroupsText.RESERVATION} ${index + 1}", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            state.roomTypes.forEach { type ->
                FilterChip(
                    selected = row.typeId == type.id.toString(),
                    onClick = { row.typeId = type.id.toString() },
                    label = { Text(type.name) },
                    enabled = enabled,
                    modifier = Modifier.testTag("$tag-type-${type.id}"),
                )
            }
        }
        state.errors["$key.roomTypeId"]?.let { ErrorText(it, "$tag-error-roomTypeId") }
        RegistryField(tag, "arrival", GroupsText.ARRIVAL, row.arrivalText, state.errors["$key.arrival"], enabled) {
            row.arrivalText = it
        }
        RegistryField(
            tag,
            "departure",
            GroupsText.DEPARTURE,
            row.departureText,
            state.errors["$key.departure"],
            enabled,
        ) { row.departureText = it }
        RegistryField(tag, "adults", GroupsText.ADULTS, row.adultsText, state.errors["$key.adults"], enabled) {
            row.adultsText = it
        }
        RegistryField(
            tag,
            "childAges",
            GroupsText.CHILD_AGES,
            row.childAgesText,
            state.errors["$key.childAges"],
            enabled,
        ) { row.childAgesText = it }
        RegistryField(
            tag,
            "specialRequests",
            GroupsText.SPECIAL_REQUESTS,
            row.specialRequests,
            state.errors["$key.specialRequests"],
            enabled,
        ) { row.specialRequests = it }
        if (picking.available) StayGuest(state, index, row, onPickGuest)
        if (state.isList && state.rows.size > 1) {
            OutlinedButton(
                onClick = { state.removeRow(index) },
                enabled = enabled && !picking.open,
                modifier = Modifier.testTag("$tag-remove"),
            ) { Text(GroupsText.REMOVE_ROW) }
        }
    }
}

@Composable
private fun StayGuest(
    state: BlockPickUpState,
    index: Int,
    row: PickUpRow,
    onPick: () -> Unit,
) {
    val tag = "$TAG-$index"
    Text(row.guestLabel ?: GroupsText.STAY_GUEST, modifier = Modifier.testTag("$tag-guest"))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(
            onClick = onPick,
            enabled = state.editable,
            modifier = Modifier.testTag("$tag-guest-choose"),
        ) { Text(GroupsText.STAY_GUEST_CHOOSE) }
        if (row.guestId != null) {
            OutlinedButton(onClick = { state.clearGuest(index) }, enabled = state.editable) {
                Text(GroupsText.STAY_GUEST_CLEAR)
            }
        }
    }
}

@Composable
private fun ErrorText(
    text: String,
    tag: String,
) {
    Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(tag))
}
