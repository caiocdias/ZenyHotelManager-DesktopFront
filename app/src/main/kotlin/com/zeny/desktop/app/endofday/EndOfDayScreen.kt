@file:Suppress("TooManyFunctions") // detekt: a área, as abas, as quatro seções e o diálogo da conta

package com.zeny.desktop.app.endofday

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeny.desktop.app.LocalWindowFrame
import com.zeny.desktop.app.approval.LocalApprovalCoordinatorOrNull
import com.zeny.desktop.app.folio.FolioPanel
import com.zeny.desktop.app.folio.FolioState
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.reception.ReservationDetailPanel
import com.zeny.desktop.app.reception.ReservationDetailState
import com.zeny.desktop.app.rememberFolioWiring
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.export.FileExport
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.design.pdf.FileDialogSaveChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import java.awt.EventQueue
import java.awt.Frame
import java.util.concurrent.Executor

private const val PENDING_READ = "reporting.pending.read"
private const val RUNS_READ = "endofday.runs.read"
private const val RESERVATIONS_READ = "reservations.reservations.read"
private const val DIALOG_FRACTION = 0.92f

/** As abas da área, na ordem do menu; cada uma só com a leitura dela. */
private enum class EndOfDayTab(
    val label: String,
    val tag: String,
    val permission: String,
) {
    PENDING(EndOfDayText.TAB_PENDING, "eod-tab-pending", PENDING_READ),
    RUNS(EndOfDayText.TAB_RUNS, "eod-tab-runs", RUNS_READ),
}

/**
 * A área "Fechamento do dia": a aba "Pendências" (com `reporting.pending.read`) e a aba "Execuções" (com
 * `endofday.runs.read`); a primeira visível é a padrão. O estado das pendências nasce com a chave da porta, do
 * [sessionId], das [permissions] e do [user] da casca, e o das execuções com a da porta, do [sessionId] e das
 * [permissions] (com o coordenador de aprovação da sessão, para "Fechar o dia" e "Retomar"); os dois leem ao nascer e
 * fecham ao sair da área, da casca ou da sessão. "Fechar o dia" e "Retomar" correm nas escritas da sessão
 * ([LocalEndOfDaySession]), que a troca de área não cancela. O detalhe da reserva ("Ver reserva") usa a porta da
 * Recepção, com `reservations.reservations.read`; a conta ("Abrir conta"), o portador da conta da casca, com
 * `billing.folios.read`; "Ir para o caixa" é o [onOpenShift] da casca.
 * Enquanto a sessão ativa da conexão não é a [sessionId] da casca, o quadro fica vazio; sem a porta, só o aviso.
 */
@Composable
fun EndOfDayArea(
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
    onOpenShift: () -> Unit,
    user: SessionUser?,
) {
    val source = remember(connection) { connection.endOfDaySource() }
    val reception = remember(connection) { connection.receptionSource() }
    val session by connection.state.collectAsState()
    val activeSessionId = (session as? SessionState.Active)?.sessionId
    val scope = rememberCoroutineScope()
    when {
        source == null -> {
            Text(EndOfDayText.UNAVAILABLE, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error)
        }

        sessionId != null && sessionId == activeSessionId -> {
            val window = LocalWindowFrame.current
            val export = remember(window) { fileExport(window) }
            val pending =
                remember(source, sessionId, permissions, user, export) {
                    if (PENDING_READ in permissions) {
                        EndOfDayPendingState(source, scope, permissions, user, export)
                    } else {
                        null
                    }
                }
            DisposableEffect(pending) { onDispose { pending?.close() } }
            // Fora da casca (sem coordenador) o disparo segue sem aprovação: o servidor decide se pede.
            val approval = LocalApprovalCoordinatorOrNull.current
            // As escritas são da sessão (sobrevivem à troca de área); fora da casca, da aba.
            val writes = LocalEndOfDaySession.current
            val runs =
                remember(source, sessionId, permissions, approval, writes) {
                    if (RUNS_READ in permissions) {
                        EndOfDayRunsState(source, scope, permissions, approval, writes)
                    } else {
                        null
                    }
                }
            DisposableEffect(runs) { onDispose { runs?.close() } }
            val detail =
                remember(reception, sessionId, permissions) {
                    reception?.takeIf { RESERVATIONS_READ in permissions }?.let { ReservationDetailState(it, scope) }
                }
            DisposableEffect(detail) { onDispose { detail?.close() } }
            val folio = rememberFolioWiring(connection, sessionId, permissions, scope, onOpenShift)
            EndOfDayTabs(sessionId, permissions) { tab ->
                when (tab) {
                    EndOfDayTab.PENDING -> {
                        pending?.let {
                            // Cada volta à aba relê as pendências: o fechamento feito em "Execuções" as muda.
                            LaunchedEffect(it) { it.onShown() }
                            EndOfDayPendingScreen(it, folio, detail, onOpenShift)
                        }
                    }

                    EndOfDayTab.RUNS -> {
                        runs?.let { Box(Modifier.fillMaxSize().testTag("eod-runs")) { EndOfDayRunsScreen(it) } }
                    }
                }
            }
        }
    }
}

