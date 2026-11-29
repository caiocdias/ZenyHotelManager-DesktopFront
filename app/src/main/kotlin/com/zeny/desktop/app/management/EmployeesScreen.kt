package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

private val EMPLOYEE_TEXTS =
    RegistryListTexts("employees", StaffConfigText.EMPLOYEE_NEW, StaffConfigText.EMPLOYEE_READ_ONLY)

/** A aba "Colaboradores": a lista em ordem de nome, o filtro por setor e o formulário com o vínculo com usuário. */
@Composable
fun EmployeesScreen(state: EmployeesState) {
    val tag = EMPLOYEE_TEXTS.tag
    RegistryListScreen(
        state = state,
        texts = EMPLOYEE_TEXTS,
        rowText = { "${it.name} · ${it.position}" },
        rowDetail = state::departmentNameOf,
        beforeList = { DepartmentFilter(state, tag) },
        deactivateQuestion = StaffConfigText::employeeDeactivateQuestion,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val enabled = !state.opening && !state.saving
            val errors = state.fieldErrors
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, errors["name"], enabled) { state.name = it }
            RegistryField(tag, "position", StaffConfigText.POSITION, state.position, errors["position"], enabled) {
                state.position = it
            }
            DepartmentChoice(state, tag, enabled)
            RegistryField(tag, "email", StaffConfigText.EMAIL, state.email, errors["email"], enabled) {
                state.email = it
            }
            RegistryField(tag, "phone", StaffConfigText.PHONE, state.phone, errors["phone"], enabled) {
                state.phone = it
            }
            UserLink(state, tag, enabled)
            RegistryFormActions(state, tag)
        }
    }
}

@Composable
private fun DepartmentFilter(
    state: EmployeesState,
    tag: String,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
            selected = state.departmentFilter == null,
            onClick = { state.chooseFilter(null) },
            label = { Text(StaffConfigText.ALL_DEPARTMENTS) },
            modifier = Modifier.testTag("$tag-filter-all"),
        )
        state.departments.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.departmentFilter == id,
                onClick = { state.chooseFilter(id) },
                label = { Text(it.name) },
                modifier = Modifier.testTag("$tag-filter-$id"),
            )
        }
    }
}

@Composable
private fun DepartmentChoice(
    state: EmployeesState,
    tag: String,
    enabled: Boolean,
) {
    Text(StaffConfigText.DEPARTMENT)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.departments.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.departmentId == id,
                onClick = { state.chooseDepartment(id) },
                label = { Text(it.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-department-$id"),
            )
        }
    }
    if (!state.departmentsRead) {
        Text(StaffConfigText.DEPARTMENTS_UNAVAILABLE, modifier = Modifier.testTag("$tag-departments-unavailable"))
    }
    state.fieldErrors["departmentId"]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error-departmentId"))
    }
}

/** O vínculo com usuário: "Sem vínculo" e os usuários ativos; sem a lista, só o vínculo atual e o motivo. */
@Composable
private fun UserLink(
    state: EmployeesState,
    tag: String,
    enabled: Boolean,
) {
    Text(StaffConfigText.USER_LINK)
    if (!state.canChooseUser) {
        Text(state.linkLabel(state.linkUserId), modifier = Modifier.testTag("$tag-link-current"))
        state.linkNote?.let { Text(it, modifier = Modifier.testTag("$tag-link-note")) }
        state.fieldErrors["userId"]?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error-userId"))
        }
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
            selected = state.linkUserId == null,
            onClick = { state.chooseUser(null) },
            label = { Text(StaffConfigText.NO_LINK) },
            enabled = enabled,
            modifier = Modifier.testTag("$tag-user-none"),
        )
        state.users.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = state.linkUserId == id,
                onClick = { state.chooseUser(id) },
                label = { Text("${it.name} (${it.login})") },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-user-$id"),
            )
        }
    }
    val current = state.linkUserId
    if (current != null && state.users.none { it.id.toString() == current }) {
        Text(StaffConfigText.CURRENT_LINK, modifier = Modifier.testTag("$tag-link-current"))
    }
    state.fieldErrors["userId"]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error-userId"))
    }
}
