package com.zeny.desktop.app.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.ErrorState
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.layout.AppScaffold
import com.zeny.desktop.design.layout.NavItem
import com.zeny.desktop.design.theme.ZenyColors

private const val NO_SCREENS_YET = "As telas do seu perfil chegam nas próximas versões."
private const val PICK_AN_AREA = "Selecione uma área no menu."
private val LOGO_HEIGHT = 32.dp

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
    val items =
        state.areas.map { (area, implemented) ->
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
        val permissions = state.permissions
        when {
            state.loading -> LoadingState()
            error != null -> ErrorState(error, onRetry = state::reload)
            state.areas.none { (_, implemented) -> implemented } -> EmptyState(NO_SCREENS_YET)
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
    Row(
        Modifier.fillMaxWidth().background(ZenyColors.Surface).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        state.logo?.let {
            Image(
                it,
                contentDescription = "Logotipo do hotel",
                modifier = Modifier.height(LOGO_HEIGHT).testTag("shell-logo"),
                contentScale = ContentScale.Fit,
            )
        }
        // Nome longo do hotel ou do usuário encolhe com reticências; a data e "Sair" ficam sempre à vista.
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
        shiftText(state.shift)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        Text(
            state.userName,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        notifications()
        onMySessions?.let { OutlinedButton(onClick = it) { Text("Minhas sessões") } }
        OutlinedButton(onClick = onLogout) { Text("Sair") }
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