/** O "Salvar como…" das exportações: o diálogo na thread de UI e a escrita no pool de E/S. */
private fun fileExport(window: Frame?): FileExport {
    @Suppress("InjectDispatcher") // a escrita vai para o pool de E/S, sem injeção nesta fábrica
    val io = Dispatchers.IO
    val awt = Executor { EventQueue.invokeLater(it) }.asCoroutineDispatcher()
    return FileExport(FileDialogSaveChooser(window, "Salvar as pendências do fechamento"), awt, io)
}

@Composable
private fun EndOfDayTabs(
    sessionId: String,
    permissions: Set<String>,
    content: @Composable (EndOfDayTab) -> Unit,
) {
    val tabs = EndOfDayTab.entries.filter { it.permission in permissions }
    var chosen by remember(sessionId) { mutableStateOf<EndOfDayTab?>(null) }
    val selected = chosen?.takeIf { it in tabs } ?: tabs.firstOrNull() ?: return
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(selected)) {
            tabs.forEach {
                Tab(
                    selected = selected == it,
                    onClick = { chosen = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag(it.tag),
                )
            }
        }
        Box(Modifier.weight(1f)) { content(selected) }
    }
}

/**
 * A aba "Pendências": as quatro seções, cada item com as ligações que a permissão dele e a porta dela permitem
 * ("Abrir conta" com o [folio], "Ver reserva" com o [detail], "Ir para o caixa" com o [onOpenShift]), "Atualizar" e,
 * na falha, a mensagem com "Tentar de novo". A reserva aberta fica ao lado; a conta, num diálogo que, ao escrever,
 * relê as pendências.
 */
@Composable
internal fun EndOfDayPendingScreen(
    state: EndOfDayPendingState,
    folio: FolioWiring?,
    detail: ReservationDetailState?,
    onOpenShift: () -> Unit,
) {
    var openFolio by remember(state, folio) { mutableStateOf<String?>(null) }
    val links =
        PendingLinks(
            openFolio = folio?.let { { id: String -> openFolio = id } },
            openReservation = detail?.let { { id: String -> it.open(id) } },
            goToCashier = onOpenShift,
        )
    Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = state::refresh,
                enabled = !state.loading,
                modifier = Modifier.testTag("eod-pending-refresh"),
            ) { Text(EndOfDayText.REFRESH) }
            if (state.canExport) ExportBar(state)
            PendingBody(state, links)
        }
        if (detail?.openId != null) ReservationDetailPanel(detail)
    }
    val shownFolio = openFolio
    if (folio != null && shownFolio != null) {
        FolioDialog(folio, shownFolio, onWritten = state::refresh) { openFolio = null }
    }
}

/** "Salvar CSV" e "Salvar XLSX", e logo abaixo o aviso de onde o arquivo ficou ou a falha da exportação. */
@Composable
private fun ExportBar(state: EndOfDayPendingState) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { state.save(ExportFormat.CSV) },
            enabled = !state.saving,
            modifier = Modifier.testTag("eod-pending-save-csv"),
        ) { Text(EndOfDayText.SAVE_CSV) }
        OutlinedButton(
            onClick = { state.save(ExportFormat.XLSX) },
            enabled = !state.saving,
            modifier = Modifier.testTag("eod-pending-save-xlsx"),
        ) { Text(EndOfDayText.SAVE_XLSX) }
    }
    state.savedMessage?.let { Text(it, modifier = Modifier.testTag("eod-pending-saved")) }
    state.exportError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("eod-pending-export-error"))
    }
}

/** As ligações à mão; cada uma nula sem a porta dela. */
private class PendingLinks(
    val openFolio: ((String) -> Unit)?,
    val openReservation: ((String) -> Unit)?,
    val goToCashier: () -> Unit,
)

