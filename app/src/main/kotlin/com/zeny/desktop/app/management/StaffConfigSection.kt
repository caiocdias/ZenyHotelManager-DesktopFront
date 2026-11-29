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
    EMPLOYEES(StaffConfigText.TAB_EMPLOYEES, STAFF_EMPLOYEES_READ),
    PATTERNS(StaffConfigText.TAB_PATTERNS, STAFF_SCHEDULE_READ),
    BUILD(StaffConfigText.TAB_BUILD, STAFF_SCHEDULE_READ),
}

/** A seção "Pessoal" aparece com `staff.employees.read` ou `staff.schedule.read`. */
internal fun readsStaffConfig(permissions: Set<String>): Boolean =
    STAFF_EMPLOYEES_READ in permissions || STAFF_SCHEDULE_READ in permissions

/**
 * A seção "Pessoal" da "Gestão": as abas "Setores", "Turnos" e "Colaboradores" (com `staff.employees.read`) e
 * "Padrões" e "Montar escala" (com `staff.schedule.read`; sem `staff.schedule.manage`, a última só traz o aviso).
 * As abas nascem com a chave da porta, do [sessionId] e das [permissions] e fecham ao sair da seção. Sem a permissão
 * de escrita da aba, ficam só leitura. O vínculo do colaborador lista os usuários pela [access] (só com
 * `iam.users.read`). Sem nenhuma aba para o perfil, só o aviso.
 */
@Composable
fun StaffConfigSection(
    source: StaffConfigSource,
    sessionId: String,
    permissions: Set<String>,
    access: AccessSource? = null,
) {
    val scope = rememberCoroutineScope()
    val tabs = StaffConfigTab.entries.filter { it.readPermission in permissions }
    if (tabs.isEmpty()) {
        EmptyState(StaffConfigText.NO_TAB)
        return
    }
    val departments = remember(source, sessionId, permissions) { lazy { DepartmentsState(source, scope, permissions) } }
    val shifts = remember(source, sessionId, permissions) { lazy { ShiftsState(source, scope, permissions) } }
    val employees =
        remember(source, access, sessionId, permissions) { lazy { EmployeesState(source, access, scope, permissions) } }
    val patterns =
        remember(source, sessionId, permissions) { lazy { SchedulePatternsState(source, scope, permissions) } }
    val build = remember(source, sessionId, permissions) { lazy { ScheduleBuildState(source, scope, permissions) } }
    DisposableEffect(departments) { onDispose { if (departments.isInitialized()) departments.value.close() } }
    DisposableEffect(shifts) { onDispose { if (shifts.isInitialized()) shifts.value.close() } }
    DisposableEffect(employees) { onDispose { if (employees.isInitialized()) employees.value.close() } }
    DisposableEffect(patterns) { onDispose { if (patterns.isInitialized()) patterns.value.close() } }
    DisposableEffect(build) { onDispose { if (build.isInitialized()) build.value.close() } }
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
            StaffConfigTab.DEPARTMENTS -> DepartmentsScreen(departments.value)
            StaffConfigTab.SHIFTS -> ShiftsScreen(shifts.value)
            StaffConfigTab.EMPLOYEES -> EmployeesScreen(employees.value)
            StaffConfigTab.PATTERNS -> SchedulePatternsScreen(patterns.value)
            StaffConfigTab.BUILD -> ScheduleBuildScreen(build.value)
        }
    }
}
