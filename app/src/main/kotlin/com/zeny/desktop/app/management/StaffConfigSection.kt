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
import kotlinx.coroutines.CoroutineScope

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
    val states =
        remember(source, access, sessionId, permissions) { StaffConfigStates(source, access, scope, permissions) }
    DisposableEffect(states) { onDispose { states.close() } }
    var chosen by remember(sessionId, permissions) { mutableStateOf(tabs.first()) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(chosen)) {
            tabs.forEach {
                Tab(
                    selected = chosen == it,
                    onClick = {
                        chosen = it
                        states.refreshChoices(it)
                    },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("staff-config-tab-${it.name}"),
                )
            }
        }
        when (chosen) {
            StaffConfigTab.DEPARTMENTS -> DepartmentsScreen(states.departments.value)
            StaffConfigTab.SHIFTS -> ShiftsScreen(states.shifts.value)
            StaffConfigTab.EMPLOYEES -> EmployeesScreen(states.employees.value)
            StaffConfigTab.PATTERNS -> SchedulePatternsScreen(states.patterns.value)
            StaffConfigTab.BUILD -> ScheduleBuildScreen(states.build.value)
        }
    }
}

/** Os estados das abas, criados quando a aba abre pela primeira vez; ao voltar a uma aba, as escolhas são relidas. */
private class StaffConfigStates(
    source: StaffConfigSource,
    access: AccessSource?,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    val departments = lazy { DepartmentsState(source, scope, permissions) }
    val shifts = lazy { ShiftsState(source, scope, permissions) }
    val employees = lazy { EmployeesState(source, access, scope, permissions) }
    val patterns = lazy { SchedulePatternsState(source, scope, permissions) }
    val build = lazy { ScheduleBuildState(source, scope, permissions) }

    /** Relê o que a aba [tab] pega de outros cadastros (colaboradores, turnos, setores), se ela já foi aberta. */
    fun refreshChoices(tab: StaffConfigTab) {
        when (tab) {
            StaffConfigTab.SHIFTS -> if (shifts.isInitialized()) shifts.value.refreshChoices()
            StaffConfigTab.EMPLOYEES -> if (employees.isInitialized()) employees.value.refreshChoices()
            StaffConfigTab.PATTERNS -> if (patterns.isInitialized()) patterns.value.refreshChoices()
            StaffConfigTab.BUILD -> if (build.isInitialized()) build.value.refreshChoices()
            StaffConfigTab.DEPARTMENTS -> Unit
        }
    }

    fun close() {
        if (departments.isInitialized()) departments.value.close()
        if (shifts.isInitialized()) shifts.value.close()
        if (employees.isInitialized()) employees.value.close()
        if (patterns.isInitialized()) patterns.value.close()
        if (build.isInitialized()) build.value.close()
    }
}
