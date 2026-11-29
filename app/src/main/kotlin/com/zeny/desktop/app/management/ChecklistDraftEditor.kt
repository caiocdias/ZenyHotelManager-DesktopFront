package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.sdk.model.ChecklistItemDto

private val UNIT_TYPES = setOf(ChecklistItemDto.Type.QUANTITY, ChecklistItemDto.Type.NUMBER)
private val CHOICE_TYPES = setOf(ChecklistItemDto.Type.SINGLE_CHOICE, ChecklistItemDto.Type.MULTI_CHOICE)

/**
 * O editor do rascunho do modelo: nome, contexto (escolhido na criação, só lido depois), seções com itens e opções, e
 * a aplicabilidade, as condições e as ações lidas só para leitura. Cada gesto chama o [ChecklistDraft] do [state];
 * recusa local (item citado) vira o aviso do editor.
 */
@Composable
internal fun ChecklistDraftEditor(
    state: ChecklistTemplatesState,
    tag: String,
    enabled: Boolean,
) {
    val draft = state.draft
    val errors = state.fieldErrors
    RegistryField(tag, "name", ChecklistConfigText.NAME, draft.name, errors["name"], enabled) { draft.name = it }
    ContextChoice(state, tag, enabled)
    ReadOnlySummary(state, tag)
    state.editorMessage?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-editor-message"))
    }
    if (draft.sections.isEmpty()) Text(ChecklistConfigText.EMPTY_SECTIONS)
    draft.sections.forEachIndexed { s, section ->
        HorizontalDivider()
        SectionEditor(state, tag, enabled, s, section)
    }
    OutlinedButton(
        onClick = draft::addSection,
        enabled = enabled,
        modifier = Modifier.testTag("$tag-section-add"),
    ) { Text(ChecklistConfigText.SECTION_ADD) }
    state.problems.forEachIndexed { at, problem ->
        Text(
            located(problem),
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("$tag-problem-$at"),
        )
    }
}

/** "Seção 2, item 3: mensagem" (de 1) para o problema do rascunho; sem local, só a mensagem. */
internal fun located(problem: DraftProblem): String {
    val section = problem.sectionIndex?.let { "Seção ${it + 1}" }
    val item = problem.itemIndex?.let { "item ${it + 1}" }
    val place = listOfNotNull(section, item).joinToString(", ")
    return if (place.isEmpty()) problem.message else "$place: ${problem.message}"
}

@Composable
private fun ContextChoice(
    state: ChecklistTemplatesState,
    tag: String,
    enabled: Boolean,
) {
    if (state.readTemplate != null) {
        Text(
            "${ChecklistConfigText.CONTEXT}: ${state.readContextLabel}. ${ChecklistConfigText.CONTEXT_FIXED}",
            modifier = Modifier.testTag("$tag-context-fixed"),
        )
        return
    }
    Text(ChecklistConfigText.CONTEXT)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.offeredContexts.forEach {
            FilterChip(
                selected = state.contextChoice == it,
                onClick = { state.chooseContext(it) },
                label = { Text(ChecklistConfigText.context(it.value)) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-context-${it.name}"),
            )
        }
    }
}

@Composable
private fun ReadOnlySummary(
    state: ChecklistTemplatesState,
    tag: String,
) {
    if (state.readTemplate == null) return
    val summary = state.applicabilitySummary()
    Text(ChecklistConfigText.APPLICABILITY, style = MaterialTheme.typography.titleSmall)
    if (summary.isEmpty()) {
        Text(ChecklistConfigText.APPLICABILITY_GENERAL, modifier = Modifier.testTag("$tag-applicability-0"))
    }
    summary.forEachIndexed { at, line -> Text(line, modifier = Modifier.testTag("$tag-applicability-$at")) }
}

