package com.zeny.desktop.app.folio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.management.FinanceText
import com.zeny.desktop.core.facade.RevenueGroup
import com.zeny.desktop.design.input.DateField

private val ROUTING_DIALOG_WIDTH = 640.dp

/**
 * "Roteamento": a lista das regras da conta (destino pelo número, critério, período e situação, com "Alterar" e
 * "Desativar"/"Reativar" e "Nova regra" só para quem pode alterar) ou, com o [RoutingState.form] aberto, o formulário
 * da regra. Nenhum id aparece.
 */
@Composable
internal fun RoutingDialog(
    state: RoutingState,
    onLeave: () -> Unit,
) {
    val form = state.form
    AlertDialog(
        onDismissRequest = { if (form == null) onLeave() else state.dismissForm() },
        modifier = Modifier.widthIn(max = ROUTING_DIALOG_WIDTH).testTag("routing-dialog"),
        title = { Text(RoutingText.TITLE) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (form == null) RuleList(state) else RuleForm(form)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (form == null) {
                    OutlinedButton(onClick = onLeave, modifier = Modifier.testTag("routing-back")) { Text("Fechar") }
                    if (state.canManage) {
                        Button(
                            onClick = state::startCreate,
                            enabled = !state.busy && !state.loading,
                            modifier = Modifier.testTag("routing-create"),
                        ) { Text("Nova regra") }
                    }
                } else {
                    OutlinedButton(
                        onClick = state::dismissForm,
                        enabled = !form.busy,
                        modifier = Modifier.testTag("routing-form-back"),
                    ) { Text("Voltar") }
                    Button(
                        onClick = form::submit,
                        enabled = form.canSubmit,
                        modifier = Modifier.testTag("routing-submit"),
                    ) { Text(if (form.unconfirmed) "Tentar de novo" else "Salvar regra") }
                }
            }
        },
    )
}

@Composable
private fun RuleList(state: RoutingState) {
    state.readOnlyHint?.let { Text(it, modifier = Modifier.testTag("routing-hint")) }
    if (state.loading) Text("Carregando…")
    state.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("routing-error"))
        OutlinedButton(onClick = state::reload, modifier = Modifier.testTag("routing-retry")) { Text("Tentar de novo") }
    }
    state.notice?.let { Text(it, modifier = Modifier.testTag("routing-notice")) }
    if (!state.loading && state.error == null && state.rows.isEmpty()) Text(RoutingText.NO_RULES)
    state.rows.forEachIndexed { index, row ->
        Column(Modifier.fillMaxWidth()) {
            Text(
                "Destino: ${row.target}\n${row.criterion} · ${row.period} · ${row.status}",
                modifier = Modifier.testTag("routing-row-$index"),
            )
            if (state.canManage) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { state.startEdit(row.id) },
                        enabled = !state.busy,
                        modifier = Modifier.testTag("routing-edit-$index"),
                    ) { Text("Alterar") }
                    OutlinedButton(
                        onClick = { state.toggle(row.id) },
                        enabled = !state.busy,
                        modifier = Modifier.testTag("routing-toggle-$index"),
                    ) { Text(if (row.active) "Desativar" else "Reativar") }
                }
            }
        }
    }
}

@Composable
private fun RuleForm(form: RoutingFormState) {
    Column(Modifier.testTag("routing-form"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (form.loading) Text("Carregando…")
        TargetChoice(form)
        CriterionChoice(form)
        DateField(
            value = form.startsOnText,
            onValueChange = { form.startsOnText = it },
            label = "Início (dd/mm/aaaa)",
            error = form.startsOnError,
            modifier = Modifier.fillMaxWidth().testTag("routing-starts"),
            enabled = !form.busy,
        )
        DateField(
            value = form.endsOnText,
            onValueChange = { form.endsOnText = it },
            label = "Fim (vazio: sem fim)",
            error = form.endsOnError,
            modifier = Modifier.fillMaxWidth().testTag("routing-ends"),
            enabled = !form.busy,
        )
        if (form.busy) Text("Enviando…")
        form.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("routing-message"))
        }
    }
}

@Composable
private fun TargetChoice(form: RoutingFormState) {
    Text("Conta de destino", style = MaterialTheme.typography.labelLarge)
    form.target?.let { Text("Escolhida: ${it.number}", modifier = Modifier.testTag("routing-target")) }
    form.targetsError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("routing-targets-error"))
        OutlinedButton(onClick = form::retryTargets, modifier = Modifier.testTag("routing-targets-retry")) {
            Text("Tentar de novo")
        }
    }
    if (form.targets.isEmpty() && !form.loading && form.targetsError == null) Text(RoutingText.NO_TARGETS)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        form.targets.forEachIndexed { index, option ->
            FilterChip(
                selected = form.target?.id == option.id,
                onClick = { form.chooseTarget(option) },
                label = { Text(option.number) },
                modifier = Modifier.testTag("routing-target-$index"),
            )
        }
    }
    CompanyFolio(form)
}

/** "Abrir conta da empresa": a busca e as empresas ativas; sem a permissão de empresas, diz por quê. */
@Composable
private fun CompanyFolio(form: RoutingFormState) {
    val companies = form.companies
    if (companies == null) {
        form.openHint?.let { Text(it, modifier = Modifier.testTag("routing-open-hint")) }
        return
    }
    Text("Abrir conta da empresa", style = MaterialTheme.typography.labelLarge)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = companies.query,
            onValueChange = { companies.query = it },
            label = { Text("Buscar empresa pelo nome") },
            singleLine = true,
            modifier = Modifier.weight(1f).testTag("routing-company-search"),
        )
        OutlinedButton(onClick = companies::search, modifier = Modifier.testTag("routing-company-search-submit")) {
            Text("Buscar")
        }
    }
    form.openedNotice?.let { Text(it, modifier = Modifier.testTag("routing-opened")) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        companies.rows.forEachIndexed { index, company ->
            OutlinedButton(
                onClick = { form.openCompanyFolio(company) },
                enabled = form.canOpenFor(company),
                modifier = Modifier.testTag("routing-open-company-$index"),
            ) { Text(if (form.openRetry?.id == company.id) "Tentar de novo: ${company.name}" else company.name) }
        }
    }
    if (companies.loaded && companies.rows.isEmpty()) Text(FolioText.NO_COMPANIES)
    companies.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun CriterionChoice(form: RoutingFormState) {
    Text("Quais lançamentos (um grupo de receita ou códigos)", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RevenueGroup.entries.forEach { group ->
            FilterChip(
                selected = form.group == group,
                onClick = { form.chooseGroup(if (form.group == group) null else group) },
                label = { Text(FinanceText.revenueGroup(group)) },
                modifier = Modifier.testTag("routing-group-${group.value}"),
            )
        }
    }
    form.codesHint?.let { Text(it, modifier = Modifier.testTag("routing-codes-hint")) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        form.codes.forEachIndexed { index, code ->
            FilterChip(
                selected = code.id in form.selectedCodes,
                onClick = { form.toggleCode(code.id) },
                label = { Text(code.label) },
                modifier = Modifier.testTag("routing-code-$index"),
            )
        }
    }
}
