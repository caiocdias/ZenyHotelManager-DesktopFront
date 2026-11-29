package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.sdk.model.CleaningTypeResponse
import de.quati.kotlin.util.Option

private val TYPE_TEXTS =
    RegistryListTexts("cleaning-types", HousekeepingConfigText.TYPE_NEW, HousekeepingConfigText.TYPE_READ_ONLY)

/** A aba "Tipos de limpeza": a lista com a chave, a prioridade e os créditos, e o formulário do tipo. */
@Composable
fun CleaningTypesScreen(state: CleaningTypesState) {
    RegistryListScreen(
        state = state,
        texts = TYPE_TEXTS,
        rowText = { "${it.code} · ${it.name}" },
        rowDetail = { typeSummary(state, it) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = TYPE_TEXTS.tag
            val enabled = !state.opening && !state.saving
            val errors = state.fieldErrors
            if (state.keyLabel.isNotEmpty()) {
                Text(
                    "${HousekeepingConfigText.KEY}: ${state.keyLabel}",
                    modifier = Modifier.testTag("$tag-key"),
                )
            }
            RegistryField(tag, "code", HousekeepingConfigText.CODE_FIELD, state.code, errors["code"], enabled) {
                state.code = it.uppercase()
            }
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, errors["name"], enabled) { state.name = it }
            RegistryField(
                tag,
                "defaultPriority",
                HousekeepingConfigText.PRIORITY,
                state.priority,
                errors["defaultPriority"],
                enabled,
            ) { state.priority = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = state.requiresInspection,
                    onCheckedChange = { state.requiresInspection = it },
                    enabled = enabled,
                    modifier = Modifier.testTag("$tag-requiresInspection"),
                )
                Text(HousekeepingConfigText.REQUIRES_INSPECTION)
            }
            RegistryField(
                tag,
                "linenChangeEveryNights",
                HousekeepingConfigText.LINEN,
                state.linenChange,
                errors["linenChangeEveryNights"],
                enabled,
            ) { state.linenChange = it }
            TemplateChoice(state, tag, enabled)
            CreditRows(state, tag, enabled)
            RegistryFormActions(state, tag)
        }
    }
}

/** O vínculo do modelo: "Sem modelo" e os modelos publicados; sem a leitura dos modelos, só o aviso. */
@Composable
private fun TemplateChoice(
    state: CleaningTypesState,
    tag: String,
    enabled: Boolean,
) {
    Text(HousekeepingConfigText.TEMPLATE)
    if (!state.canChooseTemplate) {
        Text(HousekeepingConfigText.TEMPLATE_NO_READ, modifier = Modifier.testTag("$tag-template-no-read"))
        return
    }
    val current = state.templateId
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
            selected = current == null,
            onClick = { state.chooseTemplate(null) },
            label = { Text(HousekeepingConfigText.TEMPLATE_NONE) },
            enabled = enabled,
            modifier = Modifier.testTag("$tag-template-none"),
        )
        state.templates.forEach {
            val id = it.id.toString()
            FilterChip(
                selected = current == id,
                onClick = { state.chooseTemplate(id) },
                label = { Text(it.name) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-template-$id"),
            )
        }
        if (current != null && state.templates.none { it.id.toString() == current }) {
            FilterChip(
                selected = true,
                onClick = {},
                label = { Text(HousekeepingConfigText.TEMPLATE_UNLISTED) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-template-unlisted"),
            )
        }
    }
    if (!state.templatesRead) {
        Text(HousekeepingConfigText.TEMPLATES_UNAVAILABLE, modifier = Modifier.testTag("$tag-templates-unavailable"))
    } else if (state.templates.isEmpty()) {
        Text(HousekeepingConfigText.TEMPLATE_NO_OPTIONS)
    }
}

/** As linhas de crédito: o tipo de UH, o valor e "Remover"; "Adicionar crédito" abre uma linha nova. */
@Composable
private fun CreditRows(
    state: CleaningTypesState,
    tag: String,
    enabled: Boolean,
) {
    Text(HousekeepingConfigText.CREDITS)
    state.creditRows.forEachIndexed { index, row ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.offeredRoomTypes.forEach {
                    val id = it.id.toString()
                    FilterChip(
                        selected = row.roomTypeId == id,
                        onClick = { state.chooseCreditRoomType(index, id) },
                        label = { Text(it.name) },
                        enabled = enabled,
                        modifier = Modifier.testTag("$tag-credit-type-$index-$id"),
                    )
                }
            }
            RegistryField(
                tag,
                "credit-value-$index",
                HousekeepingConfigText.CREDIT_VALUE,
                row.credits,
                null,
                enabled,
            ) { state.typeCredit(index, it) }
            OutlinedButton(
                onClick = { state.removeCreditRow(index) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-credit-remove-$index"),
            ) { Text(HousekeepingConfigText.CREDIT_REMOVE) }
        }
    }
    state.fieldErrors["credits"]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error-credits"))
    }
    OutlinedButton(
        onClick = state::addCreditRow,
        enabled = enabled,
        modifier = Modifier.testTag("$tag-credit-add"),
    ) { Text(HousekeepingConfigText.CREDIT_ADD) }
    Text(
        state.creditsNote.ifEmpty { HousekeepingConfigText.CREDITS_KEPT },
        modifier = Modifier.testTag("$tag-credits-note"),
    )
}

/** "Saída · prioridade 3 · exige inspeção · 2 créditos"; com o aviso dos tipos de UH sem crédito, pelo nome. */
private fun typeSummary(
    state: CleaningTypesState,
    type: CleaningTypeResponse,
): String {
    val parts =
        mutableListOf(
            HousekeepingConfigText.cleaningKey(
                (type.key as? Option.Some)?.value,
            ),
            "${HousekeepingConfigText.PRIORITY_SHORT} ${type.defaultPriority}",
        )
    if (type.requiresInspection) parts += HousekeepingConfigText.INSPECTION_SHORT
    parts += "${type.credits.size} ${HousekeepingConfigText.CREDITS_SHORT}"
    val missing = state.missingCreditNames(type)
    if (missing.isNotEmpty()) parts += "${HousekeepingConfigText.MISSING_CREDITS}: ${missing.joinToString(", ")}"
    return parts.filter { it.isNotEmpty() }.joinToString(" · ")
}
