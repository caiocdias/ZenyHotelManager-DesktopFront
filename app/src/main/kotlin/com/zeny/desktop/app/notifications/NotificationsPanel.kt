package com.zeny.desktop.app.notifications

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.errorMessage

private val PANEL_WIDTH = 560.dp
private val PANEL_MAX_BODY = 520.dp
private val BELL_SIZE = 20.dp
private const val BELL_DESCRIPTION = "Notificações"
private val FILTERS = listOf(NotificationFilter.ALL to "Todas", NotificationFilter.UNREAD to "Não lidas")

/**
 * O sino do topo da casca, com o número de não lidas do servidor (zero esconde; acima de 99, "99+"), e o painel que
 * ele abre. [onPreferences] nulo esconde "Preferências". Título e corpo aparecem como vêm do servidor; nenhum id.
 */
@Composable
fun NotificationsBell(
    state: NotificationsState,
    onPreferences: (() -> Unit)? = null,
) {
    // O número fica fora do botão: é lido à parte da descrição do sino.
    BadgedBox(
        badge = { state.badge?.let { Badge { Text(it, Modifier.testTag("notifications-badge")) } } },
    ) {
        TextButton(
            onClick = state::openPanel,
            modifier = Modifier.testTag("notifications-bell").semantics { contentDescription = BELL_DESCRIPTION },
        ) { BellGlyph(MaterialTheme.colorScheme.onSurface) }
    }
    if (state.panelOpen) NotificationsPanel(state, onPreferences)
}

/** O painel: filtros, ações, a lista (da mais nova para a mais antiga) e o detalhe da escolhida. */
@Composable
fun NotificationsPanel(
    state: NotificationsState,
    onPreferences: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = state::closePanel,
        modifier = Modifier.widthIn(max = PANEL_WIDTH).testTag("notifications-panel"),
        title = { Text("Notificações") },
        text = {
            Column(
                Modifier.heightIn(max = PANEL_MAX_BODY).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { PanelBody(state, onPreferences) }
        },
        confirmButton = {
            OutlinedButton(onClick = state::closePanel, modifier = Modifier.testTag("notifications-close")) {
                Text("Fechar")
            }
        },
    )
}

@Composable
private fun PanelBody(
    state: NotificationsState,
    onPreferences: (() -> Unit)?,
) {
    state.message?.let {
        Text(it, Modifier.testTag("notifications-message"), color = MaterialTheme.colorScheme.error)
    }
    state.detail?.let { Detail(it, state::closeDetail) }
    Actions(state, onPreferences)
    val error = state.error
    if (error != null || state.disconnected) {
        Text(
            error?.let(::errorMessage) ?: NotificationText.DISCONNECTED,
            color = MaterialTheme.colorScheme.error,
        )
        Button(onClick = state::retry, modifier = Modifier.testTag("notifications-retry")) { Text("Tentar de novo") }
    }
    state.rows.forEachIndexed { index, row -> NotificationItem(state, row, index) }
    when {
        state.loading && state.rows.isEmpty() -> {
            CircularProgressIndicator()
        }

        state.rows.isEmpty() && error == null -> {
            Text(NotificationText.EMPTY, Modifier.testTag("notifications-empty"))
        }

        state.hasMore -> {
            OutlinedButton(onClick = state::loadMore, modifier = Modifier.testTag("notifications-more")) {
                Text("Carregar mais")
            }
        }
    }
}

@Composable
private fun Actions(
    state: NotificationsState,
    onPreferences: (() -> Unit)?,
) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        FILTERS.forEach { (filter, label) ->
            FilterChip(
                selected = state.filter == filter,
                onClick = { state.selectFilter(filter) },
                label = { Text(label) },
                modifier = Modifier.testTag("notifications-filter-${filter.name}"),
            )
        }
        Row(Modifier.weight(1f)) {}
        TextButton(
            onClick = state::readAll,
            enabled = !state.busy,
            modifier = Modifier.testTag("notifications-read-all"),
        ) { Text("Marcar todas como lidas") }
        if (onPreferences != null) {
            TextButton(onClick = onPreferences, modifier = Modifier.testTag("notifications-preferences")) {
                Text("Preferências")
            }
        }
    }
}

@Composable
private fun NotificationItem(
    state: NotificationsState,
    row: NotificationRow,
    index: Int,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .clickable { state.openDetail(row.id) }
            .padding(8.dp)
            .testTag("notification-row-$index"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (row.unread) {
                Text("Nova", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(row.typeLabel, style = MaterialTheme.typography.labelMedium)
            Text(row.time, style = MaterialTheme.typography.labelMedium)
        }
        Text(row.title, style = MaterialTheme.typography.bodyMedium)
        if (row.unread) {
            TextButton(
                onClick = { state.markRead(row.id) },
                enabled = row.id !in state.reading,
                modifier = Modifier.testTag("notification-read-$index"),
            ) { Text("Marcar como lida") }
        }
    }
}

@Composable
private fun Detail(
    row: NotificationRow,
    onClose: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)
            .padding(12.dp)
            .testTag("notification-detail"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("${row.typeLabel} · ${row.time}", style = MaterialTheme.typography.labelMedium)
        Text(row.title, style = MaterialTheme.typography.titleMedium)
        Text(row.body, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onClose, modifier = Modifier.testTag("notification-detail-close")) { Text("Fechar") }
    }
}

/** Um sino desenhado (o projeto não traz biblioteca de ícones): cúpula, aba e badalo. */
@Composable
private fun BellGlyph(color: Color) {
    Canvas(Modifier.size(BELL_SIZE)) {
        val w = size.width
        val h = size.height
        val dome =
            Path().apply {
                moveTo(w * 0.5f, h * 0.08f)
                cubicTo(w * 0.22f, h * 0.08f, w * 0.2f, h * 0.35f, w * 0.2f, h * 0.55f)
                lineTo(w * 0.1f, h * 0.75f)
                lineTo(w * 0.9f, h * 0.75f)
                lineTo(w * 0.8f, h * 0.55f)
                cubicTo(w * 0.8f, h * 0.35f, w * 0.78f, h * 0.08f, w * 0.5f, h * 0.08f)
                close()
            }
        drawPath(dome, color)
        val clapperTopLeft = Offset(w * 0.4f, h * 0.78f)
        val clapperSize = Size(w * 0.2f, h * 0.16f)
        drawOval(color, clapperTopLeft, clapperSize)
    }
}