@Composable
private fun PendingBody(
    state: EndOfDayPendingState,
    links: PendingLinks,
) {
    val error = state.error
    val view = state.view
    when {
        error != null -> {
            Text(
                error.userMessage,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("eod-pending-error"),
            )
            Button(onClick = state::refresh, modifier = Modifier.testTag("eod-pending-retry")) {
                Text(EndOfDayText.RETRY)
            }
        }

        view == null -> {
            LoadingState()
        }

        else -> {
            Folios(view.folios, links)
            Shifts(view.shifts, links)
            Fnrh(view.fnrh, links)
            Pix(view.pix, links)
        }
    }
}

@Composable
private fun Folios(
    lines: List<PendingFolioLine>,
    links: PendingLinks,
) = Section(EndOfDayText.FOLIOS, EndOfDayText.NO_FOLIOS, "folios", lines) { index, line ->
    Item("eod-pending-folio-$index", line.text) {
        links.openFolio?.takeIf { line.canOpenFolio }?.let {
            LinkButton(EndOfDayText.OPEN_FOLIO, "eod-open-folio-$index") { it(line.folioId) }
        }
        links.openReservation?.takeIf { line.canOpenReservation }?.let {
            LinkButton(EndOfDayText.OPEN_RESERVATION, "eod-open-reservation-$index") { it(line.reservationId) }
        }
    }
}

@Composable
private fun Shifts(
    lines: List<PendingShiftLine>,
    links: PendingLinks,
) = Section(EndOfDayText.SHIFTS, EndOfDayText.NO_SHIFTS, "shifts", lines) { index, line ->
    Item("eod-pending-shift-$index", line.text) {
        if (line.canGoToCashier) {
            LinkButton(EndOfDayText.GO_TO_CASHIER, "eod-open-cashier-$index", links.goToCashier)
        }
    }
}

@Composable
private fun Fnrh(
    lines: List<PendingFnrhLine>,
    links: PendingLinks,
) = Section(EndOfDayText.FNRH, EndOfDayText.NO_FNRH, "fnrh", lines) { index, line ->
    Item("eod-pending-fnrh-$index", line.text) {
        links.openReservation?.takeIf { line.canOpenReservation }?.let {
            LinkButton(EndOfDayText.OPEN_RESERVATION, "eod-open-reservation-fnrh-$index") { it(line.reservationId) }
        }
    }
}

@Composable
private fun Pix(
    lines: List<PendingPixLine>,
    links: PendingLinks,
) = Section(EndOfDayText.PIX, EndOfDayText.NO_PIX, "pix", lines) { index, line ->
    Item("eod-pending-pix-$index", line.text) {
        links.openFolio?.takeIf { line.canOpenFolio }?.let {
            LinkButton(EndOfDayText.OPEN_FOLIO, "eod-open-folio-pix-$index") { it(line.folioId) }
        }
    }
}

/** O título da seção e os itens, ou o vazio dela (`eod-pending-empty-<lista>`). */
@Composable
private fun <T> Section(
    title: String,
    empty: String,
    list: String,
    lines: List<T>,
    item: @Composable (Int, T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (lines.isEmpty()) {
            Text(empty, Modifier.testTag("eod-pending-empty-$list"))
        } else {
            lines.forEachIndexed { index, line -> item(index, line) }
        }
    }
}

@Composable
private fun Item(
    tag: String,
    text: String,
    buttons: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text, Modifier.testTag(tag))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
    }
}

@Composable
private fun LinkButton(
    label: String,
    tag: String,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, modifier = Modifier.testTag(tag)) { Text(label) }
}

/** A conta [folioId] num diálogo: o estado nasce e fecha com ele; uma escrita na conta chama [onWritten]. */
@Composable
private fun FolioDialog(
    wiring: FolioWiring,
    folioId: String,
    onWritten: () -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val folio = remember(wiring, folioId) { FolioState(wiring, scope, folioId, onWritten) }
    DisposableEffect(folio) {
        folio.start()
        onDispose { folio.close() }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.fillMaxSize(DIALOG_FRACTION).testTag("eod-folio-dialog"),
            shape = MaterialTheme.shapes.medium,
        ) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(EndOfDayText.FOLIO_DIALOG, style = MaterialTheme.typography.titleLarge)
                    OutlinedButton(onClick = onClose, modifier = Modifier.testTag("eod-folio-dialog-close")) {
                        Text(EndOfDayText.CLOSE)
                    }
                }
                FolioPanel(folio)
            }
        }
    }
}
