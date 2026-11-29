package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistSectionDto
import com.zeny.desktop.sdk.model.ChecklistTemplateResponse
import com.zeny.desktop.sdk.model.ChoiceOptionDto
import com.zeny.desktop.sdk.model.ItemActionDto
import com.zeny.desktop.sdk.model.ItemConditionDto
import de.quati.kotlin.util.Option
import java.text.Normalizer

private const val NAME_MAX = 120
private const val SECTION_TITLE_MAX = 120
private const val ITEM_LABEL_MAX = 200
private const val OPTION_LABEL_MAX = 120
private const val UNIT_MAX = 20
private const val MAX_SECTIONS = 30
private const val MAX_ITEMS = 100
private const val MAX_ITEMS_TOTAL = 300
private const val MIN_OPTIONS = 2
private const val MAX_OPTIONS = 50
private const val SLUG_MAX = 40
private const val FALLBACK_SLUG = "item"
private val NOT_SLUG = Regex("[^a-z0-9_-]+")
private val DIACRITICS = Regex("\\p{M}+")
private val CHOICE_TYPES = setOf(ChecklistItemDto.Type.SINGLE_CHOICE, ChecklistItemDto.Type.MULTI_CHOICE)
private val UNIT_TYPES = setOf(ChecklistItemDto.Type.QUANTITY, ChecklistItemDto.Type.NUMBER)

/** Um problema do rascunho, com a seção e o item (índices de 0) quando se aplica; a [message] já está em pt-BR. */
data class DraftProblem(
    val sectionIndex: Int?,
    val itemIndex: Int?,
    val message: String,
)

/** Uma opção de item de escolha; o [value] nasce do texto na primeira montagem e nunca muda depois. */
data class DraftOption(
    val value: String?,
    val label: String,
)

/**
 * Um item do rascunho. A [key] é `null` até o item ser montado para envio pela primeira vez; as [actions] e a
 * [visibleWhen] lidas ficam como vieram (a tela só as mostra).
 */
data class DraftItem(
    val key: String?,
    val label: String,
    val type: ChecklistItemDto.Type,
    val required: Boolean,
    val unit: String,
    val options: List<DraftOption>,
    val actions: List<ItemActionDto>,
    val visibleWhen: ItemConditionDto?,
)

data class DraftSection(
    val title: String,
    val items: List<DraftItem>,
)

/**
 * O rascunho de um modelo de checklist, sem rede e sem Compose: seções, itens e opções com as regras do contrato.
 * Editar um modelo lido mantém a `key` de cada item, o `value` de cada opção, as ações e a condição lidas (ADR 0016),
 * mesmo depois de mudar rótulos e reordenar. Tirar ou mudar o tipo de um item que a condição de outro cita, ou que tem
 * ação lida, é recusado com um [DraftProblem] (tirar um item ou uma seção com ação lida também). A `key` do item
 * novo e o `value` da opção nova nascem do texto (minúsculas sem acento, dígitos, `_` e `-`, começando por letra ou
 * dígito, até 40, com sufixo `_2`, `_3`… na colisão) quando [toSections] monta o envio, sem alterar o rascunho; o
 * servidor aceita, o rascunho relido traz os identificadores e eles não mudam mais.
 */
