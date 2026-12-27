package com.zeny.desktop.app.reception

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.design.feedback.ErrorState
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.feedback.StatusChip
import com.zeny.desktop.design.feedback.errorMessage
import com.zeny.desktop.design.theme.ZenyColors

private val DETAIL_WIDTH = 380.dp
private const val COMPACT_ERROR_MESSAGE_LINES = 3

/** Os botões do detalhe; cada um só aparece se a ação existe. */
data class DetailActions(
    val onCheckIn: (() -> Unit)? = null,
    val onMove: (() -> Unit)? = null,
    val onUndo: (() -> Unit)? = null,
    val onCard: (() -> Unit)? = null,
    val onChange: (() -> Unit)? = null,
    val onConfirmReservation: (() -> Unit)? = null,
    val onConfirmationPdf: (() -> Unit)? = null,
    val onCancel: (() -> Unit)? = null,
    val onReactivate: (() -> Unit)? = null,
    val onFolio: (() -> Unit)? = null,
    val onCheckOut: (() -> Unit)? = null,
)

/** A falha de uma releitura com o conteúdo antigo à vista: o conteúdo fica, e a falha aparece por cima dele. */
@Composable
internal fun ErrorBand(
    error: ApiError,
    onRetry: () -> Unit,
    tag: String,
    compactMessage: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, ZenyColors.Danger, MaterialTheme.shapes.small)
            .padding(8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            errorMessage(error),
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.error,
            maxLines = if (compactMessage) COMPACT_ERROR_MESSAGE_LINES else Int.MAX_VALUE,
            overflow = if (compactMessage) TextOverflow.Ellipsis else TextOverflow.Clip,
        )
        Button(onClick = onRetry) { Text("Tentar de novo") }
    }
}

/**
 * O painel de detalhe de uma reserva aberta no [detail]: o desenho é o mesmo na Recepção e na busca. As [actions] são
 * os botões que o dono da tela oferece e [traces] é a seção de recados, se houver. Na apresentação compacta,
 * [focusCloseOnOpen] permite iniciar a navegação pelo botão fixo de fechar.
 */
@Composable
internal fun ReservationDetailPanel(
    detail: ReservationDetailState,
    actions: DetailActions = DetailActions(),
    traces: (@Composable () -> Unit)? = null,
    canManageCards: Boolean = false,
    modifier: Modifier = Modifier.width(DETAIL_WIDTH),
    focusCloseOnOpen: Boolean = false,
) {
    val error = detail.error
    val view = detail.view
    val openId = detail.openId
    val closeFocus = remember { FocusRequester() }
    val scroll = key(detail, openId) { rememberScrollState() }

    LaunchedEffect(detail, openId, focusCloseOnOpen) {
        if (focusCloseOnOpen && openId != null) closeFocus.requestFocus()
    }

    Column(
        modifier
            .fillMaxHeight()
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .padding(12.dp)
            .testTag("reservation-detail"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.Top,
        ) {
            if (view != null) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(view.code, style = MaterialTheme.typography.titleLarge)
                    StatusChip(view.status)
                }
            }
            OutlinedButton(onClick = detail::close, modifier = Modifier.focusRequester(closeFocus)) { Text("Fechar") }
        }
        detail.removal?.let { CardTokenRemovalDialog(it, detail::cancelRemoval) }
        if (view != null && error != null) ErrorBand(error, detail::reload, "detail-error", compactMessage = true)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DetailActionButtons(actions)
            when {
                view != null -> DetailBody(view, detail, canManageCards) { traces?.invoke() }
                error != null -> ErrorState(error, onRetry = detail::reload)
                else -> LoadingState()
            }
        }
    }
}

