@file:Suppress("TooManyFunctions") // detekt: uma composição por tipo de item, a foto e a observação

package com.zeny.desktop.app.checklists

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.ChecklistCheck
import com.zeny.desktop.sdk.model.ChecklistItemDto
import de.quati.kotlin.util.Option

private val PHOTO_MAX_HEIGHT = 240.dp

/**
 * O formulário de respostas do [state], por seção e só com os itens visíveis: a marcação ("OK", "Não OK", "Não
 * se aplica"), a quantidade e o número, o texto, a escolha (uma ou várias), a foto ("Escolher foto", "Trocar foto",
 * "Remover foto", "Tentar de novo") e a "Observação" com o aviso de dado de hóspede. A recusa de cada item fica
 * embaixo dele, e o aviso do formulário no fim. Com [readOnly], só mostra as respostas, com a foto pelo download.
 * Não rola: quem o usa o põe numa área com rolagem.
 */
@Composable
fun ChecklistAnswersForm(
    state: ChecklistAnswersState,
    readOnly: Boolean = false,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        var section: String? = null
        for (item in state.items) {
            if (!item.visible) continue
            if (item.section != section) {
                section = item.section
                Text(item.section, style = MaterialTheme.typography.titleMedium)
            }
            key(item.key) { ItemBlock(state, item, readOnly) }
        }
        state.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("checklist-form-message"))
        }
    }
}

@Composable
private fun ItemBlock(
    state: ChecklistAnswersState,
    item: ChecklistItemState,
    readOnly: Boolean,
) {
    Column(
        Modifier.fillMaxWidth().testTag("checklist-item-${item.key}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val label = item.definition.label
        Text(if (item.definition.required) "$label *" else label, style = MaterialTheme.typography.titleSmall)
        if (readOnly) ReadOnlyAnswer(item) else Editor(state, item)
        item.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error-${item.key}"))
        }
        if (readOnly) ReadOnlyNote(item) else NoteField(state, item)
    }
}

@Composable
private fun Editor(
    state: ChecklistAnswersState,
    item: ChecklistItemState,
) {
    when (item.type) {
        ChecklistItemDto.Type.CHECK -> CheckEditor(state, item)
        ChecklistItemDto.Type.QUANTITY, ChecklistItemDto.Type.NUMBER -> NumberEditor(state, item)
        ChecklistItemDto.Type.TEXT -> TextEditor(state, item)
        ChecklistItemDto.Type.SINGLE_CHOICE, ChecklistItemDto.Type.MULTI_CHOICE -> ChoiceEditor(state, item)
        ChecklistItemDto.Type.PHOTO -> PhotoEditor(state, item)
    }
}

@Composable
private fun CheckEditor(
    state: ChecklistAnswersState,
    item: ChecklistItemState,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ChecklistCheck.entries.forEach { value ->
            val selected = item.check == value
            FilterChip(
                selected = selected,
                onClick = { state.setCheck(item.key, if (selected) null else value) },
                label = { Text(ChecklistText.check(value)) },
                modifier = Modifier.testTag("checklist-check-${item.key}-${value.name}"),
            )
        }
    }
}

@Composable
private fun NumberEditor(
    state: ChecklistAnswersState,
    item: ChecklistItemState,
) {
    val unit = item.definition.unit.orNull()
    OutlinedTextField(
        value = item.input,
        onValueChange = { state.setInput(item.key, it) },
        label = { Text(ChecklistText.ANSWER) },
        suffix = unit?.let { { Text(it) } },
        singleLine = true,
        isError = item.error != null,
        modifier = Modifier.fillMaxWidth().testTag("checklist-number-${item.key}"),
    )
}

@Composable
private fun TextEditor(
    state: ChecklistAnswersState,
    item: ChecklistItemState,
) {
    OutlinedTextField(
        value = item.input,
        onValueChange = { state.setInput(item.key, it) },
        label = { Text(ChecklistText.ANSWER) },
        isError = item.error != null,
        modifier = Modifier.fillMaxWidth().testTag("checklist-text-${item.key}"),
    )
}

@Composable
private fun ChoiceEditor(
    state: ChecklistAnswersState,
    item: ChecklistItemState,
) {
    val single = item.type == ChecklistItemDto.Type.SINGLE_CHOICE
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        item.definition.options.forEach { option ->
            val selected = if (single) item.choice == option.value else option.value in item.choices
            FilterChip(
                selected = selected,
                onClick = {
                    if (single) {
                        state.setChoice(item.key, if (selected) null else option.value)
                    } else {
                        state.toggleChoice(item.key, option.value)
                    }
                },
                label = { Text(option.label) },
                modifier = Modifier.testTag("checklist-choice-${item.key}-${option.value}"),
            )
        }
    }
}

