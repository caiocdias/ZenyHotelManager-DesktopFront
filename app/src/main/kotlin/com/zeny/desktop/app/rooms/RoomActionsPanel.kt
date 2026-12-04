package com.zeny.desktop.app.rooms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.FoundOccupancy
import com.zeny.desktop.core.facade.HousekeepingTransition
import com.zeny.desktop.sdk.model.RoomStatusResponse

/**
 * O estado das ações da UH aberta no painel, ou nulo sem a porta: nasce com a chave da porta, do [sessionId], das
 * [permissions] e da UH, fecha ao trocar de UH ou ao sair (o que cancela a leitura e a escrita em voo da anterior) e
 * recebe a versão do mapa a cada mudança dela.
 */
@Composable
internal fun rememberRoomActions(
    detail: RoomDetail,
    source: RoomsSource?,
    sessionId: String?,
    permissions: Set<String>,
): RoomActionsState? {
    val roomId = detail.status.roomId.toString()
    val scope = rememberCoroutineScope()
    val actions =
        remember(source, sessionId, permissions, roomId) {
            source?.let { RoomActionsState(it, scope, roomId, permissions) }
        }
    DisposableEffect(actions) { onDispose { actions?.close() } }
    LaunchedEffect(actions, detail.status) { actions?.onStatus(detail.status) }
    return actions
}

@Composable
internal fun HousekeepingLine(status: RoomStatusResponse) {
    Text("Governança: ${housekeepingStatus(status).label}")
}

@Composable
internal fun ServiceFlagLine(status: RoomStatusResponse) {
    Text("Sinalização: ${serviceFlagLabel(status.serviceFlag)}")
}

/**
 * As seções "Situação", "Ocupação encontrada" (só com `rooms.status.observe`) e "Sinalização" do painel, com as
 * ações que o [actions] oferece para a [status] mostrada, e o resultado da última ação. Com o [form] oferecido, a ação
 * "Bloquear UH" abre o formulário do bloqueio nesta UH.
 */
@Composable
internal fun RoomActionSections(
    actions: RoomActionsState,
    status: RoomStatusResponse,
    form: OutOfOrderFormState? = null,
) {
    SectionTitle("Situação")
    HousekeepingLine(status)
    HousekeepingActions(actions)
    if (actions.canObserve) ObservationForm(actions)
    SectionTitle("Sinalização")
    ServiceFlagLine(status)
    FlagActions(actions, status)
    if (form?.offered == true) {
        OutlinedButton(
            onClick = { form.openFor(status.roomId.toString()) },
            modifier = Modifier.testTag("room-block"),
        ) { Text("Bloquear UH") }
    }
    actions.message?.let { Text(it, Modifier.testTag("room-action-message")) }
    if (actions.retryOffered) {
        OutlinedButton(onClick = actions::retry, modifier = Modifier.testTag("room-actions-retry")) {
            Text("Tentar de novo")
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall)
}

/** As transições da situação mostrada; "Marcar limpa" leva a opção de deixar a inspeção pendente. */
@Composable
private fun HousekeepingActions(actions: RoomActionsState) {
    val transitions = actions.transitions
    if (HousekeepingTransition.MARK_CLEAN in transitions) {
        Row(
            Modifier
                .testTag("room-requires-inspection")
                .toggleable(actions.requiresInspection, actions.enabled, Role.Checkbox) {
                    actions.requiresInspection = it
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(actions.requiresInspection, onCheckedChange = null, enabled = actions.enabled)
            Text("Deixar a inspeção pendente")
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        transitions.forEach { transition ->
            OutlinedButton(
                onClick = { actions.change(transition) },
                enabled = actions.enabled,
                modifier = Modifier.testTag("room-action-${transition.name}"),
            ) { Text(transitionLabel(transition)) }
        }
        if (actions.inspectionOffered) {
            OutlinedButton(
                onClick = actions::inspect,
                enabled = actions.enabled,
                modifier = Modifier.testTag("room-inspect"),
            ) { Text("Inspecionar UH") }
        }
    }
}

/** A ocupação que a governança encontrou: "Vaga" ou "Ocupada" e, ocupada, o número de pessoas (opcional). */
@Composable
private fun ObservationForm(actions: RoomActionsState) {
    SectionTitle("Ocupação encontrada")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FoundOccupancy.entries.forEach { occupancy ->
            FilterChip(
                selected = actions.occupancy == occupancy,
                onClick = { actions.occupancy = occupancy },
                label = { Text(foundOccupancyLabel(occupancy)) },
                enabled = actions.enabled,
                modifier = Modifier.testTag("room-observation-${occupancy.name.lowercase()}"),
            )
        }
    }
    if (actions.occupancy == FoundOccupancy.OCCUPIED) {
        OutlinedTextField(
            value = actions.guestCount,
            onValueChange = { actions.guestCount = it },
            label = { Text("Pessoas") },
            singleLine = true,
            isError = actions.guestCountError != null,
            modifier = Modifier.fillMaxWidth().testTag("room-observation-count"),
        )
        actions.guestCountError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error-guestCount"))
        }
    }
    Button(
        onClick = actions::record,
        enabled = actions.enabled && actions.occupancy != null,
        modifier = Modifier.testTag("room-observation-submit"),
    ) { Text("Registrar") }
}

/** A sinalização, só com a UH ocupada; a vigente fica marcada. */
@Composable
private fun FlagActions(
    actions: RoomActionsState,
    status: RoomStatusResponse,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.flags.forEach { flag ->
            FilterChip(
                selected = status.serviceFlag.name == flag.name,
                onClick = { actions.setFlag(flag) },
                label = { Text(serviceFlagLabel(flag)) },
                enabled = actions.enabled,
                modifier = Modifier.testTag("room-flag-${flag.name}"),
            )
        }
    }
}