@Suppress("TooManyFunctions") // uma operação por gesto do editor
class ChecklistDraft private constructor(
    name: String,
    sections: List<DraftSection>,
) {
    var name by mutableStateOf(name)

    var sections by mutableStateOf(sections)
        private set

    fun addSection() {
        sections = sections + DraftSection("", emptyList())
    }

    fun setSectionTitle(
        section: Int,
        title: String,
    ) = changeSection(section) { it.copy(title = title) }

    /** Tira a seção; recusado se um item dela é citado pela condição de um item de outra seção. */
    fun removeSection(section: Int): DraftProblem? {
        val doomed =
            sections
                .getOrNull(section)
                ?.items
                ?.mapNotNull { it.key }
                .orEmpty()
                .toSet()
        val cited =
            sections.withIndex().any { (at, other) ->
                at != section && other.items.any { candidate -> candidate.visibleWhen?.itemKey in doomed }
            }
        val withActions =
            sections
                .getOrNull(section)
                ?.items
                .orEmpty()
                .any { it.actions.isNotEmpty() }
        val refusal =
            when {
                cited -> ChecklistConfigText.REMOVE_CITED
                withActions -> ChecklistConfigText.REMOVE_WITH_ACTIONS
                else -> null
            }
        if (refusal == null) sections = sections.filterIndexed { at, _ -> at != section }
        return refusal?.let { DraftProblem(section, null, it) }
    }

    fun moveSection(
        section: Int,
        up: Boolean,
    ) {
        sections = sections.moved(section, up)
    }

    fun addItem(section: Int) = changeSection(section) { it.copy(items = it.items + newItem()) }

    fun setItemLabel(
        section: Int,
        item: Int,
        label: String,
    ) = changeItem(section, item) { it.copy(label = label) }

    fun setRequired(
        section: Int,
        item: Int,
        required: Boolean,
    ) = changeItem(section, item) { it.copy(required = required) }

    /** A unidade só vale em `QUANTITY` e `NUMBER`; em outro tipo é ignorada. */
    fun setUnit(
        section: Int,
        item: Int,
        unit: String,
    ) = changeItem(section, item) { if (it.type in UNIT_TYPES) it.copy(unit = unit) else it }

    /**
     * Muda o tipo do item: a unidade só fica em `QUANTITY`/`NUMBER` e as opções só nos itens de escolha. Recusado se a
     * condição de outro item cita este ou se ele tem ação lida; o tipo igual ao atual não muda nada.
     */
    fun setItemType(
        section: Int,
        item: Int,
        type: ChecklistItemDto.Type,
    ): DraftProblem? {
        val current = itemAt(section, item)
        val refusal = if (current == null || current.type == type) null else retypeRefusal(current, section, item)
        if (refusal == null && current != null && current.type != type) {
            changeItem(section, item) {
                it.copy(
                    type = type,
                    unit = it.unit.takeIf { type in UNIT_TYPES }.orEmpty(),
                    options = it.options.takeIf { type in CHOICE_TYPES }.orEmpty(),
                )
            }
        }
        return refusal?.let { DraftProblem(section, item, it) }
    }

    /** Tira o item; recusado se a condição de outro item o cita. */
    fun removeItem(
        section: Int,
        item: Int,
    ): DraftProblem? {
        val current = itemAt(section, item)
        val refusal =
            when {
                current == null -> null
                isCited(current, section, item) -> ChecklistConfigText.REMOVE_CITED
                current.actions.isNotEmpty() -> ChecklistConfigText.REMOVE_WITH_ACTIONS
                else -> null
            }
        if (refusal == null) changeSection(section) { it.copy(items = it.items.filterIndexed { at, _ -> at != item }) }
        return refusal?.let { DraftProblem(section, item, it) }
    }

    fun moveItem(
        section: Int,
        item: Int,
        up: Boolean,
    ) = changeSection(section) { it.copy(items = it.items.moved(item, up)) }

    fun addOption(
        section: Int,
        item: Int,
    ) = changeItem(section, item) {
        if (it.type in
            CHOICE_TYPES
        ) {
            it.copy(options = it.options + DraftOption(null, ""))
        } else {
            it
        }
    }

    fun setOptionLabel(
        section: Int,
        item: Int,
        option: Int,
        label: String,
    ) = changeItem(section, item) { current ->
        current.copy(options = current.options.changedAt(option) { it.copy(label = label) })
    }

    /** Tira a opção; recusado se a condição de um item cita a opção como resposta. */
    fun removeOption(
        section: Int,
        item: Int,
        option: Int,
    ): DraftProblem? {
        val current = itemAt(section, item)
        val value = current?.options?.getOrNull(option)?.value
        val cited = value != null && sections.any { s -> s.items.any { it.cites(current.key, value) } }
        if (!cited) changeItem(section, item) { it.copy(options = it.options.filterIndexed { at, _ -> at != option }) }
        return DraftProblem(section, item, ChecklistConfigText.REMOVE_CITED_OPTION).takeIf { cited }
    }

    /** O formulário tem o que o servidor não tem: nome, seções, itens ou opções diferentes do [response] lido. */
    fun differsFrom(response: ChecklistTemplateResponse): Boolean =
        name != response.name || sections != from(response).sections

    /** Os problemas que impedem salvar, na ordem da tela; vazio é "pode salvar". */
    fun validate(): List<DraftProblem> {
        val problems = mutableListOf<DraftProblem>()
        val typedName = name.trim()
        when {
            typedName.isEmpty() -> problems += DraftProblem(null, null, ChecklistConfigText.NAME_REQUIRED)
            typedName.length > NAME_MAX -> problems += DraftProblem(null, null, ChecklistConfigText.NAME_TOO_LONG)
        }
        if (sections.isEmpty()) problems += DraftProblem(null, null, ChecklistConfigText.SECTIONS_REQUIRED)
        if (sections.size > MAX_SECTIONS) problems += DraftProblem(null, null, ChecklistConfigText.TOO_MANY_SECTIONS)
        if (sections.sumOf { it.items.size } > MAX_ITEMS_TOTAL) {
            problems += DraftProblem(null, null, ChecklistConfigText.TOO_MANY_ITEMS_TOTAL)
        }
        val seen = mutableSetOf<String>()
        sections.forEachIndexed { s, section ->
            problems += sectionProblems(s, section)
            section.items.forEachIndexed { i, item ->
                problems += itemProblems(s, i, item, seen)
                item.key?.let(seen::add)
            }
        }
        return problems
    }

    /**
     * O que vai ao servidor: tudo explícito, `unit` e `visibleWhen` `null` quando vazios. A `key` do item novo e o
     * `value` da opção nova acompanham o texto até o servidor aceitar (o rascunho relido traz os aceitos, que não mudam
     * mais); montar não altera o rascunho, então uma tentativa recusada não fixa nada.
     */
    fun toSections(): List<ChecklistSectionDto> =
        withIdentifiers().map { section ->
            ChecklistSectionDto(
                items =
                    section.items.map { item ->
                        ChecklistItemDto(
                            actions = item.actions,
                            key = checkNotNull(item.key),
                            label = item.label.trim(),
                            options = item.options.map { ChoiceOptionDto(it.label.trim(), checkNotNull(it.value)) },
                            required = item.required,
                            type = item.type,
                            unit = Option.Some(item.unit.trim().takeIf { it.isNotEmpty() && item.type in UNIT_TYPES }),
                            visibleWhen = Option.Some(item.visibleWhen),
                        )
                    },
                title = section.title.trim(),
            )
        }

    private fun sectionProblems(
        s: Int,
        section: DraftSection,
    ): List<DraftProblem> {
        val title = section.title.trim()
        return listOfNotNull(
            DraftProblem(s, null, ChecklistConfigText.SECTION_TITLE_REQUIRED).takeIf { title.isEmpty() },
            DraftProblem(
                s,
                null,
                ChecklistConfigText.SECTION_TITLE_TOO_LONG,
            ).takeIf { title.length > SECTION_TITLE_MAX },
            DraftProblem(s, null, ChecklistConfigText.ITEMS_REQUIRED).takeIf { section.items.isEmpty() },
            DraftProblem(s, null, ChecklistConfigText.TOO_MANY_ITEMS).takeIf { section.items.size > MAX_ITEMS },
        )
    }

    private fun itemProblems(
        s: Int,
        i: Int,
        item: DraftItem,
        earlierKeys: Set<String>,
    ): List<DraftProblem> {
        val label = item.label.trim()
        val optionLabels = item.options.map { it.label.trim() }
        val optionCount = if (item.type in CHOICE_TYPES) item.options.size else MIN_OPTIONS
        return listOfNotNull(
            DraftProblem(s, i, ChecklistConfigText.ITEM_LABEL_REQUIRED).takeIf { label.isEmpty() },
            DraftProblem(s, i, ChecklistConfigText.ITEM_LABEL_TOO_LONG).takeIf { label.length > ITEM_LABEL_MAX },
            DraftProblem(s, i, ChecklistConfigText.UNIT_TOO_LONG).takeIf { item.unit.trim().length > UNIT_MAX },
            DraftProblem(s, i, ChecklistConfigText.OPTIONS_COUNT).takeIf { optionCount !in MIN_OPTIONS..MAX_OPTIONS },
            DraftProblem(s, i, ChecklistConfigText.OPTION_LABEL_REQUIRED).takeIf { optionLabels.any(String::isEmpty) },
            DraftProblem(s, i, ChecklistConfigText.OPTION_LABEL_TOO_LONG).takeIf {
                optionLabels.any { label -> label.length > OPTION_LABEL_MAX }
            },
            DraftProblem(s, i, ChecklistConfigText.CONDITION_FORWARD).takeIf {
                item.visibleWhen?.let { condition -> condition.itemKey !in earlierKeys } == true
            },
        )
    }

    private fun itemAt(
        section: Int,
        item: Int,
    ): DraftItem? = sections.getOrNull(section)?.items?.getOrNull(item)

    private fun retypeRefusal(
        current: DraftItem,
        section: Int,
        item: Int,
    ): String? =
        when {
            isCited(current, section, item) -> ChecklistConfigText.RETYPE_CITED
            current.actions.isNotEmpty() -> ChecklistConfigText.RETYPE_WITH_ACTIONS
            else -> null
        }

    private fun isCited(
        target: DraftItem,
        section: Int,
        item: Int,
    ): Boolean {
        val key = target.key
        return key != null &&
            sections.withIndex().any { (s, other) ->
                other.items.withIndex().any { (i, candidate) ->
                    !(s == section && i == item) && candidate.visibleWhen?.itemKey == key
                }
            }
    }

    private fun withIdentifiers(): List<DraftSection> {
        val taken = sections.flatMap { s -> s.items.mapNotNull { it.key } }.toMutableSet()
        return sections.map { section ->
            section.copy(
                items =
                    section.items.map { item ->
                        val key = item.key ?: uniqueSlug(item.label, taken)
                        item.copy(key = key, options = withValues(item.options))
                    },
            )
        }
    }

    private fun withValues(options: List<DraftOption>): List<DraftOption> {
        val taken = options.mapNotNull { it.value }.toMutableSet()
        return options.map { it.copy(value = it.value ?: uniqueSlug(it.label, taken)) }
    }

    private fun changeSection(
        section: Int,
        change: (DraftSection) -> DraftSection,
    ) {
        sections = sections.changedAt(section, change)
    }

    private fun changeItem(
        section: Int,
        item: Int,
        change: (DraftItem) -> DraftItem,
    ) = changeSection(section) { it.copy(items = it.items.changedAt(item, change)) }

    companion object {
        fun empty(): ChecklistDraft = ChecklistDraft("", emptyList())

        fun from(response: ChecklistTemplateResponse): ChecklistDraft =
            ChecklistDraft(
                response.name,
                response.sections.map { section ->
                    DraftSection(
                        section.title,
                        section.items.map { item ->
                            DraftItem(
                                key = item.key,
                                label = item.label,
                                type = item.type,
                                required = item.required,
                                unit = (item.unit as? Option.Some)?.value.orEmpty(),
                                options = item.options.map { DraftOption(it.value, it.label) },
                                actions = item.actions,
                                visibleWhen = (item.visibleWhen as? Option.Some)?.value,
                            )
                        },
                    )
                },
            )
    }
}