@Composable
private fun PhotoEditor(
    state: ChecklistAnswersState,
    item: ChecklistItemState,
) {
    PhotoView(item)
    item.warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (item.sending) Text(ChecklistText.PHOTO_SENDING)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val answered = item.photoFileId != null || item.photoMissing
        OutlinedButton(
            onClick = { state.choosePhoto(item.key) },
            enabled = !state.uploading,
            modifier = Modifier.testTag("checklist-photo-${item.key}"),
        ) { Text(if (answered) ChecklistText.CHANGE_PHOTO else ChecklistText.CHOOSE_PHOTO) }
        if (item.canRetryPhoto) {
            OutlinedButton(
                onClick = { state.retryPhoto(item.key) },
                enabled = !state.uploading,
                modifier = Modifier.testTag("checklist-photo-retry-${item.key}"),
            ) { Text(ChecklistText.RETRY) }
        }
        if (answered) {
            OutlinedButton(
                onClick = { state.removePhoto(item.key) },
                enabled = !item.sending,
                modifier = Modifier.testTag("checklist-photo-remove-${item.key}"),
            ) { Text(ChecklistText.REMOVE_PHOTO) }
        }
    }
}

/** A foto baixada, ou o porquê de não estar (do aparelho, ainda não chegou; ou não abriu). */
@Composable
private fun PhotoView(item: ChecklistItemState) {
    item.image?.let {
        Image(
            bitmap = it,
            contentDescription = item.definition.label,
            modifier = Modifier.heightIn(max = PHOTO_MAX_HEIGHT).testTag("checklist-photo-image-${item.key}"),
        )
    }
    item.photoMessage?.let { Text(it, modifier = Modifier.testTag("checklist-photo-message-${item.key}")) }
}

@Composable
private fun NoteField(
    state: ChecklistAnswersState,
    item: ChecklistItemState,
) {
    OutlinedTextField(
        value = item.note,
        onValueChange = { state.setNote(item.key, it) },
        label = { Text(ChecklistText.NOTE) },
        supportingText = {
            Column {
                Text(ChecklistText.NOTE_WARNING)
                Text(ChecklistText.noteCount(item.note.length))
            }
        },
        modifier = Modifier.fillMaxWidth().testTag("checklist-note-${item.key}"),
    )
}

@Composable
private fun ReadOnlyAnswer(item: ChecklistItemState) {
    if (item.type == ChecklistItemDto.Type.PHOTO) {
        PhotoView(item)
        if (item.photoFileId == null && !item.photoMissing) Text(ChecklistText.NO_ANSWER)
        return
    }
    Text(answerText(item) ?: ChecklistText.NO_ANSWER, modifier = Modifier.testTag("checklist-answer-${item.key}"))
}

@Composable
private fun ReadOnlyNote(item: ChecklistItemState) {
    item.note
        .trim()
        .takeIf { it.isNotEmpty() }
        ?.let { Text("${ChecklistText.NOTE}: $it") }
}

/**
 * A resposta em texto de pessoa: a marcação, o número com a unidade, o texto ou os rótulos das opções. Um valor de
 * escolha fora das opções do modelo não aparece (nunca o valor cru).
 */
private fun answerText(item: ChecklistItemState): String? {
    val labels = item.definition.options.associate { it.value to it.label }
    return when (item.type) {
        ChecklistItemDto.Type.CHECK -> item.check?.let(ChecklistText::check)
        ChecklistItemDto.Type.QUANTITY, ChecklistItemDto.Type.NUMBER -> numberText(item)
        ChecklistItemDto.Type.TEXT -> item.input.trim().ifEmpty { null }
        ChecklistItemDto.Type.SINGLE_CHOICE -> item.choice?.let(labels::get)
        ChecklistItemDto.Type.MULTI_CHOICE -> labelsOf(item.choices, labels)
        ChecklistItemDto.Type.PHOTO -> null
    }
}

private fun labelsOf(
    values: List<String>,
    labels: Map<String, String>,
): String? = values.mapNotNull(labels::get).takeIf { it.isNotEmpty() }?.joinToString(", ")

private fun numberText(item: ChecklistItemState): String? {
    val value = item.input.trim().ifEmpty { null } ?: return null
    return item.definition.unit
        .orNull()
        ?.let { "$value $it" } ?: value
}

private fun Option<String?>.orNull(): String? = (this as? Option.Some)?.value
