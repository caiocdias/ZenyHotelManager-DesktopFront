package com.zeny.desktop.app.guests

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.reception.GUEST_DOCUMENT_TYPES
import com.zeny.desktop.design.feedback.EmptyState
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.sdk.model.GuestResponse

private val NUMBER_WIDTH = 260.dp
private val COUNTRY_WIDTH = 140.dp

/**
 * A área Hóspedes: a busca por nome ou por documento e a lista de resultados, só com o número mascarado. Abrir um
 * resultado abre o perfil ([GuestProfileDialog]); ao fechar um perfil salvo, a última busca é refeita, para a linha
 * mostrar o nome e o VIP novos. Não há "Novo hóspede": o cadastro continua no seletor da Recepção. As peças de arquivo
 * ([files]) e a aprovação de superior ([approvals]) seguem para o perfil, para as abas Anexos e Direitos do titular.
 * Com `guests.profiles.read`, "Duplicados" abre a lista de pares
 * ([GuestDuplicatesDialog]); ao fechá-la depois de uma mesclagem, a busca é refeita (o absorvido some dela). Com
 * [companies] (a aba só existe com `guests.companies.read`), a área ganha as abas "Hóspedes" e "Empresas". Sem [search]
 * (a sessão só tem `guests.companies.read`, como o papel Comercial e Eventos), só a aba Empresas existe e a área abre
 * nela; nada de hóspedes é chamado.
 */
@Composable
@Suppress("LongParameterList") // a busca, a porta, as permissões e as três peças opcionais da área
internal fun GuestsScreen(
    search: GuestSearchState?,
    source: GuestSource,
    permissions: Set<String>,
    files: GuestFileTools? = null,
    approvals: GuestApprovals? = null,
    companies: CompanyArea? = null,
) {
    var opened by remember(search) { mutableStateOf<String?>(null) }
    var duplicates by remember(search) { mutableStateOf(false) }
    var onCompanies by remember(search) { mutableStateOf(false) }
    val showCompanies = companies != null && (onCompanies || search == null)
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (companies == null) {
            Text("Hóspedes", style = MaterialTheme.typography.titleLarge)
        } else {
            AreaTabs(showCompanies, search != null) { onCompanies = it }
        }
        if (showCompanies && companies != null) {
            CompaniesScreen(companies.search, companies.source, permissions)
        } else if (search != null) {
            if (GuestDuplicatesState.offered(permissions)) {
                OutlinedButton(
                    onClick = { duplicates = true },
                    modifier = Modifier.testTag("guest-duplicates-open"),
                ) { Text(GuestText.DUPLICATES) }
            }
            NameSearch(search)
            DocumentSearch(search)
            search.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Results(search) { opened = it }
        }
    }
    opened?.let {
        GuestProfileDialog(
            source,
            it,
            permissions,
            onClosedAfterSave = { search?.refresh() },
            files = files,
            approvals = approvals,
        ) { opened = null }
    }
    if (duplicates) {
        GuestDuplicatesDialog(source, permissions) { searchIsStale ->
            duplicates = false
            if (searchIsStale) search?.refresh()
        }
    }
}

/** A busca e a porta da aba Empresas, que a casca monta só com `guests.companies.read` e a porta na conexão. */
internal class CompanyArea(
    val search: CompanySearchState,
    val source: CompanySource,
)

@Composable
private fun AreaTabs(
    onCompanies: Boolean,
    withGuests: Boolean,
    select: (Boolean) -> Unit,
) {
    PrimaryTabRow(selectedTabIndex = if (onCompanies && withGuests) 1 else 0) {
        if (withGuests) {
            Tab(
                selected = !onCompanies,
                onClick = { select(false) },
                text = { Text(CompanyText.TAB_GUESTS) },
                modifier = Modifier.testTag("guests-tab-guests"),
            )
        }
        Tab(
            selected = onCompanies,
            onClick = { select(true) },
            text = { Text(CompanyText.TAB_COMPANIES) },
            modifier = Modifier.testTag("guests-tab-companies"),
        )
    }
}

@Composable
private fun NameSearch(search: GuestSearchState) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = search.name,
            onValueChange = { search.name = it },
            label = { Text("Nome") },
            singleLine = true,
            isError = search.nameHint != null,
            supportingText = search.nameHint?.let { hint -> { Text(hint) } },
            modifier = Modifier.weight(1f).testTag("guest-search-name"),
        )
        Button(
            onClick = search::searchByName,
            enabled = search.canSearch,
            modifier = Modifier.testTag("guest-search-name-submit"),
        ) { Text("Buscar") }
    }
}

@Composable
private fun DocumentSearch(search: GuestSearchState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GUEST_DOCUMENT_TYPES.forEach { type ->
                FilterChip(
                    selected = search.documentType == type,
                    onClick = { search.documentType = type },
                    label = { Text(GuestText.documentType(type)) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = search.documentNumber,
                onValueChange = { search.documentNumber = it },
                label = { Text("Número do documento") },
                singleLine = true,
                isError = search.numberError != null,
                supportingText = search.numberError?.let { message -> { Text(message) } },
                modifier = Modifier.width(NUMBER_WIDTH).testTag("guest-search-number"),
            )
            OutlinedTextField(
                value = search.issuingCountry,
                onValueChange = { search.issuingCountry = it },
                label = { Text("País emissor") },
                singleLine = true,
                isError = search.countryError != null,
                supportingText = search.countryError?.let { message -> { Text(message) } },
                modifier = Modifier.width(COUNTRY_WIDTH).testTag("guest-search-country"),
            )
            Button(
                onClick = search::searchByDocument,
                enabled = search.canSearch,
                modifier = Modifier.testTag("guest-search-document-submit"),
            ) { Text("Buscar por documento") }
        }
    }
}

@Composable
private fun Results(
    search: GuestSearchState,
    onOpen: (String) -> Unit,
) {
    when {
        search.searching && search.results.isEmpty() -> {
            LoadingState()
        }

        search.searched && search.results.isEmpty() -> {
            EmptyState(GuestText.NO_RESULTS)
        }

        else -> {
            LazyColumn(Modifier.fillMaxWidth()) {
                items(search.results, key = { it.id }) { row ->
                    ResultRow(row) { onOpen(row.id) }
                    HorizontalDivider()
                }
                if (search.hasMore) {
                    item {
                        OutlinedButton(
                            onClick = search::loadMore,
                            enabled = !search.searching,
                            modifier = Modifier.padding(8.dp).testTag("guest-search-more"),
                        ) { Text("Carregar mais") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(
    row: GuestRow,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(12.dp)
            .testTag("guest-row-${row.id}"),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(row.name, Modifier.weight(2f))
        Text(row.documents.ifEmpty { GuestText.NOT_FILLED }, Modifier.weight(2f))
        val marks = listOfNotNull("VIP".takeIf { row.vip }, statusMark(row.status))
        Text(marks.joinToString(" · "), Modifier.weight(1f))
    }
}

private fun statusMark(status: GuestResponse.Status): String? =
    GuestText.status(status).takeIf { status != GuestResponse.Status.ACTIVE }
