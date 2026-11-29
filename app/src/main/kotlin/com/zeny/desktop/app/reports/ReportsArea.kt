@file:Suppress("MatchingDeclarationName") // o plano nomeia o arquivo ReportsArea.kt; ele agrupa a seção e a área

package com.zeny.desktop.app.reports

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.LocalWindowFrame
import com.zeny.desktop.app.reception.PdfKind
import com.zeny.desktop.app.reception.RegistrationCardState
import com.zeny.desktop.app.reception.RegistrationCards
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.facade.PdfDocument
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.export.FileExport
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.pdf.FileDialogSaveChooser
import com.zeny.desktop.design.pdf.PdfActions
import com.zeny.desktop.design.pdf.PdfDocumentState
import com.zeny.desktop.design.pdf.SystemPrintDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import java.awt.EventQueue
import java.awt.Frame
import java.util.concurrent.Executor

/** As seções da área, na ordem do menu; cada uma só com a leitura dela. */
enum class ReportSection(
    val label: String,
    val permission: String,
    val tag: String,
) {
    DAY_PANEL(ReportsText.SECTION_DAY_PANEL, "reporting.dashboard.read", "reports-tab-day-panel"),
    ARCHIVE(ReportsText.SECTION_ARCHIVE, "reporting.archive.read", "reports-tab-archive"),
    ;

    companion object {
        /** As seções que as [permissions] abrem, na ordem do menu. */
        fun visible(permissions: Set<String>): List<ReportSection> = entries.filter { it.permission in permissions }
    }
}

/**
 * A área "Relatórios": o "Painel do dia" (`reporting.dashboard.read`) e o "Arquivo do fechamento"
 * (`reporting.archive.read`); a primeira seção visível é a padrão. Os estados nascem com a chave da porta e do
 * [sessionId] da casca e fecham ao sair da área, da casca ou da sessão. A data do arquivo começa na data operacional
 * anterior à de hoje ([businessDate], `dd/MM/aaaa`, a do topo da casca). Enquanto a sessão ativa da conexão não é a
 * [sessionId] da casca, o quadro fica vazio; sem a porta, só o aviso.
 */
@Composable
fun ReportsArea(
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
    businessDate: String,
) {
    val source = remember(connection) { connection.reportsSource() }
    val session by connection.state.collectAsState()
    val activeSessionId = (session as? SessionState.Active)?.sessionId
    val scope = rememberCoroutineScope()
    when {
        source == null -> {
            Text(ReportsText.UNAVAILABLE, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error)
        }

        sessionId != null && sessionId == activeSessionId -> {
            val window = LocalWindowFrame.current
            val sections = ReportSection.visible(permissions)
            val panel =
                remember(source, sessionId, permissions) {
                    if (ReportSection.DAY_PANEL in sections) {
                        DayPanelState(source, scope, fileExport(window, "Salvar o painel do dia"))
                    } else {
                        null
                    }
                }
            DisposableEffect(panel) { onDispose { panel?.close() } }
            val archive =
                remember(source, sessionId, permissions) {
                    if (ReportSection.ARCHIVE in sections) {
                        ArchiveState(source, scope, dayBefore(businessDate)) { id, code ->
                            archiveViewer(source, id, code, scope, window)
                        }
                    } else {
                        null
                    }
                }
            DisposableEffect(archive) { onDispose { archive?.close() } }
            ReportTabs(sessionId, sections) { section ->
                when (section) {
                    ReportSection.DAY_PANEL -> panel?.let { DayPanelScreen(it) }
                    ReportSection.ARCHIVE -> archive?.let { ArchiveScreen(it) }
                }
            }
        }
    }
}

/** A data operacional anterior à [businessDate] (`dd/MM/aaaa`); `null` se o texto não é uma data. */
internal fun dayBefore(businessDate: String): BusinessDate? =
    (DateInput.parse(businessDate) as? InputResult.Valid)?.value?.let { BusinessDate(it.value.minusDays(1)) }

@Composable
private fun ReportTabs(
    sessionId: String,
    sections: List<ReportSection>,
    content: @Composable (ReportSection) -> Unit,
) {
    var chosen by remember(sessionId) { mutableStateOf<ReportSection?>(null) }
    val selected = chosen?.takeIf { it in sections } ?: sections.firstOrNull() ?: return
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = sections.indexOf(selected)) {
            sections.forEach {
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

/** O "Salvar como…" das exportações: o diálogo na thread de UI e a escrita no pool de E/S. */
private fun fileExport(
    window: Frame?,
    title: String,
): FileExport {
    @Suppress("InjectDispatcher") // a escrita vai para o pool de E/S, sem injeção nesta fábrica
    val io = Dispatchers.IO
    val awt = Executor { EventQueue.invokeLater(it) }.asCoroutineDispatcher()
    return FileExport(FileDialogSaveChooser(window, title), awt, io)
}

/**
 * O visualizador do PDF arquivado [fileId]: o nome sugerido é composto aqui (`relatorio-do-dia-<data>.pdf`, com a
 * data em [code]), sem o nome que o servidor mandou.
 */
private fun archiveViewer(
    source: ReportsSource,
    fileId: String,
    code: String,
    scope: CoroutineScope,
    window: Frame?,
): RegistrationCardState {
    @Suppress("InjectDispatcher") // a escrita e a impressão vão para o pool de E/S, sem injeção nesta fábrica
    val io = Dispatchers.IO
    val awt = Executor { EventQueue.invokeLater(it) }.asCoroutineDispatcher()
    val cards =
        RegistrationCards {
            source.archivedPdf(it).let { pdf ->
                com.zeny.desktop.core.facade
                    .PdfDocument(pdf.bytes, null)
            }
        }
    return RegistrationCardState(
        source = cards,
        scope = scope,
        reservationId = fileId,
        reservationCode = code,
        newDocument = { bytes, documentScope -> PdfDocumentState(bytes, documentScope) },
        newActions = { bytes, name ->
            PdfActions(
                bytes,
                name,
                FileDialogSaveChooser(window, "Salvar o relatório do dia"),
                SystemPrintDialog(),
                awt,
                io,
            )
        },
        kind = PdfKind.DAY_REPORT,
    )
}

/** Os PDFs do arquivo para o visualizador, sem o nome de arquivo do servidor: o nome sugerido é composto pelo app. */
internal fun archiveCards(source: ReportsSource): RegistrationCards =
    RegistrationCards { PdfDocument(source.archivedPdf(it).bytes, null) }
