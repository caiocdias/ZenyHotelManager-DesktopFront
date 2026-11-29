package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.quati.kotlin.util.Option

private val DEPARTMENT_TEXTS =
    RegistryListTexts("departments", StaffConfigText.DEPARTMENT_NEW, StaffConfigText.DEPARTMENT_READ_ONLY)

/** A aba "Setores": a lista (com a chave dos pré-carregados) e o formulário do nome. */
@Composable
fun DepartmentsScreen(state: DepartmentsState) {
    RegistryListScreen(
        state = state,
        texts = DEPARTMENT_TEXTS,
        rowText = { it.name },
        rowDetail = { StaffConfigText.departmentKey(((it.key as? Option.Some)?.value)?.value) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = DEPARTMENT_TEXTS.tag
            val enabled = !state.opening && !state.saving
            if (state.keyLabel.isNotEmpty()) {
                Text("${StaffConfigText.KEY}: ${state.keyLabel}", modifier = Modifier.testTag("$tag-key"))
            }
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, state.fieldErrors["name"], enabled) {
                state.name = it
            }
            RegistryFormActions(state, tag)
        }
    }
}
