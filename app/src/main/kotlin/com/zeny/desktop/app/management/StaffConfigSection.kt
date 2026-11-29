package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import com.zeny.desktop.design.feedback.EmptyState

/** As abas da seção "Pessoal"; cada uma com a permissão de leitura que a oferece. */
private enum class StaffConfigTab(
    val label: String,
    val readPermission: String,
) {
    DEPARTMENTS(StaffConfigText.TAB_DEPARTMENTS, STAFF_EMPLOYEES_READ),
    SHIFTS(StaffConfigText.TAB_SHIFTS, STAFF_EMPLOYEES_READ),
}

/** A seção "Pessoal" aparece com `staff.employees.read` ou `staff.schedule.read`. */
internal fun readsStaffConfig(permissions: Set<String>): Boolean =
    STAFF_EMPLOYEES_READ in permissions || STAFF_SCHEDULE_READ in permissions

/**
 * A seção "Pessoal" da "Gestão": as abas "Setores" e "Turnos" (com `staff.employees.read`). As abas nascem com a chave
 * da porta, do [sessionId] e das [permissions] e fecham ao sair da seção. Sem `staff.employees.manage`, ficam só
 * leitura. Sem nenhuma aba para o perfil, só o aviso.
 */
@Composable
fun StaffConfigSection(
    source: StaffConfigSource,
    sessionId: String,
    permissions: Set<String>,
) {
    val scope = rememberCoroutineScope()
    val tabs = StaffConfigTab.entries.filter { it.readPermission in permissions }
    if (tabs.isEmpty()) {
        EmptyState(StaffConfigText.NO_TAB)
        return
    }
    val departments = remember(source, sessionId, permissions) { DepartmentsState(source, scope, permissions) }
    val shifts = remember(source, sessionId, permissions) { lazy { ShiftsState(source, scope, permissions) } }
    DisposableEffect(departments) { onDispose { departments.close() } }
    DisposableEffect(shifts) { onDispose { if (shifts.isInitialized()) shifts.value.close() } }
    var chosen by remember(sessionId, permissions) { mutableStateOf(tabs.first()) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(chosen)) {
            tabs.forEach {
                Tab(
                    selected = chosen == it,
                    onClick = { chosen = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("staff-config-tab-${it.name}"),
                )
            }
        }
        when (chosen) {
            StaffConfigTab.DEPARTMENTS -> DepartmentsScreen(departments)
            StaffConfigTab.SHIFTS -> ShiftsScreen(shifts.value)
        }
    }
}
