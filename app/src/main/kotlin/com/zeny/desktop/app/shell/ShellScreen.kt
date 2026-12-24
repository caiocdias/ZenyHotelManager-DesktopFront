package com.zeny.desktop.app.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.ErrorState
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.layout.AppScaffold
import com.zeny.desktop.design.layout.NavItem
import com.zeny.desktop.design.theme.ZenyColors

private const val NO_SCREENS_YET = "As telas do seu perfil chegam nas próximas versões."
private const val PICK_AN_AREA = "Selecione uma área no menu."
private val LOGO_HEIGHT = 32.dp
private val TOP_BAR_HORIZONTAL_PADDING = 16.dp
private val WIDE_TOP_BAR_MIN_WIDTH = 960.dp

/**
 * Casca do app: menu das áreas que o usuário vê (as sem tela com "(em breve)", só no modo de desenvolvimento da
 * casca) e topo com hotel, data operacional, turno de caixa (quando o conjunto opera o caixa), usuário, as
 * [notifications] (o sino, quando a conexão o oferece), "Minhas sessões" (quando há [onMySessions]; vale para
 * qualquer sessão ativa, sem permissão) e "Sair". "Sair" fica disponível também no erro.
 * [areaContent] desenha a área escolhida com as permissões que o `me` desta sessão deu (ADR 0013), e só depois que
 * o `ShellState` as leu; sem ele, só o nome da área.
 */
@Composable
fun ShellScreen(
    state: ShellState,
    onLogout: () -> Unit,
    notifications: @Composable () -> Unit = {},
    onMySessions: (() -> Unit)? = null,
    areaContent: @Composable (Area, Set<String>) -> Unit = { area, _ -> EmptyState(area.label) },
) {
    val permissions = state.permissions
    val areas = if (permissions == null) emptyList() else state.areas
    val items =
        areas.map { (area, implemented) ->
            NavItem(area.id, if (implemented) area.label else "${area.label} (em breve)")
        }
    AppScaffold(
        items = items,
        selected = state.selected?.id,
        onSelect = { id -> Area.entries.firstOrNull { it.id == id }?.let(state::select) },
        topBar = { TopBar(state, onLogout, notifications, onMySessions) },
    ) {
        val error = state.error
        val selected = state.selected
        when {
            state.loading -> LoadingState()
            error != null -> ErrorState(error, onRetry = state::reload)
            areas.none { (_, implemented) -> implemented } -> EmptyState(NO_SCREENS_YET)
            selected != null && permissions != null -> areaContent(selected, permissions)
            else -> EmptyState(PICK_AN_AREA)
        }
    }
}

@Composable
private fun TopBar(
    state: ShellState,
    onLogout: () -> Unit,
    notifications: @Composable () -> Unit,
    onMySessions: (() -> Unit)?,
) {
    Layout(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(ZenyColors.Surface)
                .padding(horizontal = TOP_BAR_HORIZONTAL_PADDING, vertical = 8.dp),
        content = {
            TopBarContext(state)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                notifications()
                onMySessions?.let { OutlinedButton(onClick = it) { Text("Minhas sessões") } }
                OutlinedButton(onClick = onLogout) { Text("Sair") }
            }
        },
    ) { (contextRow, actionsRow), constraints ->
        // As duas faixas mantêm a mesma composição quando a janela muda de largura.
        val width = constraints.maxWidth
        val compact = width + 2 * TOP_BAR_HORIZONTAL_PADDING.roundToPx() < WIDE_TOP_BAR_MIN_WIDTH.roundToPx()
        val gap = (if (compact) 8.dp else 16.dp).roundToPx()
        val rowConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val actions = actionsRow.measure(rowConstraints)
        val contextConstraints =
            if (compact) {
                rowConstraints.offset(vertical = -actions.height - gap)
            } else {
                rowConstraints.offset(horizontal = -actions.width - gap)
            }
        val context = contextRow.measure(contextConstraints)
        val contentHeight =
            if (compact) context.height + gap + actions.height else maxOf(context.height, actions.height)
        val height = constraints.constrainHeight(contentHeight)
        layout(width, height) {
            val contextY = if (compact) 0 else (height - context.height) / 2
            val actionsY = if (compact) height - actions.height else (height - actions.height) / 2
            context.placeRelative(0, contextY)
            actions.placeRelative(width - actions.width, actionsY)
        }
    }
}

@Composable
private fun TopBarContext(state: ShellState) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.logo?.let {
            Image(
                it,
                contentDescription = "Logotipo do hotel",
                modifier = Modifier.widthIn(max = 96.dp).height(LOGO_HEIGHT).testTag("shell-logo"),
                contentScale = ContentScale.Fit,
            )
        }
        // A data tem prioridade sobre os textos de largura variável.
        Text(
            state.hotelName,
            Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (state.businessDate.isNotEmpty()) {
            Text("Data operacional: ${state.businessDate}", style = MaterialTheme.typography.bodyMedium)
        }
        shiftText(state.shift)?.let {
            Text(
                it,
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            state.userName,
            Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** O texto do indicador de turno no topo; nada quando ele está oculto. */
internal fun shiftText(indicator: ShiftIndicator): String? =
    when (indicator) {
        ShiftIndicator.Hidden -> null
        ShiftIndicator.Unknown -> "Turno não verificado"
        ShiftIndicator.None -> "Sem turno aberto"
        is ShiftIndicator.Open -> "Turno ${indicator.number} aberto · ${indicator.cashPointName}"
    }