@Composable
private fun SectionEditor(
    state: ChecklistTemplatesState,
    tag: String,
    enabled: Boolean,
    s: Int,
    section: DraftSection,
) {
    val draft = state.draft
    Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RegistryField(
            tag,
            "section-title-$s",
            ChecklistConfigText.SECTION_TITLE,
            section.title,
            null,
            enabled,
        ) { draft.setSectionTitle(s, it) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniButton(tag, "section-up-$s", ChecklistConfigText.MOVE_UP, enabled) { draft.moveSection(s, up = true) }
            MiniButton(tag, "section-down-$s", ChecklistConfigText.MOVE_DOWN, enabled) {
                draft.moveSection(s, up = false)
            }
            MiniButton(tag, "section-remove-$s", ChecklistConfigText.SECTION_REMOVE, enabled) {
                state.edited(draft.removeSection(s))
            }
        }
        if (section.items.isEmpty()) Text(ChecklistConfigText.EMPTY_ITEMS)
        section.items.forEachIndexed { i, item -> ItemEditor(state, tag, enabled, s, i, item) }
        MiniButton(tag, "item-add-$s", ChecklistConfigText.ITEM_ADD, enabled) { draft.addItem(s) }
    }
}

@Suppress("LongParameterList") // o estado, a tag, a permissão e a posição do item
@Composable
private fun ItemEditor(
    state: ChecklistTemplatesState,
    tag: String,
    enabled: Boolean,
    s: Int,
    i: Int,
    item: DraftItem,
) {
    val draft = state.draft
    Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RegistryField(tag, "item-label-$s-$i", ChecklistConfigText.ITEM_LABEL, item.label, null, enabled) {
            draft.setItemLabel(s, i, it)
        }
        Text(ChecklistConfigText.ITEM_TYPE)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChecklistItemDto.Type.entries.forEach {
                FilterChip(
                    selected = item.type == it,
                    onClick = { state.edited(draft.setItemType(s, i, it)) },
                    label = { Text(ChecklistConfigText.itemType(it.value)) },
                    enabled = enabled,
                    modifier = Modifier.testTag("$tag-item-type-$s-$i-${it.name}"),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = item.required,
                onCheckedChange = { draft.setRequired(s, i, it) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-item-required-$s-$i"),
            )
            Text(ChecklistConfigText.ITEM_REQUIRED)
        }
        if (item.type in UNIT_TYPES) {
            RegistryField(tag, "item-unit-$s-$i", ChecklistConfigText.ITEM_UNIT, item.unit, null, enabled) {
                draft.setUnit(s, i, it)
            }
        }
        if (item.type in CHOICE_TYPES) OptionsEditor(state, tag, enabled, s, i, item)
        state.conditionText(item)?.let { Text(it, modifier = Modifier.testTag("$tag-item-condition-$s-$i")) }
        state.actionsText(item)?.let { Text(it, modifier = Modifier.testTag("$tag-item-actions-$s-$i")) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniButton(tag, "item-up-$s-$i", ChecklistConfigText.MOVE_UP, enabled) { draft.moveItem(s, i, up = true) }
            MiniButton(tag, "item-down-$s-$i", ChecklistConfigText.MOVE_DOWN, enabled) {
                draft.moveItem(s, i, up = false)
            }
            MiniButton(tag, "item-remove-$s-$i", ChecklistConfigText.ITEM_REMOVE, enabled) {
                state.edited(draft.removeItem(s, i))
            }
        }
    }
}

@Suppress("LongParameterList") // o estado, a tag, a permissão e a posição do item
@Composable
private fun OptionsEditor(
    state: ChecklistTemplatesState,
    tag: String,
    enabled: Boolean,
    s: Int,
    i: Int,
    item: DraftItem,
) {
    val draft = state.draft
    item.options.forEachIndexed { o, option ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            RegistryField(tag, "option-label-$s-$i-$o", ChecklistConfigText.OPTION_LABEL, option.label, null, enabled) {
                draft.setOptionLabel(s, i, o, it)
            }
            MiniButton(tag, "option-remove-$s-$i-$o", ChecklistConfigText.OPTION_REMOVE, enabled) {
                state.edited(draft.removeOption(s, i, o))
            }
        }
    }
    MiniButton(tag, "option-add-$s-$i", ChecklistConfigText.OPTION_ADD, enabled) { draft.addOption(s, i) }
}

@Composable
private fun MiniButton(
    tag: String,
    name: String,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.testTag("$tag-$name")) { Text(label) }
}