/** Os botões das [actions] que o dono da tela oferece, na ordem do painel. */
@Composable
private fun DetailActionButtons(actions: DetailActions) =
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (actions.onCheckIn != null) {
            Button(onClick = actions.onCheckIn, modifier = Modifier.testTag("open-check-in")) { Text("Fazer check-in") }
        }
        if (actions.onCheckOut != null) {
            Button(onClick = actions.onCheckOut, modifier = Modifier.testTag("check-out")) { Text("Check-out") }
        }
        if (actions.onMove != null) {
            Button(onClick = actions.onMove, modifier = Modifier.testTag("open-room-move")) { Text("Trocar UH") }
        }
        if (actions.onUndo != null) {
            OutlinedButton(onClick = actions.onUndo, modifier = Modifier.testTag("open-undo-check-in")) {
                Text("Desfazer check-in")
            }
        }
        if (actions.onCard != null) {
            OutlinedButton(onClick = actions.onCard, modifier = Modifier.testTag("open-registration-card")) {
                Text("Ficha de registro")
            }
        }
        if (actions.onChange != null) {
            Button(onClick = actions.onChange, modifier = Modifier.testTag("open-reservation-change")) {
                Text("Alterar")
            }
        }
        if (actions.onConfirmReservation != null) {
            Button(onClick = actions.onConfirmReservation, modifier = Modifier.testTag("open-reservation-confirm")) {
                Text("Confirmar reserva")
            }
        }
        if (actions.onConfirmationPdf != null) {
            OutlinedButton(
                onClick = actions.onConfirmationPdf,
                modifier = Modifier.testTag("open-reservation-confirmation"),
            ) { Text("Confirmação (PDF)") }
        }
        if (actions.onCancel != null) {
            OutlinedButton(onClick = actions.onCancel, modifier = Modifier.testTag("open-reservation-cancel")) {
                Text("Cancelar reserva")
            }
        }
        if (actions.onReactivate != null) {
            Button(onClick = actions.onReactivate, modifier = Modifier.testTag("open-reservation-reactivate")) {
                Text("Reativar")
            }
        }
        if (actions.onFolio != null) {
            OutlinedButton(onClick = actions.onFolio, modifier = Modifier.testTag("open-folio")) { Text("Conta") }
        }
    }

@Composable
private fun DetailBody(
    view: ReservationDetailView,
    detail: ReservationDetailState,
    canManageCards: Boolean,
    traces: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Field("Titular", view.holder)
        view.document?.let { Field("Documento", it) }
        Field("Período", view.period)
        Field(ArrivalTimeText.LABEL, view.arrivalTime)
        Field("Tipo", view.roomType)
        Field("UH", view.room)
        Field("Hóspedes", view.guests)
        Field("Plano", view.plan)
        Field("Total", view.total)
        view.alerts.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
        if (view.stayGuests.isNotEmpty() || view.stayGuestsError != null) {
            Section("Hóspedes da estadia", view.stayGuestsError, detail::reload) {
                view.stayGuests.forEach {
                    val primary = if (it.primary) " (principal)" else ""
                    Text(listOfNotNull(it.name, it.document).joinToString(" · ") + primary)
                }
            }
        }
        Section("Alocações", view.assignmentsError, detail::reload) {
            view.assignments.forEach {
                val moved = if (it.doNotMove) " · Não mover" else ""
                Text("${it.room} · ${it.period} · ${it.reason} · ${it.state}$moved")
            }
        }
        Section("Histórico", view.historyError, detail::reload) {
            view.history.forEach {
                Text("${it.at} · ${it.title}", style = MaterialTheme.typography.labelLarge)
                if (it.detail.isNotBlank()) Text(it.detail)
            }
        }
        CardTokensSection(view, detail.cardTokenFailure, canManageCards, detail::askRemoval, detail::reload)
        traces()
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

@Composable
private fun Section(
    title: String,
    error: ApiError?,
    onRetry: () -> Unit,
    content: @Composable () -> Unit,
) {
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
    if (error != null) {
        Text(errorMessage(error), color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = onRetry) { Text("Tentar de novo") }
    } else {
        content()
    }
}
