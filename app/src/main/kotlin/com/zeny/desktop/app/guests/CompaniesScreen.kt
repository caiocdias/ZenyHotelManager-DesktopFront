package com.zeny.desktop.app.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.LoadingState

private val CNPJ_WIDTH = 260.dp

/** Um pedido de abrir o diálogo: [id] nulo é o cadastro. */
private class Target(
    val id: String?,
)

/**
 * A aba Empresas: a busca por nome, por CNPJ e por situação, a lista em páginas e, com `guests.companies.manage`,
 * "Nova empresa" e "Editar" (diálogo). Depois de gravar, a busca se refaz; se a empresa sumiu durante a edição, a lista
 * se refaz e a mensagem aparece no quadro. A primeira busca ("Ativas") roda ao abrir a aba.
 */
@Composable
internal fun CompaniesScreen(
    search: CompanySearchState,
    source: CompanySource,
    permissions: Set<String>,
) {
    var target by remember(search) { mutableStateOf<Target?>(null) }
    val manages = CompanyFormState.manages(permissions)
    LaunchedEffect(search) { search.start() }
    Column(Modifier.fillMaxSize().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Filters(search)
            if (manages) {
                Button(onClick = { target = Target(null) }, modifier = Modifier.testTag("company-new")) {
                    Text(CompanyText.NEW)
                }
            }
        }
        Fields(search)
        search.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        search.notice?.let { Text(it, modifier = Modifier.testTag("company-notice")) }
        Results(search, manages) { target = Target(it) }
    }
    target?.let {
        CompanyDialog(
            source,
            it.id,
            permissions,
            onChanged = { changed -> if (it.id == null) search.showCreated(changed) else search.refresh() },
            onGone = { message ->
                search.refresh()
                search.showNotice(message)
            },
        ) { target = null }
    }
}

@Composable
private fun Filters(search: CompanySearchState) {
    CompanyFilter.entries.forEach { filter ->
        FilterChip(
            selected = search.filter == filter,
            onClick = { search.selectFilter(filter) },
            enabled = search.canSearch,
            label = { Text(filter.label) },
            modifier = Modifier.testTag("company-filter-${filter.name.lowercase()}"),
        )
    }
}

@Composable
private fun Fields(search: CompanySearchState) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = search.name,
            onValueChange = { search.name = it },
            label = { Text("Nome") },
            singleLine = true,
            modifier = Modifier.weight(1f).testTag("company-search-name"),
        )
        OutlinedTextField(
            value = search.cnpj,
            onValueChange = { search.cnpj = it },
            label = { Text("CNPJ") },
            singleLine = true,
            isError = search.cnpjError != null,
            supportingText = search.cnpjError?.let { message -> { Text(message) } },
            modifier = Modifier.width(CNPJ_WIDTH).testTag("company-search-cnpj"),
        )
        Button(
            onClick = search::search,
            enabled = search.canSearch,
            modifier = Modifier.padding(top = 8.dp).testTag("company-search-submit"),
        ) { Text("Buscar") }
    }
}

@Composable
private fun Results(
    search: CompanySearchState,
    manages: Boolean,
    onEdit: (String) -> Unit,
) {
    when {
        search.searching && search.results.isEmpty() -> {
            LoadingState()
        }

        search.searched && search.results.isEmpty() -> {
            EmptyState(CompanyText.NO_RESULTS)
        }

        else -> {
            LazyColumn(Modifier.fillMaxWidth()) {
                itemsIndexed(search.results, key = { _, row -> row.id }) { index, row ->
                    ResultRow(row, index, manages) { onEdit(row.id) }
                    HorizontalDivider()
                }
                if (search.hasMore) {
                    item {
                        OutlinedButton(
                            onClick = search::loadMore,
                            enabled = !search.searching,
                            modifier = Modifier.padding(8.dp).testTag("company-search-more"),
                        ) { Text("Carregar mais") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(
    row: CompanyRow,
    index: Int,
    manages: Boolean,
    onEdit: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(12.dp).testTag("company-result-$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(row.name, Modifier.weight(2f))
        Text(row.cnpj, Modifier.weight(2f))
        Text(CompanyText.INACTIVE.takeIf { !row.active }.orEmpty(), Modifier.weight(1f))
        if (manages) {
            OutlinedButton(onClick = onEdit, modifier = Modifier.testTag("company-edit-$index")) {
                Text(CompanyText.EDIT)
            }
        }
    }
}
