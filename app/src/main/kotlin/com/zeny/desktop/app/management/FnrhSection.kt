@file:Suppress("MatchingDeclarationName") // o plano nomeia o arquivo FnrhSection.kt; ele traz também o enum FnrhTab

package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.reception.ReservationDetailState

/** As abas da seção "FNRH". */
enum class FnrhTab(
    val label: String,
) {
    QUEUE(FnrhText.TAB_QUEUE),
}

/** A seção "FNRH" aparece com `fnrh.submissions.read` ou `fnrh.settings.manage`. */
internal fun readsFnrh(permissions: Set<String>): Boolean =
    FNRH_SUBMISSIONS_READ in permissions || FNRH_SETTINGS_MANAGE in permissions

/** As abas que o perfil vê: "Fila de envio" com `fnrh.submissions.read`. */
private fun tabsOf(permissions: Set<String>): List<FnrhTab> =
    listOfNotNull(FnrhTab.QUEUE.takeIf { FNRH_SUBMISSIONS_READ in permissions })

/**
 * A seção "FNRH" da "Gestão": a aba "Fila de envio" (com `fnrh.submissions.read`). As abas nascem com a chave da porta,
 * do [sessionId] e das [permissions] e fecham ao sair da seção. O [detail] é o detalhe da reserva, ou `null` sem
 * `reservations.reservations.read`.
 */
@Composable
fun FnrhSection(
    source: FnrhSource,
    detail: ReservationDetailState?,
    sessionId: String,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val tabs = tabsOf(permissions)
    val queue =
        remember(source, sessionId, permissions) {
            if (FnrhTab.QUEUE in tabs) FnrhQueueState(source, scope, permissions) else null
        }
    DisposableEffect(queue) { onDispose { queue?.close() } }
    var chosen by remember(sessionId, permissions) { mutableStateOf(tabs.firstOrNull()) }
    val tab = chosen?.takeIf { it in tabs } ?: tabs.firstOrNull()
    if (tab == null) {
        Text(FnrhText.NO_TAB, Modifier.padding(24.dp).testTag("fnrh-no-tab"))
        return
    }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(tab)) {
            tabs.forEach {
                Tab(
                    selected = tab == it,
                    onClick = { chosen = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("fnrh-tab-${it.name}"),
                )
            }
        }
        when (tab) {
            FnrhTab.QUEUE -> queue?.let { FnrhQueueScreen(it, detail) }
        }
    }
}