private fun DraftItem.cites(
    key: String?,
    answer: String,
): Boolean = visibleWhen?.let { it.itemKey == key && it.answer == answer } == true

private fun <T> List<T>.changedAt(
    index: Int,
    change: (T) -> T,
): List<T> = mapIndexed { at, element -> if (at == index) change(element) else element }

private fun newItem() = DraftItem(null, "", ChecklistItemDto.Type.CHECK, false, "", emptyList(), emptyList(), null)

/** [list] com o elemento [at] trocado com o vizinho de cima ([up]) ou de baixo; nas pontas, a mesma lista. */
private fun <T> List<T>.moved(
    at: Int,
    up: Boolean,
): List<T> {
    val to = if (up) at - 1 else at + 1
    if (at !in indices || to !in indices) return this
    return toMutableList().also {
        it[at] = this[to]
        it[to] = this[at]
    }
}

/** O texto como identificador do contrato (minúsculas sem acento, `[a-z0-9_-]`, até 40), único em [taken]. */
private fun uniqueSlug(
    text: String,
    taken: MutableSet<String>,
): String {
    val base =
        Normalizer
            .normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .replace(NOT_SLUG, "_")
            .trim('_', '-')
            .take(SLUG_MAX)
            .trim('_', '-')
            .ifEmpty { FALLBACK_SLUG }
    var candidate = base
    var n = 2
    while (!taken.add(candidate)) {
        val suffix = "_$n"
        candidate = base.take(SLUG_MAX - suffix.length) + suffix
        n++
    }
    return candidate
}
